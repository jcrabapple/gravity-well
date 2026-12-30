"""Lightweight stdio MCP server (`gravity-well-actions`) for conversational Action scheduling.

Runs as `python -m gravity_well_gateway.actions_mcp` and talks exclusively to the local
Gravity Well gateway over loopback HTTP using the bearer token from `gateway.env`.
Enforces a strict privilege ceiling: MCP callers can only create, update, or run jobs
within the sandboxed/interactive policy ceiling (`read_only`, `ask_with_timeout`,
`auto_sandbox`) and cannot inject undeclared fields or touch privileged jobs.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
import re
import sys
from typing import Any
import urllib.parse

import httpx

from .auth import _parse_env_token
from .config import GatewayConfig, TOKEN_VAR_NAME

MCP_PROTOCOL_VERSION = "2024-11-05"
SERVER_NAME = "gravity-well-actions"
SERVER_VERSION = "1.0.0"

JOB_ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,128}\Z")
_FORBIDDEN_JOB_ID_TOKENS: tuple[str, ...] = ("..", "/", "\\", "?", "#", "%", "\x00")

MCP_ALLOWED_POLICIES: frozenset[str] = frozenset(
    {"read_only", "ask_with_timeout", "auto_sandbox"}
)

MCP_CREATE_JOB_ALLOWED_FIELDS: frozenset[str] = frozenset(
    {
        "name",
        "description",
        "trigger_type",
        "cron_expr",
        "timezone",
        "run_at",
        "prompt",
        "cwd",
        "agent",
        "model",
        "thought_level",
        "session_mode",
        "permission_policy",
        "notify_on",
        "priority",
        "enabled",
    }
)

MCP_UPDATE_JOB_ALLOWED_FIELDS: frozenset[str] = frozenset(
    {
        "job_id",
        "name",
        "description",
        "enabled",
        "cron_expr",
        "timezone",
        "run_at",
        "prompt",
        "model",
        "thought_level",
        "permission_policy",
        "notify_on",
    }
)

MCP_RUN_JOB_ALLOWED_FIELDS: frozenset[str] = frozenset(
    {"job_id", "payload", "bypass_gate"}
)

_TOOL_ALLOWED_FIELDS: dict[str, frozenset[str]] = {
    "actions_create_job": MCP_CREATE_JOB_ALLOWED_FIELDS,
    "actions_update_job": MCP_UPDATE_JOB_ALLOWED_FIELDS,
    "actions_run_job": MCP_RUN_JOB_ALLOWED_FIELDS,
}

TOOLS: list[dict[str, Any]] = [
    {
        "name": "actions_list_jobs",
        "description": "List all configured Gravity Well proactive Action jobs (cron, one-shot, webhook, manual) with schedule, next run, and failure streak.",
        "inputSchema": {
            "type": "object",
            "properties": {},
        },
    },
    {
        "name": "actions_create_job",
        "description": (
            "Create a new proactive Action job in Gravity Well. Defaults to model='gemini-helium', "
            "thought_level='low', permission_policy='auto_sandbox'. Note: 'unrestricted' and "
            "'allowlist_only' are forbidden via MCP."
        ),
        "inputSchema": {
            "type": "object",
            "additionalProperties": False,
            "required": ["name", "trigger_type", "prompt"],
            "properties": {
                "name": {"type": "string", "description": "Short human-readable job name."},
                "description": {"type": "string", "description": "Optional summary of what the job does."},
                "trigger_type": {
                    "type": "string",
                    "enum": ["cron", "once", "manual", "webhook"],
                    "description": "How the action triggers.",
                },
                "cron_expr": {
                    "type": "string",
                    "description": "5-field cron expression (e.g. '0 7 * * 1-5') when trigger_type='cron'.",
                },
                "timezone": {
                    "type": "string",
                    "description": "IANA timezone (e.g. 'America/New_York').",
                },
                "run_at": {
                    "type": "string",
                    "description": "ISO-8601 UTC timestamp when trigger_type='once'.",
                },
                "prompt": {"type": "string", "description": "Instructions Antigravity will execute when triggered."},
                "cwd": {"type": "string", "description": "Absolute workspace directory (optional; defaults to gateway default_cwd)."},
                "agent": {"type": "string", "description": "Optional custom agent slug (e.g. 'assistant')."},
                "model": {"type": "string", "description": "Model family ID (default 'gemini-helium')."},
                "thought_level": {
                    "type": "string",
                    "enum": ["low", "medium", "high", "xhigh"],
                    "description": "Reasoning effort (default 'low').",
                },
                "session_mode": {
                    "type": "string",
                    "enum": ["ephemeral", "rolling"],
                    "description": "'ephemeral' (fresh session) or 'rolling' (resumes one persistent session).",
                },
                "permission_policy": {
                    "type": "string",
                    "enum": ["read_only", "ask_with_timeout", "auto_sandbox"],
                    "description": "Tool permission policy (default 'auto_sandbox').",
                },
                "notify_on": {
                    "type": "string",
                    "enum": ["never", "attention_and_errors", "always"],
                },
                "priority": {
                    "type": "string",
                    "enum": ["normal", "critical"],
                },
                "enabled": {"type": "boolean"},
            },
        },
    },
    {
        "name": "actions_update_job",
        "description": (
            "Update an existing Action job (enable/pause, edit schedule, prompt, model, or policy). "
            "Cannot set 'unrestricted' or 'allowlist_only', and cannot modify jobs with those policies."
        ),
        "inputSchema": {
            "type": "object",
            "additionalProperties": False,
            "required": ["job_id"],
            "properties": {
                "job_id": {"type": "string"},
                "name": {"type": "string"},
                "description": {"type": "string"},
                "enabled": {"type": "boolean"},
                "cron_expr": {"type": "string"},
                "timezone": {"type": "string"},
                "run_at": {"type": "string"},
                "prompt": {"type": "string"},
                "model": {"type": "string"},
                "thought_level": {"type": "string", "enum": ["low", "medium", "high", "xhigh"]},
                "permission_policy": {
                    "type": "string",
                    "enum": ["read_only", "ask_with_timeout", "auto_sandbox"],
                },
                "notify_on": {"type": "string", "enum": ["never", "attention_and_errors", "always"]},
            },
        },
    },
    {
        "name": "actions_run_job",
        "description": "Trigger an Action job immediately (cannot run privileged jobs outside the MCP policy ceiling).",
        "inputSchema": {
            "type": "object",
            "additionalProperties": False,
            "required": ["job_id"],
            "properties": {
                "job_id": {"type": "string"},
                "payload": {"type": "string", "description": "Optional context payload injected into the run."},
                "bypass_gate": {"type": "boolean"},
            },
        },
    },
    {
        "name": "actions_list_runs",
        "description": "List or search recent Action reports and runs (FTS5 supported via q).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "view": {
                    "type": "string",
                    "enum": ["inbox", "attention", "reports", "errors", "starred", "quiet", "archive", "all"],
                },
                "job_id": {"type": "string"},
                "q": {"type": "string", "description": "Optional full-text search query."},
                "limit": {"type": "integer", "minimum": 1, "maximum": 50},
            },
        },
    },
    {
        "name": "actions_get_issues",
        "description": "Inspect broken/overdue/auto-paused jobs and recent failed or quota-skipped Action runs.",
        "inputSchema": {
            "type": "object",
            "properties": {},
        },
    },
]


def _validate_job_id(raw_job_id: Any) -> str:
    """Validate job_id as a single safe path segment against traversal and injection."""
    if not isinstance(raw_job_id, str):
        raise ValueError("Invalid job_id.")
    if any(tok in raw_job_id for tok in _FORBIDDEN_JOB_ID_TOKENS):
        raise ValueError("Invalid job_id.")
    if not JOB_ID_RE.fullmatch(raw_job_id):
        raise ValueError("Invalid job_id.")
    return raw_job_id


def _resolve_gateway_endpoint() -> tuple[str, str]:
    base_url = (
        os.environ.get("GRAVITY_WELL_GATEWAY_URL")
        or f"http://127.0.0.1:{os.environ.get('GRAVITY_WELL_PORT') or '9340'}"
    ).rstrip("/")
    token = (os.environ.get(TOKEN_VAR_NAME) or "").strip()
    if not token:
        cfg = GatewayConfig.from_env()
        token = (_parse_env_token(cfg.env_file) or "").strip()
    return base_url, token


def _parse_response_json(resp: httpx.Response) -> Any:
    try:
        return resp.json()
    except Exception:
        return {"text": resp.text}


def _check_existing_job_policy(
    *,
    client: httpx.Client,
    base_url: str,
    headers: dict[str, str],
    job_id: str,
    encoded_job_id: str,
    action: str,
) -> tuple[bool, Any] | None:
    """Fetch target job and ensure its current policy is within MCP_ALLOWED_POLICIES."""
    resp = client.get(f"{base_url}/api/actions/jobs/{encoded_job_id}", headers=headers)
    body_json = _parse_response_json(resp)
    if resp.status_code >= 400:
        return True, body_json
    if not isinstance(body_json, dict):
        return True, {"error": f"Unable to verify permission policy for job {job_id!r}."}
    existing_policy = body_json.get("permission_policy")
    if not isinstance(existing_policy, str) or existing_policy not in MCP_ALLOWED_POLICIES:
        return (
            True,
            {
                "error": (
                    f"Cannot {action} job {job_id!r} with permission policy {existing_policy!r} via MCP. "
                    f"Allowed policies: {sorted(MCP_ALLOWED_POLICIES)}."
                )
            },
        )
    return None


def handle_tool_call(
    name: str,
    arguments: dict[str, Any] | None,
    *,
    client: httpx.Client,
    base_url: str,
    headers: dict[str, str],
) -> tuple[bool, Any]:
    """Execute one MCP tool call against the local gateway; returns `(is_error, data)`."""
    args = dict(arguments) if isinstance(arguments, dict) else {}

    allowed_fields = _TOOL_ALLOWED_FIELDS.get(name)
    if allowed_fields is not None:
        disallowed = sorted(k for k in args if k not in allowed_fields)
        if disallowed:
            return (
                True,
                {
                    "error": (
                        f"Unsupported or disallowed field(s) for {name}: {', '.join(disallowed)}."
                    )
                },
            )

    if name in ("actions_create_job", "actions_update_job"):
        pol = args.get("permission_policy")
        if pol is not None and (not isinstance(pol, str) or pol not in MCP_ALLOWED_POLICIES):
            return (
                True,
                {
                    "error": (
                        f"Permission policy {pol!r} is not allowed via MCP. "
                        f"Allowed policies: {sorted(MCP_ALLOWED_POLICIES)}."
                    )
                },
            )

    try:
        if name == "actions_list_jobs":
            resp = client.get(f"{base_url}/api/actions/jobs", headers=headers)
        elif name == "actions_create_job":
            payload = {k: v for k, v in args.items() if k in MCP_CREATE_JOB_ALLOWED_FIELDS}
            if payload.get("permission_policy") is None:
                payload["permission_policy"] = "auto_sandbox"
            resp = client.post(f"{base_url}/api/actions/jobs", headers=headers, json=payload)
        elif name == "actions_update_job":
            raw_job_id = args.pop("job_id", None)
            if raw_job_id is None or (isinstance(raw_job_id, str) and not raw_job_id):
                return True, {"error": "job_id is required."}
            try:
                job_id = _validate_job_id(raw_job_id)
            except ValueError:
                return True, {"error": "Invalid job_id."}
            encoded_job_id = urllib.parse.quote(job_id, safe="")
            policy_err = _check_existing_job_policy(
                client=client,
                base_url=base_url,
                headers=headers,
                job_id=job_id,
                encoded_job_id=encoded_job_id,
                action="update",
            )
            if policy_err is not None:
                return policy_err
            patch_payload = {
                k: v for k, v in args.items() if k in MCP_UPDATE_JOB_ALLOWED_FIELDS and k != "job_id"
            }
            resp = client.patch(
                f"{base_url}/api/actions/jobs/{encoded_job_id}",
                headers=headers,
                json=patch_payload,
            )
        elif name == "actions_run_job":
            raw_job_id = args.pop("job_id", None)
            if raw_job_id is None or (isinstance(raw_job_id, str) and not raw_job_id):
                return True, {"error": "job_id is required."}
            try:
                job_id = _validate_job_id(raw_job_id)
            except ValueError:
                return True, {"error": "Invalid job_id."}
            encoded_job_id = urllib.parse.quote(job_id, safe="")
            policy_err = _check_existing_job_policy(
                client=client,
                base_url=base_url,
                headers=headers,
                job_id=job_id,
                encoded_job_id=encoded_job_id,
                action="run",
            )
            if policy_err is not None:
                return policy_err
            body = {
                "trigger_source": "mcp",
                "payload": args.get("payload"),
                "bypass_gate": bool(args.get("bypass_gate", False)),
            }
            resp = client.post(f"{base_url}/api/actions/jobs/{encoded_job_id}/run", headers=headers, json=body)
        elif name == "actions_list_runs":
            params: dict[str, Any] = {
                "view": str(args.get("view") or "inbox"),
                "limit": max(1, min(int(args.get("limit") or 20), 50)),
            }
            if args.get("job_id"):
                params["job_id"] = str(args["job_id"])
            if args.get("q"):
                params["q"] = str(args["q"])
            resp = client.get(f"{base_url}/api/actions/runs", headers=headers, params=params)
        elif name == "actions_get_issues":
            resp = client.get(f"{base_url}/api/actions/issues", headers=headers)
        else:
            return True, {"error": f"Unknown tool: {name}"}

        body_json = _parse_response_json(resp)
        if resp.status_code >= 400:
            return True, body_json
        return False, body_json
    except httpx.HTTPError as exc:
        return True, {"error": f"Failed to reach Gravity Well gateway at {base_url}: {exc}"}


def process_mcp_request(
    msg: dict[str, Any],
    *,
    client: httpx.Client,
    base_url: str,
    headers: dict[str, str],
) -> dict[str, Any] | None:
    """Process a single JSON-RPC 2.0 MCP message and return a response dict (or None for notifications)."""
    rpc_id = msg.get("id")
    method = str(msg.get("method") or "")
    params = msg.get("params") if isinstance(msg.get("params"), dict) else {}

    if method == "notifications/initialized" or rpc_id is None:
        return None

    if method == "initialize":
        return {
            "jsonrpc": "2.0",
            "id": rpc_id,
            "result": {
                "protocolVersion": MCP_PROTOCOL_VERSION,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": SERVER_NAME, "version": SERVER_VERSION},
            },
        }

    if method == "ping":
        return {"jsonrpc": "2.0", "id": rpc_id, "result": {}}

    if method == "tools/list":
        return {"jsonrpc": "2.0", "id": rpc_id, "result": {"tools": TOOLS}}

    if method == "tools/call":
        tool_name = str(params.get("name") or "")
        arguments = params.get("arguments")
        is_err, payload = handle_tool_call(
            tool_name,
            arguments if isinstance(arguments, dict) else {},
            client=client,
            base_url=base_url,
            headers=headers,
        )
        return {
            "jsonrpc": "2.0",
            "id": rpc_id,
            "result": {
                "content": [{"type": "text", "text": json.dumps(payload, indent=2)}],
                "isError": is_err,
            },
        }

    return {
        "jsonrpc": "2.0",
        "id": rpc_id,
        "error": {"code": -32601, "message": f"Method not found: {method}"},
    }


def main() -> int:
    base_url, token = _resolve_gateway_endpoint()
    headers = {"Authorization": f"Bearer {token}"} if token else {}
    with httpx.Client(timeout=20.0) as client:
        for raw_line in sys.stdin:
            line = raw_line.strip()
            if not line:
                continue
            try:
                msg = json.loads(line)
            except json.JSONDecodeError:
                continue
            if not isinstance(msg, dict):
                continue
            reply = process_mcp_request(
                msg, client=client, base_url=base_url, headers=headers
            )
            if reply is not None:
                sys.stdout.write(json.dumps(reply, separators=(",", ":")) + "\n")
                sys.stdout.flush()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
