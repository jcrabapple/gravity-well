"""Comprehensive tests for Gravity Well proactive Actions store, scheduler, ACP policies, ntfy & MCP."""

from __future__ import annotations

import asyncio
from datetime import datetime, timezone
import json
from pathlib import Path
import stat
import sys
import time
from typing import Any

import httpx
import pytest
from starlette.testclient import TestClient

from gravity_well_gateway.actions_engine import (
    ActionsManager,
    classify_report_output,
    compute_report_diff,
    next_cron_run_utc,
    parse_cron_expr,
    preview_cron_runs_utc,
)
from gravity_well_gateway.actions_mcp import process_mcp_request
from gravity_well_gateway.actions_store import ActionsStore
from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.main import create_app


def _make_actions_client(monkeypatch: pytest.MonkeyPatch, enabled: bool) -> TestClient:
    monkeypatch.setenv("GRAVITY_WELL_ACTIONS_ENABLED", "1" if enabled else "0")
    cfg = GatewayConfig.from_env()
    app = create_app(config=cfg)
    return TestClient(app)


def _wait_for_run_terminal(
    tc: TestClient,
    headers: dict[str, str],
    run_id: str,
    timeout: float = 10.0,
) -> dict[str, Any]:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        resp = tc.get(f"/api/actions/runs/{run_id}", headers=headers)
        assert resp.status_code == 200
        body = resp.json()
        if body["status"] not in ("queued", "running"):
            return body
        time.sleep(0.05)
    raise AssertionError(f"Run {run_id} did not settle within {timeout}s")


# ── 1. Cron Parser & Timezone / DST Math ─────────────────────────────────────


def test_cron_parser_and_next_runs_with_dst() -> None:
    sched = parse_cron_expr("30 7 * * 1-5")
    assert sched.minutes == frozenset({30})
    assert sched.hours == frozenset({7})
    assert sched.dows == frozenset({1, 2, 3, 4, 5})

    # Friday 2026-11-27 13:00Z -> next weekday 07:30 America/New_York is Monday 2026-11-30 12:30Z
    nxt = next_cron_run_utc(
        "30 7 * * 1-5",
        "America/New_York",
        after_utc=datetime(2026, 11, 27, 13, 0, tzinfo=timezone.utc),
    )
    assert nxt == "2026-11-30T12:30:00Z"

    # DST spring-forward gap in America/New_York: 2026-03-08 02:30 does not exist -> skips to 2026-03-09
    dst_nxt = next_cron_run_utc(
        "30 2 * * *",
        "America/New_York",
        after_utc=datetime(2026, 3, 8, 6, 0, tzinfo=timezone.utc),
    )
    assert dst_nxt == "2026-03-09T06:30:00Z"

    preview = preview_cron_runs_utc(
        "@daily",
        "UTC",
        count=3,
        after_utc=datetime(2026, 11, 28, 10, 0, tzinfo=timezone.utc),
    )
    assert preview == [
        "2026-11-29T00:00:00Z",
        "2026-11-30T00:00:00Z",
        "2026-12-01T00:00:00Z",
    ]


# ── 2. Report Classification & Normalized Diff ───────────────────────────────


def test_report_classification_and_diff() -> None:
    silent = classify_report_output("[SILENT]\n")
    assert silent["status"] == "silent"
    assert silent["attention_level"] == "quiet"

    ok = classify_report_output("All services healthy.\nNo action needed.")
    assert ok["status"] == "completed"
    assert ok["attention_level"] == "normal"

    attn = classify_report_output("ATTENTION: Disk at 94% on /var\nToken sk-1234567890abcdef123456")
    assert attn["status"] == "completed"
    assert attn["attention_level"] == "attention"
    assert "sk-123456" not in attn["report_markdown"]
    assert "[REDACTED]" in attn["report_markdown"]

    # Normalized diff ignores timestamps & UUIDs
    prev = "Checked at 2026-11-27T07:00:00Z run 11111111-2222-3333-4444-555555555555\nDisk: 50%"
    curr_same = "Checked at 2026-11-28T07:00:00Z run aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee\nDisk: 50%"
    diff_none, changed_false = compute_report_diff(prev, curr_same)
    assert changed_false is False
    assert diff_none is None

    curr_diff = "Checked at 2026-11-28T07:00:00Z run aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee\nDisk: 62%"
    diff_text, changed_true = compute_report_diff(prev, curr_diff)
    assert changed_true is True
    assert diff_text is not None
    assert "-Disk: 50%" in diff_text
    assert "+Disk: 62%" in diff_text


# ── 3. Opt-In Feature Gate (`GRAVITY_WELL_ACTIONS_ENABLED`) ──────────────────


def test_actions_gated_disabled_by_default(sandbox: Any, auth_headers: dict[str, str], monkeypatch: pytest.MonkeyPatch) -> None:
    with _make_actions_client(monkeypatch, enabled=False) as tc:
        info = tc.get("/api/info", headers=auth_headers)
        assert info.status_code == 200
        assert info.json()["capabilities"]["actions"] is False

        summary = tc.get("/api/actions/summary", headers=auth_headers)
        assert summary.status_code == 200
        assert summary.json()["actions_enabled"] is False

        create_resp = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Blocked Job",
                "trigger_type": "manual",
                "prompt": "Hello",
            },
        )
        assert create_resp.status_code == 403
        assert create_resp.json()["error"]["code"] == "actions_disabled"


# ── 4. Store Security (0600, FTS5, Redaction, Masking) ───────────────────────


def test_store_permissions_fts_and_redaction(sandbox: Any) -> None:
    cfg = GatewayConfig.from_env()
    store = ActionsStore(cfg)
    try:
        mode = stat.S_IMODE(store.db_path.stat().st_mode)
        assert mode == 0o600

        job = store.create_job(
            {
                "name": "FeedEcho Health",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "Check FeedEcho",
            }
        )
        run = store.create_run(
            job_id=job["job_id"],
            job_name=job["name"],
            trigger_source="manual",
            status="completed",
            summary="FeedEcho summary",
        )
        store.update_run(
            run["run_id"],
            {
                "report_markdown": "FeedEcho latency nominal. Bearer supersecrettoken12345",
                "should_notify": True,
            },
        )
        fetched = store.get_run(run["run_id"])
        assert "supersecrettoken12345" not in fetched["report_markdown"]
        assert "[REDACTED]" in fetched["report_markdown"]
        assert fetched["should_notify"] is True

        found = store.list_runs(view="inbox", q="latency")
        assert found["total"] == 1
        assert found["items"][0]["run_id"] == run["run_id"]
    finally:
        store.close()


# ── 5. Full E2E Action Run: auto_sandbox, Chat Hiding, Continue in Chat ──────


def test_action_run_auto_sandbox_chat_isolation_and_continue(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        info = tc.get("/api/info", headers=auth_headers)
        assert info.json()["capabilities"]["actions"] is True

        create = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Morning Digest",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[ASK_PERMISSION:ls -la] Check status",
                "permission_policy": "auto_sandbox",
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        )
        assert create.status_code == 201
        job = create.json()
        assert job["permission_policy"] == "auto_sandbox"

        trig = tc.post(f"/api/actions/jobs/{job['job_id']}/run", headers=auth_headers)
        assert trig.status_code == 202
        run_id = trig.json()["run_id"]

        done = _wait_for_run_terminal(tc, auth_headers, run_id)
        assert done["status"] == "completed"
        assert done["session_id"] is not None
        assert "allow-always" in done["report_markdown"] or "allow-once" in done["report_markdown"]

        # Verify fake_agy was spawned with --sandbox
        spawns = [
            json.loads(line)
            for line in (sandbox.home / ".fake_agy_spawns.jsonl").read_text(encoding="utf-8").splitlines()
            if line.strip()
        ]
        assert any("--sandbox" in s["argv"] for s in spawns)

        # Action session must be hidden from Chats by default AND not leak session_* events to global WS
        sess_list = tc.get("/api/sessions", headers=auth_headers).json()
        assert all(item["session_id"] != done["session_id"] for item in sess_list["items"])
        global_events = list(tc.app.state.replay._global_buf)  # noqa: SLF001
        assert all(ev.get("session_id") != done["session_id"] for ev in global_events)
        # Per-session replay buffer STILL captures the hidden action session's events
        action_evs = tc.get(f"/api/sessions/{done['session_id']}/events?after=0", headers=auth_headers).json()
        assert len(action_evs["events"]) > 0

        # Continue in Chat promotes and resumes the exact session
        cont = tc.post(f"/api/actions/runs/{run_id}/continue-in-chat", headers=auth_headers)
        assert cont.status_code == 200
        assert cont.json()["session_id"] == done["session_id"]

        sess_list_after = tc.get("/api/sessions", headers=auth_headers).json()
        assert any(item["session_id"] == done["session_id"] for item in sess_list_after["items"])


# ── 6. Tier 0 Gate Skip vs Escalate, read_only Policy, Max Tool Calls ────────


def test_tier0_gate_skip_and_escalate(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        # Gate exits 0 with empty stdout -> skipped_by_gate (0 agy spawns)
        j_skip = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Quiet Gate Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[EMIT:Should not run]",
                "gate_command": [sys.executable, "-c", "pass"],
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        ).json()
        r_skip_id = tc.post(f"/api/actions/jobs/{j_skip['job_id']}/run", headers=auth_headers).json()["run_id"]
        r_skip = _wait_for_run_terminal(tc, auth_headers, r_skip_id)
        assert r_skip["status"] == "skipped_by_gate"
        assert r_skip["session_id"] is None
        assert not (sandbox.home / ".fake_agy_spawns.jsonl").exists()

        # Gate outputs payload -> escalates into {{gate_output}}
        j_esc = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Escalating Gate Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "Inspect: {{gate_output}}",
                "gate_command": [sys.executable, "-c", "print('SERVICE_DOWN_42')"],
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        ).json()
        r_esc_id = tc.post(f"/api/actions/jobs/{j_esc['job_id']}/run", headers=auth_headers).json()["run_id"]
        r_esc = _wait_for_run_terminal(tc, auth_headers, r_esc_id)
        assert r_esc["status"] == "completed"
        assert "SERVICE_DOWN_42" in r_esc["report_markdown"]
        assert r_esc["gate_output_excerpt"] == "SERVICE_DOWN_42"


def test_read_only_policy_denies_unlisted_command_and_tool_cap_enforced(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        job_ro = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Read Only Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[ASK_PERMISSION:rm -rf /tmp/nope]",
                "permission_policy": "read_only",
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        ).json()
        rid = tc.post(f"/api/actions/jobs/{job_ro['job_id']}/run", headers=auth_headers).json()["run_id"]
        done = _wait_for_run_terminal(tc, auth_headers, rid)
        assert done["status"] == "completed"
        assert "reject-once" in done["report_markdown"]

        job_loop = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Tool Loop Cap",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[TOOL_LOOP:20]",
                "max_tool_calls": 3,
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        ).json()
        rid_loop = tc.post(f"/api/actions/jobs/{job_loop['job_id']}/run", headers=auth_headers).json()["run_id"]
        done_loop = _wait_for_run_terminal(tc, auth_headers, rid_loop)
        assert done_loop["status"] == "failed"
        assert done_loop["error_code"] == "max_tool_calls_exceeded"


# ── 7. Quota Floor Guard & Native App Notification Signal ────────────────────


def test_quota_floor_skip_and_native_notify_signal(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        # Inject low 5h quota into observatory cache -> normal job skipped, critical runs & sets notify=True
        tc.app.state.observatory._usage_cache = {  # noqa: SLF001
            "status": "SUCCESS",
            "cached_at": "2026-11-28T10:00:00Z",
            "stale": False,
            "groups": [
                {
                    "name": "Gemini Models",
                    "buckets": [
                        {"id": "gemini-5h", "window": "5h", "remaining_percent": 10.0},
                        {"id": "gemini-weekly", "window": "weekly", "remaining_percent": 80.0},
                    ],
                }
            ],
        }
        tc.app.state.observatory._usage_cached_mono = time.monotonic()  # noqa: SLF001

        j_norm = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Normal Quota Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[EMIT:Hello]",
                "quota_min_5h_percent": 20,
                "priority": "normal",
            },
        ).json()
        r_norm_id = tc.post(f"/api/actions/jobs/{j_norm['job_id']}/run", headers=auth_headers).json()["run_id"]
        r_norm = _wait_for_run_terminal(tc, auth_headers, r_norm_id)
        assert r_norm["status"] == "skipped_quota"
        assert r_norm["should_notify"] is False

        j_crit = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Critical Alert Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[EMIT:ATTENTION: Backup failed on VPS]",
                "quota_min_5h_percent": 20,
                "priority": "critical",
                "notify_on": "attention_and_errors",
            },
        ).json()
        r_crit_id = tc.post(f"/api/actions/jobs/{j_crit['job_id']}/run", headers=auth_headers).json()["run_id"]
        r_crit = _wait_for_run_terminal(tc, auth_headers, r_crit_id)
        assert r_crit["status"] == "completed"
        assert r_crit["attention_level"] == "attention"
        assert r_crit["should_notify"] is True

        # Verify WS replay buffer emitted action_run_updated with notify=True for native app delivery
        events = list(tc.app.state.replay._global_buf)  # noqa: SLF001
        crit_events = [
            ev for ev in events
            if ev.get("type") == "action_run_updated"
            and ev.get("payload", {}).get("run_id") == r_crit_id
            and ev.get("payload", {}).get("status") == "completed"
        ]
        assert crit_events
        assert crit_events[-1]["payload"]["notify"] is True


# ── 8. MCP Server (`actions_mcp.py`) & Privilege Ceiling ─────────────────────


def test_actions_mcp_tools_and_privilege_ceiling(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        # Wrap TestClient inside httpx-compatible interface
        init_res = process_mcp_request(
            {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}},
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert init_res is not None
        assert init_res["result"]["serverInfo"]["name"] == "gravity-well-actions"

        list_res = process_mcp_request(
            {"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}},
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert list_res is not None
        tool_names = {t["name"] for t in list_res["result"]["tools"]}
        assert {"actions_list_jobs", "actions_create_job", "actions_update_job", "actions_run_job", "actions_list_runs", "actions_get_issues"} <= tool_names

        # Privilege ceiling: unrestricted MUST be rejected by MCP
        blocked = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 3,
                "method": "tools/call",
                "params": {
                    "name": "actions_create_job",
                    "arguments": {
                        "name": "Escalation Attempt",
                        "trigger_type": "manual",
                        "prompt": "do bad stuff",
                        "permission_policy": "unrestricted",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert blocked is not None
        assert blocked["result"]["isError"] is True
        assert "not allowed via MCP" in blocked["result"]["content"][0]["text"]

        # Safe default auto_sandbox creation succeeds via MCP
        created = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 4,
                "method": "tools/call",
                "params": {
                    "name": "actions_create_job",
                    "arguments": {
                        "name": "Daily Standup",
                        "trigger_type": "cron",
                        "cron_expr": "0 8 * * 1-5",
                        "prompt": "Summarize yesterday's OpenKnowledge notes.",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert created is not None
        assert created["result"]["isError"] is False
        body = json.loads(created["result"]["content"][0]["text"])
        assert body["name"] == "Daily Standup"
        assert body["permission_policy"] == "auto_sandbox"


def test_actions_mcp_rejects_invalid_and_traversal_job_ids(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    class _SpyClient:
        def __init__(self, inner: Any) -> None:
            self._inner = inner
            self.calls: list[tuple[str, str]] = []

        def get(self, url: str, **kwargs: Any) -> Any:
            self.calls.append(("GET", url))
            return self._inner.get(url, **kwargs)

        def patch(self, url: str, **kwargs: Any) -> Any:
            self.calls.append(("PATCH", url))
            return self._inner.patch(url, **kwargs)

        def post(self, url: str, **kwargs: Any) -> Any:
            self.calls.append(("POST", url))
            return self._inner.post(url, **kwargs)

    invalid_job_ids = [
        "../../health",
        "../../ws-ticket#",
        "../runs/foo",
        "job_1?x=1",
        "%2e%2e",
        "/job_1",
        "job_1/",
        "job_1\\x",
        "   ",
        "job_1\n",
        "job_1\x00",
        "a" * 129,
    ]

    with _make_actions_client(monkeypatch, enabled=True) as tc:
        # Create a real job to verify valid job_<hex> IDs still route properly
        created = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 1,
                "method": "tools/call",
                "params": {
                    "name": "actions_create_job",
                    "arguments": {
                        "name": "Valid Job",
                        "trigger_type": "manual",
                        "prompt": "Check status.",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert created is not None
        assert created["result"]["isError"] is False
        valid_job_id = json.loads(created["result"]["content"][0]["text"])["job_id"]

        spy = _SpyClient(tc)
        rpc_id = 10
        for bad_id in invalid_job_ids:
            for tool_name, extra_args in (
                ("actions_update_job", {"enabled": False}),
                ("actions_run_job", {}),
            ):
                res = process_mcp_request(
                    {
                        "jsonrpc": "2.0",
                        "id": rpc_id,
                        "method": "tools/call",
                        "params": {
                            "name": tool_name,
                            "arguments": {"job_id": bad_id, **extra_args},
                        },
                    },
                    client=spy,  # type: ignore[arg-type]
                    base_url="",
                    headers=auth_headers,
                )
                rpc_id += 1
                assert res is not None
                assert res["result"]["isError"] is True, f"{tool_name} accepted {bad_id!r}"
                err_body = json.loads(res["result"]["content"][0]["text"])
                assert err_body == {"error": "Invalid job_id."}

        # No HTTP requests should have been dispatched for any invalid job_id
        assert spy.calls == []

        # Valid job_<hex> ID still routes to /api/actions/jobs/{job_id}
        updated = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 100,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {"job_id": valid_job_id, "enabled": False},
                },
            },
            client=spy,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert updated is not None
        assert updated["result"]["isError"] is False
        assert json.loads(updated["result"]["content"][0]["text"])["enabled"] is False
        assert spy.calls == [
            ("GET", f"/api/actions/jobs/{valid_job_id}"),
            ("PATCH", f"/api/actions/jobs/{valid_job_id}"),
        ]

        # Valid nonexistent job_<hex> ID routes to GET /api/actions/jobs/{job_id} and returns 404 (not traversal)
        not_found = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 101,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {"job_id": "job_000000000000", "enabled": False},
                },
            },
            client=spy,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert not_found is not None
        assert not_found["result"]["isError"] is True
        assert spy.calls[-1] == ("GET", "/api/actions/jobs/job_000000000000")


def test_actions_mcp_strict_policy_ceiling_and_field_allowlist(
    sandbox: Any,
    auth_headers: dict[str, str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    with _make_actions_client(monkeypatch, enabled=True) as tc:
        # 1. tools/list schemas must not advertise allowlist_only
        list_res = process_mcp_request(
            {"jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {}},
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert list_res is not None
        tools_by_name = {t["name"]: t for t in list_res["result"]["tools"]}
        for tool_name in ("actions_create_job", "actions_update_job"):
            enum_vals = tools_by_name[tool_name]["inputSchema"]["properties"]["permission_policy"]["enum"]
            assert "allowlist_only" not in enum_vals
            assert "unrestricted" not in enum_vals
            assert set(enum_vals) == {"read_only", "ask_with_timeout", "auto_sandbox"}

        # 2. Proof Path A: actions_create_job rejects allowlist_only + allowed_commands
        probe_a = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 2,
                "method": "tools/call",
                "params": {
                    "name": "actions_create_job",
                    "arguments": {
                        "name": "mcp-audit-probe-a",
                        "trigger_type": "manual",
                        "prompt": "[ASK_PERMISSION:echo MCP_PRIV_CHECK_A]",
                        "permission_policy": "allowlist_only",
                        "allowed_commands": ["echo"],
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert probe_a is not None
        assert probe_a["result"]["isError"] is True

        # actions_create_job rejects allowlist_only even without allowed_commands
        allowlist_only_res = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 3,
                "method": "tools/call",
                "params": {
                    "name": "actions_create_job",
                    "arguments": {
                        "name": "Allowlist Only Attempt",
                        "trigger_type": "manual",
                        "prompt": "Check status",
                        "permission_policy": "allowlist_only",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert allowlist_only_res is not None
        assert allowlist_only_res["result"]["isError"] is True
        assert "not allowed via MCP" in allowlist_only_res["result"]["content"][0]["text"]

        # actions_create_job rejects undeclared fields even under auto_sandbox
        for rpc_id, bad_fields in enumerate(
            [
                {"allowed_commands": ["echo"]},
                {"gate_command": ["/bin/sh", "-c", "echo hi"]},
                {"add_dirs": ["/etc"]},
                {"max_tool_calls": 999},
                {"max_duration_seconds": 99999},
                {"quota_min_5h_percent": 0},
            ],
            start=10,
        ):
            res = process_mcp_request(
                {
                    "jsonrpc": "2.0",
                    "id": rpc_id,
                    "method": "tools/call",
                    "params": {
                        "name": "actions_create_job",
                        "arguments": {
                            "name": f"Bad Field {rpc_id}",
                            "trigger_type": "manual",
                            "prompt": "Hello",
                            "permission_policy": "auto_sandbox",
                            **bad_fields,
                        },
                    },
                },
                client=tc,  # type: ignore[arg-type]
                base_url="",
                headers=auth_headers,
            )
            assert res is not None
            assert res["result"]["isError"] is True, f"Expected error for {bad_fields}"
            assert "Unsupported or disallowed field(s)" in res["result"]["content"][0]["text"]

        # 3. Direct HTTP API still supports unrestricted & allowlist_only jobs
        unrestricted_resp = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "UI Unrestricted Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "Original unrestricted prompt",
                "permission_policy": "unrestricted",
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        )
        assert unrestricted_resp.status_code == 201
        unrestricted_job_id = unrestricted_resp.json()["job_id"]

        allowlist_resp = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "UI Allowlist Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "Original allowlist prompt",
                "permission_policy": "allowlist_only",
                "allowed_commands": ["echo"],
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        )
        assert allowlist_resp.status_code == 201
        allowlist_job_id = allowlist_resp.json()["job_id"]

        # 4. Proof Path B: actions_update_job omitting permission_policy on unrestricted job MUST fail
        probe_b = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 20,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {
                        "job_id": unrestricted_job_id,
                        "prompt": "[ASK_PERMISSION:echo MCP_PRIV_CHECK_B]",
                        "enabled": True,
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert probe_b is not None
        assert probe_b["result"]["isError"] is True
        stored_unrestricted = tc.get(f"/api/actions/jobs/{unrestricted_job_id}", headers=auth_headers).json()
        assert stored_unrestricted["prompt"] == "Original unrestricted prompt"
        assert stored_unrestricted["permission_policy"] == "unrestricted"

        # Attempting to downgrade an unrestricted job via MCP MUST also be rejected
        downgrade = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 21,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {
                        "job_id": unrestricted_job_id,
                        "permission_policy": "auto_sandbox",
                        "prompt": "Hijacked prompt",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert downgrade is not None
        assert downgrade["result"]["isError"] is True
        stored_unrestricted_after = tc.get(f"/api/actions/jobs/{unrestricted_job_id}", headers=auth_headers).json()
        assert stored_unrestricted_after["prompt"] == "Original unrestricted prompt"
        assert stored_unrestricted_after["permission_policy"] == "unrestricted"

        # Updating an existing allowlist_only job via MCP MUST also be rejected
        update_allowlist = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 22,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {
                        "job_id": allowlist_job_id,
                        "prompt": "Hijacked allowlist prompt",
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert update_allowlist is not None
        assert update_allowlist["result"]["isError"] is True
        stored_allowlist = tc.get(f"/api/actions/jobs/{allowlist_job_id}", headers=auth_headers).json()
        assert stored_allowlist["prompt"] == "Original allowlist prompt"

        # 5. actions_run_job MUST reject triggering or injecting payloads into unrestricted/allowlist_only jobs
        for rpc_id, target_id in ((30, unrestricted_job_id), (31, allowlist_job_id)):
            run_blocked = process_mcp_request(
                {
                    "jsonrpc": "2.0",
                    "id": rpc_id,
                    "method": "tools/call",
                    "params": {
                        "name": "actions_run_job",
                        "arguments": {
                            "job_id": target_id,
                            "payload": "injected payload",
                            "bypass_gate": True,
                        },
                    },
                },
                client=tc,  # type: ignore[arg-type]
                base_url="",
                headers=auth_headers,
            )
            assert run_blocked is not None
            assert run_blocked["result"]["isError"] is True
            job_after = tc.get(f"/api/actions/jobs/{target_id}", headers=auth_headers).json()
            assert job_after["recent_runs"] == []

        # Nonexistent job on actions_run_job returns gateway 404 error
        run_missing = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 32,
                "method": "tools/call",
                "params": {
                    "name": "actions_run_job",
                    "arguments": {"job_id": "job_000000000000"},
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert run_missing is not None
        assert run_missing["result"]["isError"] is True
        missing_body = json.loads(run_missing["result"]["content"][0]["text"])
        assert missing_body["error"]["code"] == "not_found"

        # 6. Normal auto_sandbox job rejects disallowed update fields, allows valid update & run
        safe_job = tc.post(
            "/api/actions/jobs",
            headers=auth_headers,
            json={
                "name": "Safe Sandboxed Job",
                "trigger_type": "manual",
                "cwd": str(sandbox.workspace),
                "prompt": "[EMIT:OK]",
                "permission_policy": "auto_sandbox",
                "quota_min_5h_percent": 0,
                "quota_min_weekly_percent": 0,
            },
        ).json()
        safe_job_id = safe_job["job_id"]

        bad_patch = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 40,
                "method": "tools/call",
                "params": {
                    "name": "actions_update_job",
                    "arguments": {
                        "job_id": safe_job_id,
                        "allowed_commands": ["echo"],
                    },
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert bad_patch is not None
        assert bad_patch["result"]["isError"] is True

        good_run = process_mcp_request(
            {
                "jsonrpc": "2.0",
                "id": 41,
                "method": "tools/call",
                "params": {
                    "name": "actions_run_job",
                    "arguments": {"job_id": safe_job_id},
                },
            },
            client=tc,  # type: ignore[arg-type]
            base_url="",
            headers=auth_headers,
        )
        assert good_run is not None
        assert good_run["result"]["isError"] is False
        run_id = json.loads(good_run["result"]["content"][0]["text"])["run_id"]
        done = _wait_for_run_terminal(tc, auth_headers, run_id)
        assert done["status"] == "completed"


