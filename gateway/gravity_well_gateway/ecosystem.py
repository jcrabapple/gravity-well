"""Ecosystem CRUD & allowlisted settings: models, agents, MCP servers, plugins, and ~/.gemini/settings.json."""

from __future__ import annotations

import asyncio
import json
import os
from pathlib import Path
import re
import tempfile
from typing import Any
from urllib.parse import unquote, urlparse
import weakref

from fastapi import APIRouter, Body, Depends, Request
from pydantic import BaseModel, Field

from .auth import require_auth
from .cli_runner import run_agy_cli
from .config import (
    GatewayConfig,
    GatewayError,
    atomic_write_json,
    is_subpath,
    read_json_file,
    validate_workspace_dir,
)
from .mcp_oauth import McpOAuthManager
from .redaction import REDACTED, redact_text
from .supervisor import SessionSupervisor

AGENT_SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,63}$")
AGENT_ICONS: frozenset[str] = frozenset(
    {
        "robot",
        "rocket",
        "shield",
        "code",
        "search",
        "terminal",
        "sparkles",
        "book",
        "bug",
        "wrench",
        "analytics",
        "brain",
    }
)
AGENT_COLORS: frozenset[str] = frozenset({"cyan", "violet", "emerald", "amber", "crimson"})
AGENT_SCOPES: frozenset[str] = frozenset({"personal", "team"})
DEFAULT_AGENT_DRAFT_MODEL = "gemini-3.8-flash"

_AGENT_DRAFT_SEMAPHORES: weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Semaphore] = (
    weakref.WeakKeyDictionary()
)


def _get_agent_draft_semaphore() -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    sem = _AGENT_DRAFT_SEMAPHORES.get(loop)
    if sem is None:
        sem = asyncio.Semaphore(2)
        _AGENT_DRAFT_SEMAPHORES[loop] = sem
    return sem
MCP_NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
PLUGIN_NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._@-]{0,127}$")
MARKETPLACE_TARGET_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}@[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
ENV_KEY_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
THOUGHT_LEVELS = frozenset({"low", "medium", "high", "xhigh"})
SETTINGS_ALLOWLIST: dict[str, frozenset[str]] = {
    "general": frozenset({"previewFeatures", "enablePromptCompletion"}),
}
CLI_SETTINGS_BOOL_KEYS: frozenset[str] = frozenset(
    {
        "enableTerminalSandbox",
        "allowNonWorkspaceAccess",
        "useG1Credits",
        "notifications",
        "showTips",
        "hideActiveItems",
    }
)
CLI_SETTINGS_ENUM_KEYS: dict[str, frozenset[str]] = {
    "agentMode": frozenset({"", "accept-edits", "auto", "plan"}),
    "toolPermission": frozenset({"request-review", "proceed-in-sandbox", "always-proceed", "strict"}),
    "artifactReviewPolicy": frozenset({"asks-for-review", "agent-decides", "always-proceed"}),
    "queuedMessages": frozenset({"queue", "send-immediately"}),
    "verbosity": frozenset({"low", "medium", "high"}),
}
CLI_SETTINGS_DEFAULTS: dict[str, Any] = {
    "agentMode": "",
    "toolPermission": "request-review",
    "artifactReviewPolicy": "asks-for-review",
    "queuedMessages": "queue",
    "verbosity": "medium",
    "enableTerminalSandbox": False,
    "allowNonWorkspaceAccess": False,
    "useG1Credits": False,
    "notifications": False,
    "showTips": True,
    "hideActiveItems": False,
}
SKILL_RULE_SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,63}$")
SYSTEM_DENIED_DIRS: tuple[str, ...] = (
    "/etc",
    "/proc",
    "/sys",
    "/dev",
    "/boot",
    "/root",
    "/var/run",
    "/run",
)


class SetDefaultModelRequest(BaseModel):
    model: str
    thought_level: str | None = None


class CreateAgentRequest(BaseModel):
    name: str
    display_name: str = ""
    description: str = ""
    goal: str = ""
    prompt: str
    icon: str = "robot"
    color: str = "cyan"
    scope: str = "personal"
    project_path: str | None = None
    workspace: str | None = None
    extra_dirs: list[str] = Field(default_factory=list)
    skills: list[str] = Field(default_factory=list)
    rules: list[str] = Field(default_factory=list)
    mcp_servers: list[str] = Field(default_factory=list)
    default_model: str | None = None
    default_thought_level: str | None = None
    default_sandbox: bool = False


class GenerateAgentRequest(BaseModel):
    goal: str
    display_name: str = ""
    scope: str = "personal"
    workspace: str | None = None
    skills: list[str] = Field(default_factory=list)
    rules: list[str] = Field(default_factory=list)
    mcp_servers: list[str] = Field(default_factory=list)
    model: str | None = None


class CreateMcpRequest(BaseModel):
    name: str
    type: str
    target: str
    args: list[str] = Field(default_factory=list)
    env: dict[str, str] = Field(default_factory=dict)
    headers: dict[str, str] = Field(default_factory=dict)
    oauth_client_id: str | None = None
    oauth_client_secret: str | None = None


class StartMcpOAuthRequest(BaseModel):
    client_id: str | None = None
    client_secret: str | None = None
    scopes: list[str] = Field(default_factory=list)


class CompleteMcpOAuthRequest(BaseModel):
    flow_id: str
    code: str


class ValidatePluginRequest(BaseModel):
    target: str
    strict: bool = False


class InstallPluginRequest(BaseModel):
    target: str


class UpsertSkillRequest(BaseModel):
    slug: str
    description: str = ""
    content: str


class UpsertRuleRequest(BaseModel):
    slug: str
    content: str


def _validate_flag_safe_name(name: str, *, pattern: re.Pattern[str], label: str) -> str:
    if not isinstance(name, str) or not name:
        raise GatewayError(400, "bad_request", f"{label} must be non-empty.")
    if "\x00" in name or "\n" in name or "\r" in name:
        raise GatewayError(400, "bad_request", f"{label} contains invalid control characters.")
    if name.startswith("-"):
        raise GatewayError(400, "bad_request", f"{label} must not start with '-'.")
    if "/" in name or "\\" in name or ".." in name:
        raise GatewayError(403, "forbidden", f"{label} contains forbidden path characters.")
    if not pattern.match(name):
        raise GatewayError(422, "validation_error", f"Malformed {label}: {name!r}")
    return name


def _validate_plugin_target(target: str, config: GatewayConfig) -> str:
    """Validate plugin install/validate target against flag injection and local filesystem escapes."""
    if not isinstance(target, str):
        raise GatewayError(400, "bad_request", "Plugin target must be a string.")
    cleaned = target.strip()
    if not cleaned:
        raise GatewayError(400, "bad_request", "Plugin target must be non-empty.")
    if "\x00" in cleaned or "\n" in cleaned or "\r" in cleaned:
        raise GatewayError(400, "bad_request", "Plugin target contains invalid control characters.")
    if cleaned.startswith("-"):
        raise GatewayError(400, "bad_request", "Plugin target must not start with '-'.")

    if cleaned.startswith(("https://", "http://")):
        parsed = urlparse(cleaned)
        if not parsed.netloc or any(ch.isspace() for ch in cleaned):
            raise GatewayError(400, "bad_request", "Malformed plugin target URL.")
        return cleaned

    if MARKETPLACE_TARGET_RE.fullmatch(cleaned) and ".." not in cleaned:
        return cleaned

    local_raw = unquote(urlparse(cleaned).path) if cleaned.startswith("file://") else cleaned
    expanded = os.path.expanduser(local_raw)
    if not os.path.isabs(expanded):
        expanded = os.path.join(str(config.default_cwd), expanded)
    real = os.path.realpath(expanded)

    for denied in config.denied_dirs:
        if is_subpath(real, denied):
            raise GatewayError(
                403,
                "forbidden",
                "Plugin target points to a protected directory.",
                details={"target": target},
            )
    for sys_dir in SYSTEM_DENIED_DIRS:
        if is_subpath(real, sys_dir):
            raise GatewayError(
                403,
                "forbidden",
                "Plugin target points to a protected system directory.",
                details={"target": target},
            )
    if not any(is_subpath(real, root) for root in config.allowed_roots):
        raise GatewayError(
            403,
            "forbidden",
            "Plugin target is outside allowed roots.",
            details={"target": target},
        )
    return real


def _parse_models_output(text: str) -> tuple[str | None, list[dict[str, Any]]]:
    items: list[dict[str, Any]] = []
    default_id: str | None = None
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = re.split(r"\t+|\s{2,}", line, maxsplit=1)
        model_id = parts[0].strip()
        if not model_id or model_id.lower() in ("id", "model", "models"):
            continue
        display_raw = parts[1].strip() if len(parts) > 1 else model_id
        is_default = False
        m_def = re.search(r"\s*\(default\)\s*$", display_raw, flags=re.IGNORECASE)
        if m_def:
            is_default = True
            display_name = display_raw[: m_def.start()].strip()
            default_id = model_id
        else:
            display_name = display_raw

        family = model_id
        thought_level: str | None = None
        for suffix in ("xhigh", "high", "medium", "low"):
            tag = f"-{suffix}"
            if model_id.endswith(tag):
                family = model_id[: -len(tag)]
                thought_level = suffix
                break

        items.append(
            {
                "model_id": model_id,
                "display_name": display_name,
                "family": family,
                "thought_level": thought_level,
                "is_default": is_default,
            }
        )
    return default_id, items


def _parse_frontmatter_scalar(raw_val: str) -> Any:
    val = raw_val.strip()
    if not val:
        return ""
    if val.startswith("[") and val.endswith("]"):
        try:
            parsed = json.loads(val)
            if isinstance(parsed, list):
                return [str(x).strip() for x in parsed if str(x).strip()]
        except json.JSONDecodeError:
            inner = val[1:-1].strip()
            if not inner:
                return []
            return [p.strip().strip('"').strip("'") for p in inner.split(",") if p.strip()]
    if val.lower() in ("true", "false"):
        return val.lower() == "true"
    if (val.startswith('"') and val.endswith('"')) or (val.startswith("'") and val.endswith("'")):
        if val.startswith('"'):
            try:
                decoded = json.loads(val)
                if isinstance(decoded, str):
                    return decoded
            except json.JSONDecodeError:
                pass
        return val[1:-1]
    return val


def _format_frontmatter_scalar(value: str) -> str:
    clean = value.replace("\r", " ").replace("\n", " ").replace("\x00", "").strip()
    if not clean:
        return '""'
    needs_quote = (
        any(ch in clean for ch in (":", "#", '"', "'", "[", "]", "{", "}", ","))
        or clean.lower() in ("true", "false", "null", "yes", "no")
        or clean.startswith(("-", "?", "!", "&", "*", "%", "@", "`"))
    )
    return json.dumps(clean) if needs_quote else clean


def _slugify_agent_name(raw: str, fallback: str = "custom-agent") -> str:
    lowered = re.sub(r"[^a-z0-9_-]+", "-", (raw or "").strip().lower())
    lowered = re.sub(r"-{2,}", "-", lowered).strip("-_")
    if not lowered:
        return fallback
    if not lowered[0].isalnum():
        lowered = f"a-{lowered}"
    lowered = lowered[:64].rstrip("-_")
    if not lowered or not AGENT_SLUG_RE.fullmatch(lowered):
        return fallback
    return lowered


def _parse_agent_markdown(text: str, fallback_name: str) -> dict[str, Any]:
    """Parse optional YAML frontmatter + markdown prompt body safely."""
    meta: dict[str, Any] = {}
    body = text
    lines = text.splitlines()
    if lines and lines[0].strip() == "---":
        end_idx = None
        for idx in range(1, len(lines)):
            if lines[idx].strip() == "---":
                end_idx = idx
                break
        if end_idx is not None:
            for fm_line in lines[1:end_idx]:
                if ":" in fm_line:
                    k, v = fm_line.split(":", 1)
                    meta[k.strip()] = _parse_frontmatter_scalar(v)
            body = "\n".join(lines[end_idx + 1 :]).lstrip("\n")

    def _str_meta(key: str, default: str = "") -> str:
        val = meta.get(key)
        if val is None or isinstance(val, (list, bool)):
            return default
        return str(val).strip()

    def _list_meta(key: str) -> list[str]:
        val = meta.get(key)
        if isinstance(val, list):
            return [str(x).strip() for x in val if str(x).strip()]
        if isinstance(val, str) and val.strip():
            return [p.strip() for p in val.split(",") if p.strip()]
        return []

    raw_icon = _str_meta("icon", "robot").lower()
    raw_color = _str_meta("color", "cyan").lower()
    raw_scope = _str_meta("scope", "personal").lower()
    raw_thought = _str_meta("default_thought_level", "").lower() or None
    if raw_thought not in THOUGHT_LEVELS:
        raw_thought = None

    return {
        "name": _str_meta("name") or fallback_name,
        "display_name": _str_meta("display_name") or _str_meta("displayName"),
        "description": _str_meta("description"),
        "goal": _str_meta("goal"),
        "icon": raw_icon if raw_icon in AGENT_ICONS else "robot",
        "color": raw_color if raw_color in AGENT_COLORS else "cyan",
        "scope": raw_scope if raw_scope in AGENT_SCOPES else "personal",
        "workspace": _str_meta("workspace") or None,
        "extra_dirs": _list_meta("extra_dirs"),
        "skills": _list_meta("skills"),
        "rules": _list_meta("rules"),
        "mcp_servers": _list_meta("mcp_servers"),
        "default_model": _str_meta("default_model") or None,
        "default_thought_level": raw_thought,
        "default_sandbox": bool(meta.get("default_sandbox", False))
        if isinstance(meta.get("default_sandbox"), bool)
        else False,
        "prompt": body,
    }


def _extract_json_object(raw_text: str) -> dict[str, Any] | None:
    """Extract the first valid JSON object from plain or Markdown-fenced model output."""
    cleaned = (raw_text or "").strip()
    if not cleaned:
        return None
    fenced = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", cleaned, flags=re.DOTALL | re.IGNORECASE)
    candidates = [fenced.group(1)] if fenced else []
    candidates.append(cleaned)
    first_brace = cleaned.find("{")
    last_brace = cleaned.rfind("}")
    if first_brace >= 0 and last_brace > first_brace:
        candidates.append(cleaned[first_brace : last_brace + 1])
    for cand in candidates:
        try:
            parsed = json.loads(cand)
            if isinstance(parsed, dict):
                return parsed
        except json.JSONDecodeError:
            continue
    return None


def _atomic_write_text(path: Path, content: str, mode: int = 0o600) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=f".{path.name}.", dir=str(path.parent))
    try:
        os.chmod(fd, mode)
        os.write(fd, content.encode("utf-8"))
        os.fsync(fd)
        os.close(fd)
        fd = -1
        os.replace(tmp_path, path)
    except Exception:
        if fd >= 0:
            try:
                os.close(fd)
            except OSError:
                pass
        try:
            os.unlink(tmp_path)
        except OSError:
            pass
        raise


def _parse_mcp_list_output(text: str) -> dict[str, dict[str, str]]:
    """Parse `agy mcp list` tabular output into name -> {type, status, target}."""
    out: dict[str, dict[str, str]] = {}
    lines = [ln.rstrip() for ln in text.splitlines() if ln.strip()]
    if not lines or lines[0].strip().lower().startswith("no mcp servers"):
        return out
    for line in lines:
        parts = re.split(r"\s{2,}|\t+", line.strip(), maxsplit=3)
        if len(parts) < 3:
            continue
        if parts[0].upper() == "NAME" and parts[1].upper() == "TYPE":
            continue
        out[parts[0]] = {
            "type": parts[1].lower(),
            "status": parts[2].lower(),
            "target": parts[3] if len(parts) > 3 else "",
        }
    return out


class EcosystemManager:
    """Manages models, agents, MCP servers, plugins, and allowlisted settings.json keys."""

    def __init__(self, config: GatewayConfig, supervisor: SessionSupervisor) -> None:
        self._config = config
        self._supervisor = supervisor
        self.oauth = McpOAuthManager(config)

    @property
    def gateway_prefs_path(self) -> Path:
        return self._config.config_dir / "gateway_prefs.json"

    @property
    def mcp_config_path(self) -> Path:
        return self._config.gemini_dir / "config" / "mcp_config.json"

    @property
    def settings_path(self) -> Path:
        return self._config.gemini_dir / "settings.json"

    @property
    def cli_settings_path(self) -> Path:
        return self._config.agy_cli_dir / "settings.json"

    async def _run_agy(
        self,
        args: list[str],
        *,
        timeout: float = 15.0,
    ) -> tuple[int, str, str]:
        return await run_agy_cli(self._config, args, timeout=timeout)

    # ── Models ───────────────────────────────────────────────────────────────

    async def list_models(self) -> dict[str, Any]:
        rc, stdout, stderr = await self._run_agy(["models"])
        if rc != 0:
            raise GatewayError(
                502,
                "acp_upstream_error",
                redact_text((stderr or stdout or "agy models failed").strip()),
            )
        default_id, items = _parse_models_output(stdout)
        prefs = read_json_file(self.gateway_prefs_path, {})
        gw_model = prefs.get("model") if isinstance(prefs, dict) else None
        gw_thought = prefs.get("thought_level") if isinstance(prefs, dict) else None
        return {
            "default_model_id": default_id,
            "gateway_default_model": gw_model,
            "gateway_default_thought_level": gw_thought,
            "items": items,
        }

    def set_default_model(self, model: str, thought_level: str | None = None) -> dict[str, Any]:
        cleaned_model = (model or "").strip()
        if not cleaned_model or "\x00" in cleaned_model or "\n" in cleaned_model or "\r" in cleaned_model:
            raise GatewayError(422, "validation_error", "model must be a non-empty string.")
        if cleaned_model.startswith("-"):
            raise GatewayError(400, "bad_request", "model must not start with '-'.")
        cleaned_thought: str | None = None
        if thought_level is not None:
            cleaned_thought = thought_level.strip().lower()
            if cleaned_thought not in THOUGHT_LEVELS:
                raise GatewayError(
                    422,
                    "validation_error",
                    f"thought_level must be one of {sorted(THOUGHT_LEVELS)}.",
                )

        prefs = read_json_file(self.gateway_prefs_path, {})
        if not isinstance(prefs, dict):
            prefs = {}
        prefs["model"] = cleaned_model
        if cleaned_thought is not None:
            prefs["thought_level"] = cleaned_thought
        atomic_write_json(self.gateway_prefs_path, prefs, mode=0o600)
        return {
            "model": prefs.get("model"),
            "thought_level": prefs.get("thought_level"),
        }

    # ── Agents ───────────────────────────────────────────────────────────────

    def _scan_agents_dir(
        self,
        directory: Path,
        source: str,
        editable: bool,
        *,
        scope: str = "personal",
        project_path: str | None = None,
    ) -> dict[tuple[str, str, str], dict[str, Any]]:
        found: dict[tuple[str, str, str], dict[str, Any]] = {}
        if not directory.is_dir() or os.path.islink(directory):
            return found
        real_dir = os.path.realpath(directory)
        for entry in sorted(os.listdir(real_dir)):
            if not entry.endswith(".md"):
                continue
            full = os.path.join(real_dir, entry)
            if os.path.islink(full):
                continue
            real_file = os.path.realpath(full)
            if not is_subpath(real_file, real_dir) or real_file == real_dir:
                continue
            if not os.path.isfile(real_file):
                continue
            slug = entry[:-3]
            try:
                raw = Path(real_file).read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            parsed = _parse_agent_markdown(raw, slug)
            agent_name = parsed["name"]
            effective_scope = "team" if project_path else scope
            effective_workspace = parsed["workspace"] or project_path
            key = (effective_scope, project_path or "", agent_name)
            found[key] = {
                "name": agent_name,
                "slug": slug,
                "display_name": parsed["display_name"] or agent_name,
                "description": parsed["description"],
                "goal": parsed["goal"],
                "icon": parsed["icon"],
                "color": parsed["color"],
                "scope": effective_scope,
                "project_path": project_path,
                "workspace": effective_workspace,
                "extra_dirs": parsed["extra_dirs"],
                "skills": parsed["skills"],
                "rules": parsed["rules"],
                "mcp_servers": parsed["mcp_servers"],
                "default_model": parsed["default_model"],
                "default_thought_level": parsed["default_thought_level"],
                "default_sandbox": parsed["default_sandbox"],
                "prompt": parsed["prompt"],
                "source": source,
                "editable": editable,
            }
        return found

    def _collect_team_agent_roots(self, workspace: str | None = None) -> list[str]:
        roots: list[str] = []
        seen_real: set[str] = set()

        def _maybe_add(raw_path: str | None) -> None:
            if not raw_path or not raw_path.strip():
                return
            try:
                validated = validate_workspace_dir(raw_path, self._config)
            except GatewayError:
                return
            real = os.path.realpath(validated)
            if real in seen_real:
                return
            seen_real.add(real)
            roots.append(validated)

        if workspace:
            _maybe_add(workspace)
        for proj in self.list_projects().get("items") or []:
            if isinstance(proj, dict):
                _maybe_add(str(proj.get("path") or ""))
        _maybe_add(str(self._config.default_cwd))
        return roots

    def _resolve_team_agents_dir(self, project_path: str, *, create: bool = False) -> tuple[str, Path]:
        logical_project = validate_workspace_dir(project_path, self._config)
        real_project = os.path.realpath(logical_project)
        dot_agents = Path(real_project) / ".agents"
        if os.path.islink(dot_agents):
            raise GatewayError(403, "forbidden", "Project .agents directory must not be a symlink.")
        agents_dir = dot_agents / "agents"
        if os.path.islink(agents_dir):
            raise GatewayError(403, "forbidden", "Project .agents/agents directory must not be a symlink.")
        if create:
            agents_dir.mkdir(parents=True, exist_ok=True)
        real_agents = os.path.realpath(agents_dir) if agents_dir.exists() else os.path.normpath(str(agents_dir))
        if not is_subpath(real_agents, real_project) or real_agents == real_project:
            raise GatewayError(403, "forbidden", "Project agents directory escapes workspace root.")
        return logical_project, Path(real_agents)

    async def list_agents(self, *, workspace: str | None = None) -> dict[str, Any]:
        rc, stdout, _stderr = await self._run_agy(["agent"])
        cli_names: list[str] = []
        if rc == 0:
            for ln in stdout.splitlines():
                val = ln.strip()
                if val:
                    cli_names.append(val)

        merged: dict[tuple[str, str, str], dict[str, Any]] = {}
        merged.update(
            self._scan_agents_dir(
                self._config.gemini_dir / "agents",
                "gemini",
                False,
                scope="personal",
            )
        )
        merged.update(
            self._scan_agents_dir(
                self._config.agy_cli_dir / "agents",
                "antigravity-cli",
                True,
                scope="personal",
            )
        )
        for team_root in self._collect_team_agent_roots(workspace):
            try:
                logical_root, team_dir = self._resolve_team_agents_dir(team_root, create=False)
            except GatewayError:
                continue
            merged.update(
                self._scan_agents_dir(
                    team_dir,
                    "project",
                    True,
                    scope="team",
                    project_path=logical_root,
                )
            )
        for name in cli_names:
            key = ("personal", "", name)
            if key not in merged:
                merged[key] = {
                    "name": name,
                    "slug": name,
                    "display_name": name,
                    "description": "",
                    "goal": "",
                    "icon": "robot",
                    "color": "cyan",
                    "scope": "personal",
                    "project_path": None,
                    "workspace": None,
                    "extra_dirs": [],
                    "skills": [],
                    "rules": [],
                    "mcp_servers": [],
                    "default_model": None,
                    "default_thought_level": None,
                    "default_sandbox": False,
                    "prompt": "",
                    "source": "cli",
                    "editable": False,
                }
        items = sorted(
            merged.values(),
            key=lambda x: (x["scope"] != "personal", str(x["name"]), str(x.get("project_path") or "")),
        )
        return {"items": items}

    def upsert_agent(
        self,
        *,
        name: str,
        description: str,
        prompt: str,
        display_name: str = "",
        goal: str = "",
        icon: str = "robot",
        color: str = "cyan",
        scope: str = "personal",
        project_path: str | None = None,
        workspace: str | None = None,
        extra_dirs: list[str] | None = None,
        skills: list[str] | None = None,
        rules: list[str] | None = None,
        mcp_servers: list[str] | None = None,
        default_model: str | None = None,
        default_thought_level: str | None = None,
        default_sandbox: bool = False,
    ) -> dict[str, Any]:
        slug = _validate_flag_safe_name(name, pattern=AGENT_SLUG_RE, label="agent name")
        if not isinstance(prompt, str) or not prompt.strip():
            raise GatewayError(422, "validation_error", "Agent prompt must be non-empty.")

        clean_scope = (scope or "personal").strip().lower()
        if clean_scope not in AGENT_SCOPES:
            raise GatewayError(
                422,
                "validation_error",
                f"Agent scope must be one of {sorted(AGENT_SCOPES)}.",
            )

        clean_icon = (icon or "robot").strip().lower()
        if clean_icon not in AGENT_ICONS:
            raise GatewayError(
                422,
                "validation_error",
                f"Unsupported agent icon: {icon!r}.",
            )

        clean_color = (color or "cyan").strip().lower()
        if clean_color not in AGENT_COLORS:
            raise GatewayError(
                422,
                "validation_error",
                f"Unsupported agent color: {color!r}.",
            )

        clean_display = (display_name or "").replace("\r", " ").replace("\n", " ").replace("\x00", "").strip()[:80]
        clean_desc = (description or "").replace("\r", " ").replace("\n", " ").replace("\x00", "").strip()[:240]
        clean_goal = (goal or "").replace("\r", " ").replace("\n", " ").replace("\x00", "").strip()[:500]
        if not clean_desc and clean_goal:
            clean_desc = clean_goal[:240]

        clean_workspace: str | None = None
        if workspace and workspace.strip():
            clean_workspace = validate_workspace_dir(workspace.strip(), self._config)

        clean_extra_dirs: list[str] = []
        for raw_dir in (extra_dirs or [])[:12]:
            if isinstance(raw_dir, str) and raw_dir.strip():
                validated_extra = validate_workspace_dir(raw_dir.strip(), self._config)
                if validated_extra not in clean_extra_dirs:
                    clean_extra_dirs.append(validated_extra)

        def _clean_ref_list(raw_items: list[str] | None, *, pattern: re.Pattern[str], label: str) -> list[str]:
            out: list[str] = []
            for item in (raw_items or [])[:24]:
                if not isinstance(item, str) or not item.strip():
                    continue
                safe_item = _validate_flag_safe_name(item.strip(), pattern=pattern, label=label)
                if safe_item not in out:
                    out.append(safe_item)
            return out

        clean_skills = _clean_ref_list(skills, pattern=SKILL_RULE_SLUG_RE, label="skill slug")
        clean_rules = _clean_ref_list(rules, pattern=SKILL_RULE_SLUG_RE, label="rule slug")
        clean_mcps = _clean_ref_list(mcp_servers, pattern=MCP_NAME_RE, label="MCP server name")

        clean_model: str | None = None
        if default_model and default_model.strip():
            cand_model = default_model.strip()
            if cand_model.startswith("-") or any(c in cand_model for c in ("\x00", "\n", "\r")):
                raise GatewayError(422, "validation_error", "Invalid default_model value.")
            clean_model = cand_model[:128]

        clean_thought: str | None = None
        if default_thought_level and default_thought_level.strip():
            cand_thought = default_thought_level.strip().lower()
            if cand_thought not in THOUGHT_LEVELS:
                raise GatewayError(
                    422,
                    "validation_error",
                    f"default_thought_level must be one of {sorted(THOUGHT_LEVELS)}.",
                )
            clean_thought = cand_thought

        logical_project: str | None = None
        if clean_scope == "team":
            target_proj = (project_path or "").strip() or (clean_workspace or "")
            if not target_proj:
                raise GatewayError(
                    422,
                    "validation_error",
                    "Team agents require a project_path (or workspace) directory.",
                )
            logical_project, agents_dir = self._resolve_team_agents_dir(target_proj, create=True)
            if clean_workspace is None:
                clean_workspace = logical_project
            file_mode = 0o644
            source_label = "project"
        else:
            agents_dir = self._config.agy_cli_dir / "agents"
            agents_dir.mkdir(parents=True, exist_ok=True)
            file_mode = 0o600
            source_label = "antigravity-cli"

        real_dir = os.path.realpath(agents_dir)
        target = Path(real_dir) / f"{slug}.md"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Agent path must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_dir) or real_target == real_dir:
            raise GatewayError(403, "forbidden", "Agent path escapes agents directory.")

        fm_lines = [
            "---",
            f"name: {slug}",
            f"description: {_format_frontmatter_scalar(clean_desc)}",
        ]
        if clean_display and clean_display != slug:
            fm_lines.append(f"display_name: {_format_frontmatter_scalar(clean_display)}")
        if clean_icon != "robot":
            fm_lines.append(f"icon: {clean_icon}")
        if clean_color != "cyan":
            fm_lines.append(f"color: {clean_color}")
        if clean_goal:
            fm_lines.append(f"goal: {_format_frontmatter_scalar(clean_goal)}")
        if clean_scope != "personal":
            fm_lines.append(f"scope: {clean_scope}")
        if clean_workspace:
            fm_lines.append(f"workspace: {_format_frontmatter_scalar(clean_workspace)}")
        if clean_extra_dirs:
            fm_lines.append(f"extra_dirs: {json.dumps(clean_extra_dirs)}")
        if clean_skills:
            fm_lines.append(f"skills: {json.dumps(clean_skills)}")
        if clean_rules:
            fm_lines.append(f"rules: {json.dumps(clean_rules)}")
        if clean_mcps:
            fm_lines.append(f"mcp_servers: {json.dumps(clean_mcps)}")
        if clean_model:
            fm_lines.append(f"default_model: {_format_frontmatter_scalar(clean_model)}")
        if clean_thought:
            fm_lines.append(f"default_thought_level: {clean_thought}")
        if default_sandbox:
            fm_lines.append("default_sandbox: true")
        fm_lines.append("---")

        body = prompt.rstrip() + "\n"
        content = "\n".join(fm_lines) + "\n" + body
        _atomic_write_text(Path(real_target), content, mode=file_mode)
        return {
            "name": slug,
            "slug": slug,
            "display_name": clean_display or slug,
            "description": clean_desc,
            "goal": clean_goal,
            "icon": clean_icon,
            "color": clean_color,
            "scope": clean_scope,
            "project_path": logical_project,
            "workspace": clean_workspace,
            "extra_dirs": clean_extra_dirs,
            "skills": clean_skills,
            "rules": clean_rules,
            "mcp_servers": clean_mcps,
            "default_model": clean_model,
            "default_thought_level": clean_thought,
            "default_sandbox": bool(default_sandbox),
            "prompt": body.rstrip("\n"),
            "source": source_label,
            "editable": True,
        }

    def delete_agent(
        self,
        name: str,
        *,
        scope: str = "personal",
        project_path: str | None = None,
    ) -> dict[str, Any]:
        slug = _validate_flag_safe_name(name, pattern=AGENT_SLUG_RE, label="agent name")
        clean_scope = (scope or "personal").strip().lower()
        if clean_scope not in AGENT_SCOPES:
            raise GatewayError(422, "validation_error", f"Agent scope must be one of {sorted(AGENT_SCOPES)}.")

        if clean_scope == "team":
            if not project_path or not project_path.strip():
                raise GatewayError(422, "validation_error", "Deleting a team agent requires project_path.")
            _logical_proj, agents_dir = self._resolve_team_agents_dir(project_path.strip(), create=False)
        else:
            agents_dir = self._config.agy_cli_dir / "agents"

        if not agents_dir.is_dir():
            raise GatewayError(404, "not_found", f"Agent not found: {slug}")
        real_dir = os.path.realpath(agents_dir)
        target = Path(real_dir) / f"{slug}.md"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Agent path must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_dir) or real_target == real_dir:
            raise GatewayError(403, "forbidden", "Agent path escapes agents directory.")
        if not os.path.isfile(real_target):
            raise GatewayError(404, "not_found", f"Agent not found: {slug}")
        os.unlink(real_target)
        return {"deleted": True, "name": slug, "scope": clean_scope}

    async def generate_agent_draft(self, req: GenerateAgentRequest) -> dict[str, Any]:
        """Use a fast, read-only sandboxed `agy -p` turn to draft a custom agent from a plain-English goal."""
        clean_goal = (req.goal or "").strip()
        if not clean_goal:
            raise GatewayError(422, "validation_error", "Please describe what this agent should accomplish.")
        if len(clean_goal) > 2000:
            raise GatewayError(422, "validation_error", "Goal description must be 2000 characters or fewer.")

        clean_scope = (req.scope or "personal").strip().lower()
        if clean_scope not in AGENT_SCOPES:
            raise GatewayError(422, "validation_error", f"Agent scope must be one of {sorted(AGENT_SCOPES)}.")

        validated_cwd: str | None = None
        if req.workspace and req.workspace.strip():
            validated_cwd = validate_workspace_dir(req.workspace.strip(), self._config)

        clean_model = (req.model or DEFAULT_AGENT_DRAFT_MODEL).strip()
        if not clean_model or clean_model.startswith("-") or any(c in clean_model for c in ("\x00", "\n", "\r")):
            raise GatewayError(422, "validation_error", "Invalid model name for agent drafting.")

        clean_hint_name = (req.display_name or "").replace("\r", " ").replace("\n", " ").strip()[:80]
        clean_skills = [s.strip() for s in (req.skills or [])[:16] if isinstance(s, str) and s.strip()]
        clean_rules = [r.strip() for r in (req.rules or [])[:16] if isinstance(r, str) and r.strip()]
        clean_mcps = [m.strip() for m in (req.mcp_servers or [])[:16] if isinstance(m, str) and m.strip()]

        resource_lines: list[str] = []
        if validated_cwd:
            resource_lines.append(f"- Primary workspace: {Path(validated_cwd).name}")
        if clean_skills:
            resource_lines.append(f"- Attached skills: {', '.join(clean_skills)}")
        if clean_rules:
            resource_lines.append(f"- Attached rules: {', '.join(clean_rules)}")
        if clean_mcps:
            resource_lines.append(f"- Attached MCP servers: {', '.join(clean_mcps)}")
        resources_block = "\n".join(resource_lines) if resource_lines else "- None specified"

        meta_prompt = (
            "You are designing a custom Antigravity AI agent configuration.\n"
            "Do NOT edit files, do NOT run shell commands, and do NOT call tools.\n"
            "Return ONLY a single valid JSON object (no surrounding prose) with these exact keys:\n"
            '- "display_name": short, friendly 2-4 word title (e.g. "Release Helper")\n'
            '- "slug": lowercase slug matching ^[a-z0-9][a-z0-9_-]{0,63}$\n'
            f'- "icon": one of {sorted(AGENT_ICONS)}\n'
            f'- "color": one of {sorted(AGENT_COLORS)}\n'
            '- "description": crisp one-sentence summary (under 140 chars)\n'
            '- "prompt": clear, actionable Markdown system instructions tailored to the goal and attached resources\n\n'
            f"Scope: {'Shared team agent (checked into project repo)' if clean_scope == 'team' else 'Personal agent (for me)'}\n"
            f"Preferred name (optional): {clean_hint_name or '(pick a great one)'}\n"
            f"Goal: {clean_goal}\n"
            f"Attached resources:\n{resources_block}\n"
        )

        args = [
            "-p",
            meta_prompt,
            "--mode",
            "plan",
            "--output-format",
            "text",
            "--disable-slash-commands",
            "--sandbox",
            "--effort",
            "low",
            "--print-timeout",
            "45s",
            "--model",
            clean_model,
        ]

        async with _get_agent_draft_semaphore():
            rc, stdout, stderr = await run_agy_cli(
                self._config,
                args,
                cwd=validated_cwd,
                timeout=50.0,
            )

        raw_out = redact_text(stdout.strip())
        if rc != 0 and not raw_out:
            detail = redact_text(stderr.strip()) or f"agy -p exited with code {rc}"
            raise GatewayError(502, "acp_upstream_error", detail)

        parsed = _extract_json_object(raw_out)
        if parsed:
            gen_display = str(parsed.get("display_name") or clean_hint_name or "Custom Agent").strip()[:80]
            gen_slug = _slugify_agent_name(str(parsed.get("slug") or gen_display))
            gen_icon = str(parsed.get("icon") or "robot").strip().lower()
            if gen_icon not in AGENT_ICONS:
                gen_icon = "robot"
            gen_color = str(parsed.get("color") or "cyan").strip().lower()
            if gen_color not in AGENT_COLORS:
                gen_color = "cyan"
            gen_desc = str(parsed.get("description") or clean_goal[:140]).replace("\n", " ").strip()[:240]
            gen_prompt = str(parsed.get("prompt") or "").strip()
        else:
            gen_display = clean_hint_name or "Custom Agent"
            gen_slug = _slugify_agent_name(gen_display)
            gen_icon = "sparkles"
            gen_color = "cyan"
            gen_desc = clean_goal[:140]
            gen_prompt = raw_out

        if not gen_prompt:
            gen_prompt = f"You are {gen_display}.\n\n## Goal\n{clean_goal}\n"

        return {
            "display_name": gen_display,
            "slug": gen_slug,
            "icon": gen_icon,
            "color": gen_color,
            "description": gen_desc,
            "goal": clean_goal,
            "prompt": gen_prompt,
            "model_used": clean_model,
        }

    # ── MCP Servers ──────────────────────────────────────────────────────────

    def _read_masked_mcp_config(self) -> dict[str, dict[str, Any]]:
        raw = read_json_file(self.mcp_config_path, {})
        if not isinstance(raw, dict):
            return {}
        servers = raw.get("mcpServers")
        if not isinstance(servers, dict):
            return {}
        out: dict[str, dict[str, Any]] = {}
        for name, entry in servers.items():
            if not isinstance(name, str) or not isinstance(entry, dict):
                continue
            disabled = bool(entry.get("disabled", False))
            raw_env = entry.get("env")
            env_raw: dict[str, Any] = raw_env if isinstance(raw_env, dict) else {}
            raw_hdr = entry.get("headers")
            hdr_raw: dict[str, Any] = raw_hdr if isinstance(raw_hdr, dict) else {}
            masked_env = {str(k): REDACTED for k in sorted(env_raw.keys())}
            masked_hdrs = {str(k): REDACTED for k in sorted(hdr_raw.keys())}
            server_url = entry.get("serverUrl")
            command = entry.get("command")
            raw_args = entry.get("args")
            args: list[Any] = raw_args if isinstance(raw_args, list) else []
            srv_type = "http" if server_url else "stdio"
            out[name] = {
                "name": name,
                "type": srv_type,
                "disabled": disabled,
                "status": "disabled" if disabled else "enabled",
                "command": command,
                "args": [str(a) for a in args],
                "server_url": server_url,
                "env": masked_env,
                "headers": masked_hdrs,
                "env_keys": sorted(masked_env.keys()),
                "header_keys": sorted(masked_hdrs.keys()),
                "oauth_status": (
                    self.oauth.get_server_oauth_status(name, entry)
                    if srv_type == "http"
                    else None
                ),
            }
        return out

    async def list_mcp_servers(self) -> dict[str, Any]:
        rc, stdout, stderr = await self._run_agy(["mcp", "list"])
        if rc != 0:
            raise GatewayError(
                502,
                "acp_upstream_error",
                redact_text((stderr or stdout or "agy mcp list failed").strip()),
            )
        cli_map = _parse_mcp_list_output(stdout)
        cfg_map = self._read_masked_mcp_config()

        all_names = sorted(set(cli_map.keys()) | set(cfg_map.keys()))
        items: list[dict[str, Any]] = []
        for name in all_names:
            if name in cfg_map:
                item = dict(cfg_map[name])
                if name in cli_map:
                    item["status"] = cli_map[name]["status"]
                    item["disabled"] = cli_map[name]["status"] == "disabled"
                items.append(item)
            else:
                cli_entry = cli_map[name]
                items.append(
                    {
                        "name": name,
                        "type": cli_entry["type"],
                        "disabled": cli_entry["status"] == "disabled",
                        "status": cli_entry["status"],
                        "command": cli_entry["target"] if cli_entry["type"] == "stdio" else None,
                        "args": [],
                        "server_url": cli_entry["target"] if cli_entry["type"] == "http" else None,
                        "env": {},
                        "headers": {},
                        "env_keys": [],
                        "header_keys": [],
                    }
                )
        return {"items": items}

    async def add_mcp_server(self, req: CreateMcpRequest) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(req.name, pattern=MCP_NAME_RE, label="MCP server name")
        srv_type = (req.type or "").strip().lower()
        if srv_type not in ("stdio", "http"):
            raise GatewayError(422, "validation_error", "MCP server type must be 'stdio' or 'http'.")

        target = (req.target or "").strip()
        if not target:
            raise GatewayError(400, "bad_request", "MCP server target must be non-empty.")
        if target.startswith("-"):
            raise GatewayError(400, "bad_request", "MCP server target must not start with '-'.")
        if "\x00" in target or "\n" in target or "\r" in target:
            raise GatewayError(400, "bad_request", "MCP server target contains invalid control characters.")
        if srv_type == "http" and not target.startswith(("https://", "http://")):
            raise GatewayError(422, "validation_error", "HTTP MCP target must start with http:// or https://.")

        # Flags MUST precede <name> per R7
        argv: list[str] = ["mcp", "add", "--type", srv_type]
        for k, v in req.env.items():
            if not ENV_KEY_RE.match(k):
                raise GatewayError(422, "validation_error", f"Invalid env var name: {k!r}")
            if "\x00" in v or "\n" in v or "\r" in v:
                raise GatewayError(400, "bad_request", "Env value contains invalid control characters.")
            argv.extend(["-e", f"{k}={v}"])
        for k, v in req.headers.items():
            if not k or ":" in k or "\x00" in k or "\n" in k or "\r" in k:
                raise GatewayError(422, "validation_error", f"Invalid header name: {k!r}")
            if "\x00" in v or "\n" in v or "\r" in v:
                raise GatewayError(400, "bad_request", "Header value contains invalid control characters.")
            argv.extend(["-H", f"{k}: {v}"])

        for arg in req.args:
            if "\x00" in arg:
                raise GatewayError(400, "bad_request", "MCP arg contains null byte.")

        argv.extend([safe_name, target, *req.args])
        rc, stdout, stderr = await self._run_agy(argv)
        if rc != 0:
            raise GatewayError(
                502,
                "acp_upstream_error",
                redact_text((stderr or stdout or "agy mcp add failed").strip()),
            )
        if srv_type == "http" and req.oauth_client_id and req.oauth_client_id.strip():
            self.oauth.save_manual_oauth_credentials(
                safe_name,
                client_id=req.oauth_client_id,
                client_secret=req.oauth_client_secret,
            )
        cfg_map = self._read_masked_mcp_config()
        return cfg_map.get(
            safe_name,
            {
                "name": safe_name,
                "type": srv_type,
                "disabled": False,
                "status": "enabled",
                "command": target if srv_type == "stdio" else None,
                "args": list(req.args),
                "server_url": target if srv_type == "http" else None,
                "env": {k: REDACTED for k in sorted(req.env.keys())},
                "headers": {k: REDACTED for k in sorted(req.headers.keys())},
                "env_keys": sorted(req.env.keys()),
                "header_keys": sorted(req.headers.keys()),
                "oauth_status": (
                    self.oauth.get_server_oauth_status(safe_name)
                    if srv_type == "http"
                    else None
                ),
            },
        )

    async def start_mcp_oauth(
        self,
        name: str,
        req: StartMcpOAuthRequest | None = None,
    ) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        body = req or StartMcpOAuthRequest()
        return await self.oauth.start_oauth(
            safe_name,
            client_id=body.client_id,
            client_secret=body.client_secret,
            scopes=body.scopes,
        )

    async def complete_mcp_oauth(
        self,
        name: str,
        req: CompleteMcpOAuthRequest,
    ) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        return await self.oauth.complete_oauth(
            safe_name,
            flow_id=req.flow_id,
            code=req.code,
        )

    async def refresh_mcp_oauth(self, name: str) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        return await self.oauth.refresh_oauth(safe_name)

    def sign_out_mcp_oauth(self, name: str) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        return self.oauth.sign_out_oauth(safe_name)

    async def set_mcp_enabled(self, name: str, *, enabled: bool) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        subcmd = "enable" if enabled else "disable"
        rc, stdout, stderr = await self._run_agy(["mcp", subcmd, safe_name])
        if rc != 0:
            err_msg = redact_text((stderr or stdout or f"agy mcp {subcmd} failed").strip())
            if "not found" in err_msg.lower():
                raise GatewayError(404, "not_found", err_msg)
            raise GatewayError(502, "acp_upstream_error", err_msg)
        return {"name": safe_name, "disabled": not enabled, "status": "enabled" if enabled else "disabled"}

    async def remove_mcp_server(self, name: str) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=MCP_NAME_RE, label="MCP server name")
        rc, stdout, stderr = await self._run_agy(["mcp", "remove", safe_name])
        if rc != 0:
            err_msg = redact_text((stderr or stdout or "agy mcp remove failed").strip())
            if "not found" in err_msg.lower():
                raise GatewayError(404, "not_found", err_msg)
            raise GatewayError(502, "acp_upstream_error", err_msg)
        return {"deleted": True, "name": safe_name}

    # ── Plugins ──────────────────────────────────────────────────────────────

    def _scan_builtin_plugins(self) -> list[dict[str, Any]]:
        builtin_dir = self._config.agy_cli_dir / "builtin" / "plugins"
        if not builtin_dir.is_dir():
            return []
        real_base = os.path.realpath(builtin_dir)
        items: list[dict[str, Any]] = []
        for entry in sorted(os.listdir(real_base)):
            p_dir = os.path.join(real_base, entry)
            if os.path.islink(p_dir) or not os.path.isdir(p_dir):
                continue
            real_pdir = os.path.realpath(p_dir)
            if not is_subpath(real_pdir, real_base) or real_pdir == real_base:
                continue
            manifest: dict[str, Any] = {}
            for rel in (
                "plugin.json",
                os.path.join(".gemini-plugin", "plugin.json"),
                os.path.join(".claude-plugin", "plugin.json"),
            ):
                cand = os.path.join(real_pdir, rel)
                if os.path.islink(cand):
                    continue
                real_cand = os.path.realpath(cand)
                if is_subpath(real_cand, real_pdir) and os.path.isfile(real_cand):
                    loaded = read_json_file(Path(real_cand), {})
                    if isinstance(loaded, dict):
                        manifest = loaded
                        break
            items.append(
                {
                    "name": str(manifest.get("name") or entry),
                    "display_name": str(manifest.get("displayName") or manifest.get("name") or entry),
                    "description": str(manifest.get("description") or ""),
                    "version": manifest.get("version"),
                    "builtin": True,
                    "enabled": True,
                }
            )
        return items

    async def list_plugins(self) -> dict[str, Any]:
        rc, stdout, stderr = await self._run_agy(["plugin", "list", "--json"])
        if rc != 0:
            raise GatewayError(
                502,
                "acp_upstream_error",
                redact_text((stderr or stdout or "agy plugin list failed").strip()),
            )
        try:
            parsed = json.loads(stdout) if stdout.strip() else []
        except json.JSONDecodeError as exc:
            raise GatewayError(502, "acp_upstream_error", "Invalid JSON from `agy plugin list --json`.") from exc
        items = parsed if isinstance(parsed, list) else []
        return {
            "items": items,
            "builtins": self._scan_builtin_plugins(),
        }

    async def validate_plugin(self, *, target: str, strict: bool = False) -> dict[str, Any]:
        safe_target = _validate_plugin_target(target, self._config)
        args = ["plugin", "validate", safe_target]
        if strict:
            args.append("--strict")
        args.append("--json")
        rc, stdout, stderr = await self._run_agy(args, timeout=30.0)
        parsed_report: Any = None
        if stdout.strip():
            try:
                parsed_report = json.loads(stdout)
            except json.JSONDecodeError:
                parsed_report = None
        if parsed_report is None and rc != 0:
            raise GatewayError(
                400,
                "bad_request",
                redact_text((stderr or stdout or "Plugin validation failed").strip()),
            )
        return {
            "valid": rc == 0,
            "strict": strict,
            "report": parsed_report,
            "errors": redact_text(stderr.strip()),
        }

    async def install_plugin(self, *, target: str) -> dict[str, Any]:
        safe_target = _validate_plugin_target(target, self._config)
        rc, stdout, stderr = await self._run_agy(["plugin", "install", safe_target], timeout=30.0)
        if rc != 0:
            err_msg = redact_text((stderr or stdout or "agy plugin install failed").strip())
            if "must be a directory" in err_msg.lower() or "no such file" in err_msg.lower():
                raise GatewayError(400, "bad_request", err_msg)
            raise GatewayError(502, "acp_upstream_error", err_msg)
        return {
            "installed": True,
            "target": safe_target,
            "output": redact_text(stdout.strip()),
        }

    async def set_plugin_enabled(self, name: str, *, enabled: bool) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=PLUGIN_NAME_RE, label="plugin name")
        subcmd = "enable" if enabled else "disable"
        rc, stdout, stderr = await self._run_agy(["plugin", subcmd, safe_name])
        if rc != 0:
            err_msg = redact_text((stderr or stdout or f"agy plugin {subcmd} failed").strip())
            if "not found" in err_msg.lower() or "not installed" in err_msg.lower():
                raise GatewayError(404, "not_found", err_msg)
            raise GatewayError(502, "acp_upstream_error", err_msg)
        return {"name": safe_name, "enabled": enabled, "status": "enabled" if enabled else "disabled"}

    async def uninstall_plugin(self, name: str) -> dict[str, Any]:
        safe_name = _validate_flag_safe_name(name, pattern=PLUGIN_NAME_RE, label="plugin name")
        rc, stdout, stderr = await self._run_agy(["plugin", "uninstall", safe_name])
        if rc != 0:
            err_msg = redact_text((stderr or stdout or "agy plugin uninstall failed").strip())
            if "not found" in err_msg.lower() or "not installed" in err_msg.lower():
                raise GatewayError(404, "not_found", err_msg)
            raise GatewayError(502, "acp_upstream_error", err_msg)
        return {"deleted": True, "name": safe_name}

    # ── Allowlisted Settings ─────────────────────────────────────────────────

    def get_settings(self) -> dict[str, Any]:
        """Return ONLY allowlisted settings keys plus gateway preferences."""
        raw = read_json_file(self.settings_path, {})
        if not isinstance(raw, dict):
            raw = {}
        raw_general = raw.get("general")
        general_out: dict[str, bool] = {}
        if isinstance(raw_general, dict):
            for key in sorted(SETTINGS_ALLOWLIST["general"]):
                if key in raw_general and isinstance(raw_general[key], bool):
                    general_out[key] = raw_general[key]

        prefs = read_json_file(self.gateway_prefs_path, {})
        if not isinstance(prefs, dict):
            prefs = {}
        return {
            "settings": {"general": general_out},
            "gateway_prefs": {
                "model": prefs.get("model"),
                "thought_level": prefs.get("thought_level"),
            },
            "allowlist": [f"general.{k}" for k in sorted(SETTINGS_ALLOWLIST["general"])],
        }

    def patch_settings(self, payload: dict[str, Any]) -> dict[str, Any]:
        """Validate strictly against allowlist and atomically rewrite ~/.gemini/settings.json."""
        if not isinstance(payload, dict):
            raise GatewayError(422, "validation_error", "Settings payload must be a JSON object.")
        if not payload:
            raise GatewayError(400, "bad_request", "No allowlisted settings provided.")

        updates: dict[str, dict[str, bool]] = {}
        for top_key, top_val in payload.items():
            if top_key not in SETTINGS_ALLOWLIST:
                raise GatewayError(
                    403,
                    "forbidden",
                    f"Setting key '{top_key}' is not allowlisted.",
                )
            if not isinstance(top_val, dict):
                raise GatewayError(
                    422,
                    "validation_error",
                    f"Setting section '{top_key}' must be a JSON object.",
                )
            if not top_val:
                raise GatewayError(400, "bad_request", f"Setting section '{top_key}' cannot be empty.")
            allowed_subkeys = SETTINGS_ALLOWLIST[top_key]
            sec_updates: dict[str, bool] = {}
            for sub_key, sub_val in top_val.items():
                if sub_key not in allowed_subkeys:
                    raise GatewayError(
                        403,
                        "forbidden",
                        f"Setting key '{top_key}.{sub_key}' is not allowlisted.",
                    )
                if not isinstance(sub_val, bool):
                    raise GatewayError(
                        422,
                        "validation_error",
                        f"Setting '{top_key}.{sub_key}' must be a boolean.",
                    )
                sec_updates[sub_key] = sub_val
            updates[top_key] = sec_updates

        existing: dict[str, Any]
        if self.settings_path.exists():
            if not self.settings_path.is_file():
                raise GatewayError(
                    409,
                    "conflict",
                    "Existing ~/.gemini/settings.json is not a regular file; refusing to overwrite.",
                )
            try:
                raw_settings_text = self.settings_path.read_text(encoding="utf-8")
            except OSError as exc:
                raise GatewayError(
                    502,
                    "acp_upstream_error",
                    f"Failed to read existing ~/.gemini/settings.json: {redact_text(str(exc))}",
                ) from exc
            try:
                parsed_existing = json.loads(raw_settings_text)
            except json.JSONDecodeError as exc:
                raise GatewayError(
                    409,
                    "conflict",
                    "Existing ~/.gemini/settings.json contains malformed JSON; refusing to overwrite.",
                ) from exc
            if not isinstance(parsed_existing, dict):
                raise GatewayError(
                    409,
                    "conflict",
                    "Existing ~/.gemini/settings.json root must be a JSON object; refusing to overwrite.",
                )
            existing = dict(parsed_existing)
        else:
            existing = {}

        for top_key, sec_updates in updates.items():
            section = existing.get(top_key)
            if not isinstance(section, dict):
                section = {}
            else:
                section = dict(section)
            section.update(sec_updates)
            existing[top_key] = section

        atomic_write_json(self.settings_path, existing, mode=0o600)
        return self.get_settings()

    # ── Antigravity CLI Allowlisted Settings (~/.gemini/antigravity-cli/settings.json) ──

    def get_cli_settings(self) -> dict[str, Any]:
        """Return ONLY allowlisted safe keys from ~/.gemini/antigravity-cli/settings.json."""
        raw = read_json_file(self.cli_settings_path, {})
        if not isinstance(raw, dict):
            raw = {}
        out: dict[str, Any] = dict(CLI_SETTINGS_DEFAULTS)
        for key in CLI_SETTINGS_BOOL_KEYS:
            if key in raw and isinstance(raw[key], bool):
                out[key] = raw[key]
        for key, allowed_vals in CLI_SETTINGS_ENUM_KEYS.items():
            if key in raw and isinstance(raw[key], str) and raw[key] in allowed_vals:
                out[key] = raw[key]
        return {
            "settings": out,
            "allowlist": sorted(set(CLI_SETTINGS_BOOL_KEYS) | set(CLI_SETTINGS_ENUM_KEYS.keys())),
        }

    def patch_cli_settings(self, payload: dict[str, Any]) -> dict[str, Any]:
        """Validate strictly against safe CLI settings allowlist and atomically update disk."""
        if not isinstance(payload, dict):
            raise GatewayError(422, "validation_error", "CLI settings payload must be a JSON object.")
        if not payload:
            raise GatewayError(400, "bad_request", "No allowlisted CLI settings provided.")

        allowed_all = set(CLI_SETTINGS_BOOL_KEYS) | set(CLI_SETTINGS_ENUM_KEYS.keys())
        updates: dict[str, Any] = {}
        for key, val in payload.items():
            if key not in allowed_all:
                raise GatewayError(403, "forbidden", f"CLI setting key '{key}' is not allowlisted.")
            if key in CLI_SETTINGS_BOOL_KEYS:
                if not isinstance(val, bool):
                    raise GatewayError(422, "validation_error", f"CLI setting '{key}' must be a boolean.")
                updates[key] = val
            else:
                if not isinstance(val, str) or val not in CLI_SETTINGS_ENUM_KEYS[key]:
                    raise GatewayError(
                        422,
                        "validation_error",
                        f"CLI setting '{key}' must be one of {sorted(CLI_SETTINGS_ENUM_KEYS[key])}.",
                    )
                updates[key] = val

        existing: dict[str, Any] = {}
        if self.cli_settings_path.exists():
            if not self.cli_settings_path.is_file():
                raise GatewayError(409, "conflict", "CLI settings.json is not a regular file.")
            try:
                parsed = json.loads(self.cli_settings_path.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError) as exc:
                raise GatewayError(409, "conflict", "Existing CLI settings.json is unreadable or malformed.") from exc
            if not isinstance(parsed, dict):
                raise GatewayError(409, "conflict", "Existing CLI settings.json root must be a JSON object.")
            existing = dict(parsed)

        existing.update(updates)
        atomic_write_json(self.cli_settings_path, existing, mode=0o600)
        return self.get_cli_settings()

    # ── Skills (~/.gemini/skills, ~/.agents/skills, builtin/skills) ──────────

    def _scan_skills_dir(self, directory: Path, source: str, editable: bool) -> list[dict[str, Any]]:
        items: list[dict[str, Any]] = []
        if not directory.is_dir():
            return items
        real_base = os.path.realpath(directory)
        for entry in sorted(os.listdir(real_base)):
            sdir = os.path.join(real_base, entry)
            if os.path.islink(sdir) or not os.path.isdir(sdir):
                continue
            real_sdir = os.path.realpath(sdir)
            if not is_subpath(real_sdir, real_base) or real_sdir == real_base:
                continue
            skill_md = os.path.join(real_sdir, "SKILL.md")
            if os.path.islink(skill_md) or not os.path.isfile(skill_md):
                continue
            real_md = os.path.realpath(skill_md)
            if not is_subpath(real_md, real_sdir):
                continue
            try:
                raw = Path(real_md).read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            parsed = _parse_agent_markdown(raw, entry)
            items.append(
                {
                    "slug": entry,
                    "name": parsed["name"],
                    "description": redact_text(parsed["description"]),
                    "content": redact_text(parsed["prompt"])[:16000],
                    "source": source,
                    "editable": editable,
                }
            )
        return items

    def list_skills(self) -> dict[str, Any]:
        by_slug: dict[str, dict[str, Any]] = {}
        for directory, source, editable in (
            (self._config.agy_cli_dir / "builtin" / "skills", "builtin", False),
            (self._config.home_dir / ".agents" / "skills", "agents", False),
            (self._config.gemini_dir / "skills", "user", True),
        ):
            for item in self._scan_skills_dir(directory, source, editable):
                by_slug[item["slug"]] = item
        return {"items": sorted(by_slug.values(), key=lambda x: (not x["editable"], x["slug"]))}

    def upsert_skill(self, *, slug: str, description: str, content: str) -> dict[str, Any]:
        safe_slug = _validate_flag_safe_name(slug, pattern=SKILL_RULE_SLUG_RE, label="skill slug")
        if not isinstance(content, str) or not content.strip():
            raise GatewayError(422, "validation_error", "Skill content must be non-empty.")
        clean_desc = (description or "").replace("\r", " ").replace("\n", " ").replace("\x00", "").strip()
        skills_base = self._config.gemini_dir / "skills"
        skills_base.mkdir(parents=True, exist_ok=True)
        real_base = os.path.realpath(skills_base)
        skill_dir = Path(real_base) / safe_slug
        if os.path.islink(skill_dir):
            raise GatewayError(403, "forbidden", "Skill directory must not be a symlink.")
        skill_dir.mkdir(parents=True, exist_ok=True)
        real_sdir = os.path.realpath(skill_dir)
        if not is_subpath(real_sdir, real_base) or real_sdir == real_base:
            raise GatewayError(403, "forbidden", "Skill directory escapes skills root.")
        target = Path(real_sdir) / "SKILL.md"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "SKILL.md must not be a symlink.")
        body = content.rstrip() + "\n"
        full_md = f"---\nname: {safe_slug}\ndescription: {clean_desc}\n---\n{body}"
        _atomic_write_text(target, full_md, mode=0o600)
        return {
            "slug": safe_slug,
            "name": safe_slug,
            "description": clean_desc,
            "content": body.rstrip("\n"),
            "source": "user",
            "editable": True,
        }

    def delete_skill(self, slug: str) -> dict[str, Any]:
        safe_slug = _validate_flag_safe_name(slug, pattern=SKILL_RULE_SLUG_RE, label="skill slug")
        skills_base = self._config.gemini_dir / "skills"
        real_base = os.path.realpath(skills_base)
        skill_dir = Path(real_base) / safe_slug
        if os.path.islink(skill_dir):
            raise GatewayError(403, "forbidden", "Skill directory must not be a symlink.")
        real_sdir = os.path.realpath(skill_dir)
        if not is_subpath(real_sdir, real_base) or real_sdir == real_base:
            raise GatewayError(403, "forbidden", "Skill directory escapes skills root.")
        skill_md = Path(real_sdir) / "SKILL.md"
        if not skill_md.is_file():
            raise GatewayError(404, "not_found", f"User skill not found: {safe_slug}")
        os.unlink(skill_md)
        try:
            os.rmdir(real_sdir)
        except OSError:
            pass
        return {"deleted": True, "slug": safe_slug}

    # ── Rules (~/.gemini/GEMINI.md and ~/.gemini/rules/*.md) ─────────────────

    def list_rules(self) -> dict[str, Any]:
        items: list[dict[str, Any]] = []
        gemini_md = self._config.gemini_dir / "GEMINI.md"
        if gemini_md.is_file() and not gemini_md.is_symlink():
            try:
                raw = gemini_md.read_text(encoding="utf-8", errors="replace")
            except OSError:
                raw = ""
            items.append(
                {
                    "slug": "gemini-global",
                    "filename": "GEMINI.md",
                    "scope": "global",
                    "content": redact_text(raw)[:16000],
                    "editable": True,
                }
            )
        rules_dir = self._config.gemini_dir / "rules"
        if rules_dir.is_dir():
            real_base = os.path.realpath(rules_dir)
            for entry in sorted(os.listdir(real_base)):
                if not entry.endswith(".md"):
                    continue
                full = os.path.join(real_base, entry)
                if os.path.islink(full) or not os.path.isfile(full):
                    continue
                real_f = os.path.realpath(full)
                if not is_subpath(real_f, real_base) or real_f == real_base:
                    continue
                try:
                    raw = Path(real_f).read_text(encoding="utf-8", errors="replace")
                except OSError:
                    continue
                items.append(
                    {
                        "slug": entry[:-3],
                        "filename": entry,
                        "scope": "rules",
                        "content": redact_text(raw)[:16000],
                        "editable": True,
                    }
                )
        return {"items": items}

    def upsert_rule(self, *, slug: str, content: str) -> dict[str, Any]:
        if not isinstance(content, str) or not content.strip():
            raise GatewayError(422, "validation_error", "Rule content must be non-empty.")
        body = content.rstrip() + "\n"
        if slug == "gemini-global":
            target = self._config.gemini_dir / "GEMINI.md"
            if target.is_symlink():
                raise GatewayError(403, "forbidden", "GEMINI.md must not be a symlink.")
            _atomic_write_text(target, body, mode=0o600)
            return {
                "slug": "gemini-global",
                "filename": "GEMINI.md",
                "scope": "global",
                "content": body.rstrip("\n"),
                "editable": True,
            }
        safe_slug = _validate_flag_safe_name(slug, pattern=SKILL_RULE_SLUG_RE, label="rule slug")
        rules_dir = self._config.gemini_dir / "rules"
        rules_dir.mkdir(parents=True, exist_ok=True)
        real_base = os.path.realpath(rules_dir)
        target = Path(real_base) / f"{safe_slug}.md"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Rule file must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_base) or real_target == real_base:
            raise GatewayError(403, "forbidden", "Rule file escapes rules directory.")
        _atomic_write_text(Path(real_target), body, mode=0o600)
        return {
            "slug": safe_slug,
            "filename": f"{safe_slug}.md",
            "scope": "rules",
            "content": body.rstrip("\n"),
            "editable": True,
        }

    def delete_rule(self, slug: str) -> dict[str, Any]:
        if slug == "gemini-global":
            raise GatewayError(400, "bad_request", "Cannot delete global GEMINI.md; edit its contents instead.")
        safe_slug = _validate_flag_safe_name(slug, pattern=SKILL_RULE_SLUG_RE, label="rule slug")
        rules_dir = self._config.gemini_dir / "rules"
        real_base = os.path.realpath(rules_dir)
        target = Path(real_base) / f"{safe_slug}.md"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Rule file must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_base) or real_target == real_base:
            raise GatewayError(403, "forbidden", "Rule file escapes rules directory.")
        if not os.path.isfile(real_target):
            raise GatewayError(404, "not_found", f"Rule not found: {safe_slug}")
        os.unlink(real_target)
        return {"deleted": True, "slug": safe_slug}

    # ── Hooks & Projects ─────────────────────────────────────────────────────

    def list_hooks(self) -> dict[str, Any]:
        items: list[dict[str, Any]] = []
        for path, source in (
            (self._config.gemini_dir / "hooks.json", "gemini"),
            (self._config.agy_cli_dir / "hooks.json", "antigravity-cli"),
        ):
            raw = read_json_file(path, None)
            if not isinstance(raw, dict):
                continue
            hooks_obj = raw.get("hooks") if isinstance(raw.get("hooks"), dict) else raw
            for event_name, entries in hooks_obj.items():
                if not isinstance(entries, list):
                    continue
                for entry in entries:
                    if not isinstance(entry, dict):
                        continue
                    matcher = redact_text(str(entry.get("matcher") or "*"))
                    nested = entry.get("hooks")
                    if isinstance(nested, list):
                        for h in nested:
                            if not isinstance(h, dict):
                                continue
                            cmd = redact_text(str(h.get("command") or h.get("prompt") or ""))
                            items.append(
                                {
                                    "event": str(event_name),
                                    "matcher": matcher,
                                    "type": str(h.get("type") or "command"),
                                    "command": cmd[:400],
                                    "source": source,
                                }
                            )
                    else:
                        cmd = redact_text(str(entry.get("command") or entry.get("prompt") or ""))
                        items.append(
                            {
                                "event": str(event_name),
                                "matcher": matcher,
                                "type": str(entry.get("type") or "command"),
                                "command": cmd[:400],
                                "source": source,
                            }
                        )
        return {"items": items}

    def list_projects(self) -> dict[str, Any]:
        items: list[dict[str, Any]] = []
        seen_paths: set[str] = set()
        for proj_dir, source in (
            (self._config.gemini_dir / "config" / "projects", "gemini"),
            (self._config.agy_cli_dir / "projects", "antigravity-cli"),
        ):
            if not proj_dir.is_dir():
                continue
            real_base = os.path.realpath(proj_dir)
            for entry in sorted(os.listdir(real_base)):
                if not entry.endswith(".json"):
                    continue
                full = os.path.join(real_base, entry)
                if os.path.islink(full) or not os.path.isfile(full):
                    continue
                data = read_json_file(Path(full), None)
                if not isinstance(data, dict):
                    continue
                raw_path = str(data.get("path") or data.get("root") or data.get("workspacePath") or "").strip()
                if not raw_path:
                    continue
                logical_path = self._config.to_logical_path(os.path.realpath(os.path.expanduser(raw_path)))
                if logical_path in seen_paths:
                    continue
                seen_paths.add(logical_path)
                items.append(
                    {
                        "id": str(data.get("id") or entry[:-5]),
                        "name": str(data.get("name") or Path(logical_path).name or entry[:-5]),
                        "path": logical_path,
                        "source": source,
                    }
                )
        return {"items": items}

    # ── Plugin Discover Catalog ──────────────────────────────────────────────

    async def discover_plugins(self) -> dict[str, Any]:
        installed_names: set[str] = set()
        try:
            pl = await self.list_plugins()
            for item in pl.get("items") or []:
                if isinstance(item, dict) and item.get("name"):
                    installed_names.add(str(item["name"]).lower())
            for b in pl.get("builtins") or []:
                if isinstance(b, dict) and b.get("name"):
                    installed_names.add(str(b["name"]).lower())
        except GatewayError:
            pass

        catalog: list[dict[str, Any]] = []
        seen: set[str] = set()
        # Scan any cached marketplace manifests under ~/.gemini/antigravity-cli/marketplaces
        mp_dir = self._config.agy_cli_dir / "marketplaces"
        if mp_dir.is_dir():
            for root, _dirs, files in os.walk(os.path.realpath(mp_dir), followlinks=False):
                for fname in files:
                    if fname != "marketplace.json":
                        continue
                    data = read_json_file(Path(root) / fname, None)
                    if not isinstance(data, dict):
                        continue
                    mp_name = str(data.get("name") or Path(root).name)
                    for plug in data.get("plugins") or []:
                        if not isinstance(plug, dict) or not plug.get("name"):
                            continue
                        pname = str(plug["name"])
                        key = pname.lower()
                        if key in seen:
                            continue
                        seen.add(key)
                        catalog.append(
                            {
                                "name": pname,
                                "display_name": str(plug.get("displayName") or pname),
                                "description": redact_text(str(plug.get("description") or "")),
                                "install_target": f"{pname}@{mp_name}",
                                "marketplace": mp_name,
                                "installed": key in installed_names,
                            }
                        )

        return {"items": catalog}


def create_ecosystem_router() -> APIRouter:
    """Create the authenticated `/api/ecosystem` FastAPI router."""
    router = APIRouter(
        prefix="/api/ecosystem",
        dependencies=[Depends(require_auth)],
        tags=["ecosystem"],
    )

    @router.get("/models")
    async def list_models(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.list_models()

    @router.put("/models/default")
    async def set_default_model(
        request: Request,
        body: SetDefaultModelRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.set_default_model(model=body.model, thought_level=body.thought_level)

    @router.get("/agents")
    async def list_agents(request: Request, workspace: str | None = None) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.list_agents(workspace=workspace)

    @router.post("/agents", status_code=201)
    async def upsert_agent(
        request: Request,
        body: CreateAgentRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.upsert_agent(
            name=body.name,
            display_name=body.display_name,
            description=body.description,
            goal=body.goal,
            prompt=body.prompt,
            icon=body.icon,
            color=body.color,
            scope=body.scope,
            project_path=body.project_path,
            workspace=body.workspace,
            extra_dirs=body.extra_dirs,
            skills=body.skills,
            rules=body.rules,
            mcp_servers=body.mcp_servers,
            default_model=body.default_model,
            default_thought_level=body.default_thought_level,
            default_sandbox=body.default_sandbox,
        )

    @router.post("/agents/generate")
    async def generate_agent_draft(
        request: Request,
        body: GenerateAgentRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.generate_agent_draft(body)

    @router.delete("/agents/{name}")
    async def delete_agent(
        request: Request,
        name: str,
        scope: str = "personal",
        project_path: str | None = None,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.delete_agent(name=name, scope=scope, project_path=project_path)

    @router.get("/mcp")
    async def list_mcp_servers(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.list_mcp_servers()

    @router.post("/mcp", status_code=201)
    async def add_mcp_server(
        request: Request,
        body: CreateMcpRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.add_mcp_server(body)

    @router.post("/mcp/{name}/enable")
    async def enable_mcp_server(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.set_mcp_enabled(name=name, enabled=True)

    @router.post("/mcp/{name}/disable")
    async def disable_mcp_server(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.set_mcp_enabled(name=name, enabled=False)

    @router.delete("/mcp/{name}")
    async def remove_mcp_server(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        res = await eco.remove_mcp_server(name=name)
        eco.sign_out_mcp_oauth(name)
        return res

    @router.post("/mcp/{name}/oauth/start")
    async def start_mcp_oauth(
        request: Request,
        name: str,
        body: StartMcpOAuthRequest | None = None,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.start_mcp_oauth(name=name, req=body)

    @router.post("/mcp/{name}/oauth/complete")
    async def complete_mcp_oauth(
        request: Request,
        name: str,
        body: CompleteMcpOAuthRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.complete_mcp_oauth(name=name, req=body)

    @router.post("/mcp/{name}/oauth/refresh")
    async def refresh_mcp_oauth(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.refresh_mcp_oauth(name=name)

    @router.delete("/mcp/{name}/oauth")
    async def sign_out_mcp_oauth(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.sign_out_mcp_oauth(name=name)

    @router.get("/plugins")
    async def list_plugins(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.list_plugins()

    @router.get("/plugins/discover")
    async def discover_plugins(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.discover_plugins()

    @router.post("/plugins/validate")
    async def validate_plugin(
        request: Request,
        body: ValidatePluginRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.validate_plugin(target=body.target, strict=body.strict)

    @router.post("/plugins/install")
    async def install_plugin(
        request: Request,
        body: InstallPluginRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.install_plugin(target=body.target)

    @router.post("/plugins/{name}/enable")
    async def enable_plugin(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.set_plugin_enabled(name=name, enabled=True)

    @router.post("/plugins/{name}/disable")
    async def disable_plugin(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.set_plugin_enabled(name=name, enabled=False)

    @router.delete("/plugins/{name}")
    async def uninstall_plugin(request: Request, name: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return await eco.uninstall_plugin(name=name)

    @router.get("/settings")
    async def get_settings(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.get_settings()

    @router.patch("/settings")
    async def patch_settings(
        request: Request,
        body: dict[str, Any] = Body(...),
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.patch_settings(body)

    @router.get("/cli-settings")
    async def get_cli_settings(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.get_cli_settings()

    @router.patch("/cli-settings")
    async def patch_cli_settings(
        request: Request,
        body: dict[str, Any] = Body(...),
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.patch_cli_settings(body)

    @router.get("/skills")
    async def list_skills(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.list_skills()

    @router.post("/skills", status_code=201)
    async def upsert_skill(
        request: Request,
        body: UpsertSkillRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.upsert_skill(slug=body.slug, description=body.description, content=body.content)

    @router.delete("/skills/{slug}")
    async def delete_skill(request: Request, slug: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.delete_skill(slug=slug)

    @router.get("/rules")
    async def list_rules(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.list_rules()

    @router.post("/rules", status_code=201)
    async def upsert_rule(
        request: Request,
        body: UpsertRuleRequest,
    ) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.upsert_rule(slug=body.slug, content=body.content)

    @router.delete("/rules/{slug}")
    async def delete_rule(request: Request, slug: str) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.delete_rule(slug=slug)

    @router.get("/hooks")
    async def list_hooks(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.list_hooks()

    @router.get("/projects")
    async def list_projects(request: Request) -> dict[str, Any]:
        eco: EcosystemManager = request.app.state.ecosystem
        return eco.list_projects()

    return router
