"""Proactive Actions scheduler, zero-dep cron evaluator, gate runner, and ACP driver."""

from __future__ import annotations

import asyncio
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
import difflib
import os
import re
import time
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from .actions_store import (
    ActionsStore,
    VALID_MISFIRE_POLICIES,
    VALID_NOTIFY_ON,
    VALID_PERMISSION_POLICIES,
    VALID_PRIORITIES,
    VALID_SESSION_MODES,
    VALID_TRIGGER_TYPES,
)
from .cli_runner import run_scrubbed_subprocess
from .config import (
    GatewayConfig,
    GatewayError,
    is_subpath,
    utc_now_iso,
    validate_workspace_dir,
)
from .observatory import ObservatoryManager
from .redaction import redact_text
from .replay import ReplayHub
from .supervisor import SessionSupervisor, _has_forbidden_shell_operators, _validate_agent_slug

MAX_GATE_OUTPUT_CHARS = 8192
MAX_AUTO_PAUSE_FAILURES = 5
ROLLING_ROTATE_FRACTION = 0.60

CRON_MACROS: dict[str, str] = {
    "@hourly": "0 * * * *",
    "@daily": "0 0 * * *",
    "@midnight": "0 0 * * *",
    "@weekly": "0 0 * * 0",
    "@monthly": "0 0 1 * *",
    "@yearly": "0 0 1 1 *",
    "@annually": "0 0 1 1 *",
}

MONTH_NAMES: dict[str, int] = {
    "jan": 1, "feb": 2, "mar": 3, "apr": 4, "may": 5, "jun": 6,
    "jul": 7, "aug": 8, "sep": 9, "oct": 10, "nov": 11, "dec": 12,
}
DOW_NAMES: dict[str, int] = {
    "sun": 0, "mon": 1, "tue": 2, "wed": 3, "thu": 4, "fri": 5, "sat": 6,
}

_ISO_TS_RE = re.compile(
    r"\b\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?\b"
)
_UUID_RE = re.compile(
    r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"
)
_ATTENTION_POSITIVE_RE = re.compile(
    r"(?im)^(?:#+\s*)?(?:\*\*)?(?:ATTENTION|ALERT|CRITICAL|DEGRADED|FAILED|ACTION NEEDED|ACTION REQUIRED|NEEDS YOUR DECISION)\b"
)
_ATTENTION_NEGATION_RE = re.compile(
    r"(?i)\b(?:no\s+action\s+(?:needed|required)|not\s+degraded|no\s+errors?|zero\s+errors?|all\s+clear)\b"
)
_SILENT_MARKER_RE = re.compile(r"(?im)^\[SILENT\]\s*$")


@dataclass(frozen=True)
class CronSchedule:
    """Parsed standard 5-field Vixie cron schedule."""

    minutes: frozenset[int]
    hours: frozenset[int]
    doms: frozenset[int]
    months: frozenset[int]
    dows: frozenset[int]  # 0=Sun..6=Sat
    dom_wildcard: bool
    dow_wildcard: bool


def _parse_cron_token(
    raw: str,
    *,
    lo: int,
    hi: int,
    names: dict[str, int] | None = None,
    wrap_seven_to_zero: bool = False,
) -> int:
    tok = raw.strip().lower()
    if names and tok in names:
        return names[tok]
    if not tok.isdigit():
        raise GatewayError(422, "validation_error", f"Invalid cron token: {raw!r}")
    val = int(tok)
    if wrap_seven_to_zero and val == 7:
        return 0
    if val < lo or val > hi:
        raise GatewayError(
            422,
            "validation_error",
            f"Cron value {val} out of range [{lo}..{hi}].",
        )
    return val


def _parse_cron_field(
    field: str,
    *,
    lo: int,
    hi: int,
    names: dict[str, int] | None = None,
    wrap_seven_to_zero: bool = False,
) -> tuple[frozenset[int], bool]:
    cleaned = field.strip()
    if not cleaned:
        raise GatewayError(422, "validation_error", "Empty cron field.")
    is_wildcard = cleaned == "*"
    out: set[int] = set()
    for part in cleaned.split(","):
        part = part.strip()
        if not part:
            raise GatewayError(422, "validation_error", f"Malformed cron field: {field!r}")
        step = 1
        if "/" in part:
            base, raw_step = part.split("/", 1)
            if not raw_step.isdigit() or int(raw_step) <= 0:
                raise GatewayError(422, "validation_error", f"Invalid cron step: {part!r}")
            step = int(raw_step)
        else:
            base = part

        if base == "*":
            start, end = lo, hi
        elif "-" in base:
            raw_a, raw_b = base.split("-", 1)
            start = _parse_cron_token(
                raw_a, lo=lo, hi=hi, names=names, wrap_seven_to_zero=wrap_seven_to_zero
            )
            end = _parse_cron_token(
                raw_b, lo=lo, hi=hi, names=names, wrap_seven_to_zero=wrap_seven_to_zero
            )
            if wrap_seven_to_zero and raw_b.strip() == "7":
                end = 7
            if start > end:
                raise GatewayError(
                    422, "validation_error", f"Invalid cron range {start}-{end} in {field!r}"
                )
        else:
            val = _parse_cron_token(
                base, lo=lo, hi=hi, names=names, wrap_seven_to_zero=wrap_seven_to_zero
            )
            if "/" in part:
                start, end = val, hi
            else:
                out.add(val)
                continue

        for v in range(start, end + 1, step):
            out.add(0 if (wrap_seven_to_zero and v == 7) else v)

    if not out:
        raise GatewayError(422, "validation_error", f"Cron field matched no values: {field!r}")
    return frozenset(out), is_wildcard


def parse_cron_expr(expr: str) -> CronSchedule:
    """Parse a standard 5-field cron expression or macro (`@daily`, `@hourly`, etc.)."""
    raw = (expr or "").strip()
    if not raw:
        raise GatewayError(422, "validation_error", "cron_expr must not be empty.")
    expanded = CRON_MACROS.get(raw.lower(), raw)
    parts = expanded.split()
    if len(parts) != 5:
        raise GatewayError(
            422,
            "validation_error",
            f"cron_expr must have 5 space-separated fields (min hour dom mon dow): {expr!r}",
        )
    minutes, _ = _parse_cron_field(parts[0], lo=0, hi=59)
    hours, _ = _parse_cron_field(parts[1], lo=0, hi=23)
    doms, dom_wild = _parse_cron_field(parts[2], lo=1, hi=31)
    months, _ = _parse_cron_field(parts[3], lo=1, hi=12, names=MONTH_NAMES)
    dows, dow_wild = _parse_cron_field(
        parts[4], lo=0, hi=6, names=DOW_NAMES, wrap_seven_to_zero=True
    )
    return CronSchedule(
        minutes=minutes,
        hours=hours,
        doms=doms,
        months=months,
        dows=dows,
        dom_wildcard=dom_wild,
        dow_wildcard=dow_wild,
    )


def _validate_timezone(tz_name: str) -> ZoneInfo:
    cleaned = (tz_name or "").strip() or "America/New_York"
    try:
        return ZoneInfo(cleaned)
    except ZoneInfoNotFoundError as exc:
        raise GatewayError(422, "validation_error", f"Unknown IANA timezone: {cleaned!r}") from exc


def _cron_dow(dt: datetime) -> int:
    # Python weekday(): Mon=0..Sun=6 -> Cron: Sun=0, Mon=1..Sat=6
    return (dt.weekday() + 1) % 7


def _day_matches(sched: CronSchedule, dt: datetime) -> bool:
    dom_ok = dt.day in sched.doms
    dow_ok = _cron_dow(dt) in sched.dows
    if sched.dom_wildcard and sched.dow_wildcard:
        return True
    if sched.dom_wildcard:
        return dow_ok
    if sched.dow_wildcard:
        return dom_ok
    # Standard Vixie cron OR semantics when both DOM and DOW are restricted
    return dom_ok or dow_ok


def next_cron_run_utc(
    expr: str,
    tz_name: str = "America/New_York",
    *,
    after_utc: datetime | None = None,
) -> str:
    """Compute the next matching UTC ISO-8601 timestamp strictly after `after_utc`."""
    sched = parse_cron_expr(expr)
    tz = _validate_timezone(tz_name)
    base_utc = (after_utc or datetime.now(timezone.utc)).astimezone(timezone.utc)
    # Advance at least 1 minute forward, zeroing seconds
    cand_utc = base_utc.replace(second=0, microsecond=0) + timedelta(minutes=1)
    local_dt = cand_utc.astimezone(tz)

    max_year = local_dt.year + 5
    while local_dt.year <= max_year:
        if local_dt.month not in sched.months:
            if local_dt.month == 12:
                local_dt = local_dt.replace(year=local_dt.year + 1, month=1, day=1, hour=0, minute=0)
            else:
                local_dt = local_dt.replace(month=local_dt.month + 1, day=1, hour=0, minute=0)
            continue

        if not _day_matches(sched, local_dt):
            next_day = (local_dt + timedelta(days=1)).replace(hour=0, minute=0)
            local_dt = next_day
            continue

        if local_dt.hour not in sched.hours:
            higher_hours = [h for h in sched.hours if h > local_dt.hour]
            if higher_hours:
                local_dt = local_dt.replace(hour=min(higher_hours), minute=min(sched.minutes))
            else:
                local_dt = (local_dt + timedelta(days=1)).replace(hour=0, minute=0)
            continue

        if local_dt.minute not in sched.minutes:
            higher_mins = [m for m in sched.minutes if m > local_dt.minute]
            if higher_mins:
                local_dt = local_dt.replace(minute=min(higher_mins))
            else:
                local_dt = (local_dt + timedelta(hours=1)).replace(minute=0)
            continue

        # Verify wall-clock exists (not inside DST spring-forward gap)
        as_utc = local_dt.astimezone(timezone.utc)
        roundtrip = as_utc.astimezone(tz)
        if (
            roundtrip.year == local_dt.year
            and roundtrip.month == local_dt.month
            and roundtrip.day == local_dt.day
            and roundtrip.hour == local_dt.hour
            and roundtrip.minute == local_dt.minute
            and as_utc > base_utc
        ):
            return as_utc.strftime("%Y-%m-%dT%H:%M:%SZ")

        local_dt = (as_utc + timedelta(minutes=1)).astimezone(tz)

    raise GatewayError(422, "validation_error", f"Cron expression never matches within 5 years: {expr!r}")


def preview_cron_runs_utc(
    expr: str,
    tz_name: str = "America/New_York",
    *,
    count: int = 3,
    after_utc: datetime | None = None,
) -> list[str]:
    runs: list[str] = []
    cursor = after_utc or datetime.now(timezone.utc)
    for _ in range(max(1, min(count, 10))):
        nxt = next_cron_run_utc(expr, tz_name, after_utc=cursor)
        runs.append(nxt)
        cursor = parse_iso_utc(nxt)
    return runs


def parse_iso_utc(raw: str) -> datetime:
    cleaned = (raw or "").strip()
    if not cleaned:
        raise GatewayError(422, "validation_error", "Timestamp must not be empty.")
    try:
        dt = datetime.fromisoformat(cleaned.replace("Z", "+00:00"))
    except ValueError as exc:
        raise GatewayError(422, "validation_error", f"Invalid ISO-8601 timestamp: {raw!r}") from exc
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def _normalize_for_diff(text: str) -> list[str]:
    norm = _ISO_TS_RE.sub("<TS>", text)
    norm = _UUID_RE.sub("<UUID>", norm)
    return [line.rstrip() for line in norm.strip().splitlines()]


def compute_report_diff(previous_text: str | None, current_text: str) -> tuple[str | None, bool]:
    """Compute unified diff against previous run, ignoring timestamps/UUIDs."""
    if not previous_text or not previous_text.strip():
        return None, True
    prev_norm = _normalize_for_diff(previous_text)
    curr_norm = _normalize_for_diff(current_text)
    if prev_norm == curr_norm:
        return None, False
    diff_lines = list(
        difflib.unified_diff(
            previous_text.strip().splitlines(),
            current_text.strip().splitlines(),
            fromfile="previous",
            tofile="current",
            lineterm="",
            n=2,
        )
    )
    diff_text = "\n".join(diff_lines)
    if len(diff_text) > 32_768:
        diff_text = diff_text[:32_768] + "\n... [diff truncated]"
    return diff_text, True


def classify_report_output(raw_text: str) -> dict[str, Any]:
    """Parse optional status/summary headers, `[SILENT]` marker, and attention heuristics."""
    text = redact_text(raw_text.strip())
    if not text:
        return {
            "status": "completed",
            "attention_level": "normal",
            "attention_reason": None,
            "summary": "(Empty response)",
            "report_markdown": "",
        }

    explicit_status: str | None = None
    explicit_summary: str | None = None
    body_lines = text.splitlines()
    consumed = 0
    for idx, line in enumerate(body_lines[:6]):
        stripped = line.strip()
        if not stripped:
            if consumed > 0:
                consumed = idx + 1
            break
        m_st = re.match(r"(?i)^(?:X-GW-)?status\s*:\s*(ok|silent|attention|error)\s*$", stripped)
        if m_st:
            explicit_status = m_st.group(1).lower()
            consumed = idx + 1
            continue
        m_sum = re.match(r"(?i)^(?:X-GW-)?summary\s*:\s*(.+)$", stripped)
        if m_sum:
            explicit_summary = m_sum.group(1).strip()[:200]
            consumed = idx + 1
            continue
        break

    clean_body = "\n".join(body_lines[consumed:]).strip() if consumed else text
    if explicit_status == "silent" or _SILENT_MARKER_RE.match(clean_body):
        return {
            "status": "silent",
            "attention_level": "quiet",
            "attention_reason": None,
            "summary": explicit_summary or "Silent run (nothing noteworthy).",
            "report_markdown": clean_body,
        }

    # Derive first non-heading/non-empty line as summary fallback
    summary = explicit_summary
    if not summary:
        for line in clean_body.splitlines():
            s = line.strip().lstrip("#*- ").strip()
            if s:
                summary = s[:180]
                break
    summary = summary or "Action completed."

    attention_level = "normal"
    attention_reason: str | None = None

    if explicit_status == "error":
        attention_level = "error"
        attention_reason = "Report marked status: error"
    elif explicit_status == "attention":
        attention_level = "attention"
        attention_reason = "Report marked status: attention"
    else:
        head_window = "\n".join(clean_body.splitlines()[:8])
        if _ATTENTION_POSITIVE_RE.search(head_window) and not _ATTENTION_NEGATION_RE.search(head_window):
            attention_level = "attention"
            attention_reason = "Report flagged attention keyword"

    return {
        "status": "completed",
        "attention_level": attention_level,
        "attention_reason": attention_reason,
        "summary": summary,
        "report_markdown": clean_body,
    }


def validate_gate_command(gate_command: Sequence[str], config: GatewayConfig) -> list[str]:
    """Validate optional Tier 0 deterministic gate argv list (shell=False, no metachars)."""
    cleaned = [str(tok) for tok in gate_command if str(tok) != ""]
    if not cleaned:
        return []
    if len(cleaned) > 32:
        raise GatewayError(422, "validation_error", "gate_command has too many arguments (max 32).")
    exe = cleaned[0].strip()
    if not exe or _has_forbidden_shell_operators(exe) or exe.startswith("-"):
        raise GatewayError(422, "validation_error", f"Invalid gate_command executable: {exe!r}")
    for tok in cleaned:
        if "\x00" in tok or "\n" in tok or "\r" in tok:
            raise GatewayError(422, "validation_error", "gate_command contains forbidden control characters.")
    if "/" in exe:
        real_exe = os.path.realpath(os.path.expanduser(exe))
        for denied in config.denied_dirs:
            if is_subpath(real_exe, denied):
                raise GatewayError(403, "forbidden", "gate_command targets a protected directory.")
    return cleaned


def _quota_group_for_model(model_id: str) -> str:
    low = (model_id or "").lower()
    if "claude" in low or "gpt" in low:
        return "claude"
    return "gemini"


class ActionsManager:
    """Supervises proactive scheduled/webhook/manual Antigravity Actions."""

    def __init__(
        self,
        config: GatewayConfig,
        store: ActionsStore,
        supervisor: SessionSupervisor,
        observatory: ObservatoryManager,
        replay: ReplayHub,
        *,
        tick_seconds: float = 15.0,
    ) -> None:
        self._config = config
        self._store = store
        self._supervisor = supervisor
        self._observatory = observatory
        self._replay = replay
        self._tick_seconds = tick_seconds

        self._semaphore = asyncio.Semaphore(config.actions_max_concurrent)
        self._wakeup = asyncio.Event()
        self._scheduler_task: asyncio.Task[None] | None = None
        self._active_tasks: dict[str, asyncio.Task[None]] = {}
        self._active_run_sessions: dict[str, str] = {}
        self._last_prune_mono: float = 0.0
        self._stopping = False

    @property
    def enabled(self) -> bool:
        return bool(self._config.actions_enabled)

    def _require_enabled(self) -> None:
        if not self.enabled:
            raise GatewayError(
                403,
                "actions_disabled",
                "Proactive Actions are disabled on this gateway. Set GRAVITY_WELL_ACTIONS_ENABLED=1 in gateway.env to opt in.",
            )

    async def start(self) -> None:
        self._stopping = False
        self._store.recover_interrupted_runs()
        if not self.enabled:
            return
        self._handle_startup_misfires()
        self._store.prune_quiet_runs(self._config.actions_keep_quiet_days)
        self._last_prune_mono = time.monotonic()
        self._scheduler_task = asyncio.create_task(self._scheduler_loop())

    async def shutdown(self) -> None:
        self._stopping = True
        self._wakeup.set()
        if self._scheduler_task is not None:
            self._scheduler_task.cancel()
            try:
                await self._scheduler_task
            except (asyncio.CancelledError, Exception):
                pass
            self._scheduler_task = None
        for task in list(self._active_tasks.values()):
            task.cancel()
        if self._active_tasks:
            await asyncio.gather(*self._active_tasks.values(), return_exceptions=True)
        self._active_tasks.clear()
        self._active_run_sessions.clear()
        self._store.close()

    def _handle_startup_misfires(self) -> None:
        now = datetime.now(timezone.utc)
        now_iso = now.strftime("%Y-%m-%dT%H:%M:%SZ")
        cutoff_24h = now - timedelta(hours=24)
        for job in self._store.list_jobs():
            if not job["enabled"] or job["trigger_type"] not in ("cron", "once"):
                continue
            nxt = job.get("next_run_at")
            if not nxt or str(nxt) > now_iso:
                continue
            missed_dt = parse_iso_utc(str(nxt))
            if job["misfire_policy"] == "run_once" and missed_dt >= cutoff_24h:
                # Leave due so the first scheduler tick fires it once
                continue
            # Otherwise skip missed window and advance schedule cleanly
            if job["trigger_type"] == "cron" and job.get("cron_expr"):
                try:
                    new_next = next_cron_run_utc(
                        str(job["cron_expr"]), str(job["timezone"]), after_utc=now
                    )
                except GatewayError:
                    new_next = None
                self._store.update_job(job["job_id"], {"next_run_at": new_next})
            elif job["trigger_type"] == "once":
                self._store.update_job(job["job_id"], {"enabled": False, "next_run_at": None})

    async def _scheduler_loop(self) -> None:
        while not self._stopping:
            try:
                await self.tick_once()
                if (time.monotonic() - self._last_prune_mono) >= 86400.0:
                    self._store.prune_quiet_runs(self._config.actions_keep_quiet_days)
                    self._last_prune_mono = time.monotonic()
            except asyncio.CancelledError:
                raise
            except Exception:
                pass
            self._wakeup.clear()
            try:
                await asyncio.wait_for(self._wakeup.wait(), timeout=self._tick_seconds)
            except TimeoutError:
                pass

    async def tick_once(self, *, now_utc: datetime | None = None) -> list[dict[str, Any]]:
        """Evaluate all due jobs once and dispatch eligible runs (also callable directly in tests)."""
        if not self.enabled:
            return []
        now = (now_utc or datetime.now(timezone.utc)).astimezone(timezone.utc)
        now_iso = now.strftime("%Y-%m-%dT%H:%M:%SZ")
        due_jobs = self._store.list_due_jobs(now_iso)
        started: list[dict[str, Any]] = []
        for job in due_jobs:
            job_id = job["job_id"]
            if job["trigger_type"] == "cron" and job.get("cron_expr"):
                try:
                    new_next = next_cron_run_utc(
                        str(job["cron_expr"]), str(job["timezone"]), after_utc=now
                    )
                except GatewayError:
                    new_next = None
                self._store.update_job(job_id, {"next_run_at": new_next})
            elif job["trigger_type"] == "once":
                self._store.update_job(job_id, {"enabled": False, "next_run_at": None})
            run = self._enqueue_job_run(job, trigger_source="schedule")
            started.append(run)
        return started

    # ── Job Validation & CRUD ────────────────────────────────────────────────

    def _validate_and_normalize_job_fields(
        self,
        raw: dict[str, Any],
        *,
        existing: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        merged = dict(existing) if existing else {}
        merged.update({k: v for k, v in raw.items() if v is not None})

        name = str(merged.get("name") or "").strip()
        if not name or len(name) > 120:
            raise GatewayError(422, "validation_error", "Job name must be 1..120 characters.")

        prompt = str(merged.get("prompt") or "").strip()
        if not prompt:
            raise GatewayError(422, "validation_error", "Job prompt must not be empty.")

        trigger_type = str(merged.get("trigger_type") or "cron")
        if trigger_type not in VALID_TRIGGER_TYPES:
            raise GatewayError(422, "validation_error", f"Invalid trigger_type: {trigger_type!r}")

        tz_name = str(merged.get("timezone") or "America/New_York").strip()
        _validate_timezone(tz_name)

        misfire_policy = str(merged.get("misfire_policy") or "skip")
        if misfire_policy not in VALID_MISFIRE_POLICIES:
            raise GatewayError(422, "validation_error", f"Invalid misfire_policy: {misfire_policy!r}")

        session_mode = str(merged.get("session_mode") or "ephemeral")
        if session_mode not in VALID_SESSION_MODES:
            raise GatewayError(422, "validation_error", f"Invalid session_mode: {session_mode!r}")

        permission_policy = str(merged.get("permission_policy") or "auto_sandbox")
        if permission_policy not in VALID_PERMISSION_POLICIES:
            raise GatewayError(
                422, "validation_error", f"Invalid permission_policy: {permission_policy!r}"
            )

        priority = str(merged.get("priority") or "normal")
        if priority not in VALID_PRIORITIES:
            raise GatewayError(422, "validation_error", f"Invalid priority: {priority!r}")

        notify_on = str(merged.get("notify_on") or "attention_and_errors")
        if notify_on not in VALID_NOTIFY_ON:
            raise GatewayError(422, "validation_error", f"Invalid notify_on: {notify_on!r}")

        cwd_input = str(merged.get("cwd") or self._config.default_cwd)
        validated_cwd = validate_workspace_dir(cwd_input, self._config)
        add_dirs = [
            validate_workspace_dir(str(d), self._config)
            for d in (merged.get("add_dirs") or [])
        ]

        agent = merged.get("agent")
        if agent is not None and str(agent).strip() != "":
            agent = _validate_agent_slug(str(agent).strip())
        else:
            agent = None

        allowed_cmds: list[str] = []
        for cmd in merged.get("allowed_commands") or []:
            tok = str(cmd).strip()
            if not tok:
                continue
            if _has_forbidden_shell_operators(tok) or any(ch.isspace() for ch in tok):
                raise GatewayError(
                    422, "validation_error", f"Invalid allowed_commands prefix: {tok!r}"
                )
            allowed_cmds.append(tok)

        gate_command = validate_gate_command(merged.get("gate_command") or [], self._config)

        approval_timeout = max(30, min(3600, int(merged.get("approval_timeout_seconds", 900))))
        max_duration = max(30, min(1800, int(merged.get("max_duration_seconds", 300))))
        max_tool_calls = max(1, min(200, int(merged.get("max_tool_calls", 40))))
        quota_5h = max(0, min(100, int(merged.get("quota_min_5h_percent", 20))))
        quota_weekly = max(0, min(100, int(merged.get("quota_min_weekly_percent", 15))))

        enabled = bool(merged.get("enabled", True))
        cron_expr: str | None = None
        run_at: str | None = None
        next_run_at: str | None = None

        if trigger_type == "cron":
            cron_expr = str(merged.get("cron_expr") or "").strip()
            parse_cron_expr(cron_expr)
            next_run_at = next_cron_run_utc(cron_expr, tz_name) if enabled else None
        elif trigger_type == "once":
            raw_run_at = str(merged.get("run_at") or "").strip()
            dt = parse_iso_utc(raw_run_at)
            run_at = dt.strftime("%Y-%m-%dT%H:%M:%SZ")
            next_run_at = run_at if enabled else None

        return {
            "name": name,
            "description": str(merged.get("description") or "").strip()[:400],
            "enabled": enabled,
            "trigger_type": trigger_type,
            "cron_expr": cron_expr,
            "timezone": tz_name,
            "run_at": run_at,
            "misfire_policy": misfire_policy,
            "cwd": validated_cwd,
            "add_dirs": add_dirs,
            "prompt": prompt,
            "agent": agent,
            "model": str(merged.get("model") or "gemini-helium").strip(),
            "thought_level": str(merged.get("thought_level") or "low").strip(),
            "session_mode": session_mode,
            "permission_policy": permission_policy,
            "allowed_commands": allowed_cmds,
            "approval_timeout_seconds": approval_timeout,
            "max_duration_seconds": max_duration,
            "max_tool_calls": max_tool_calls,
            "quota_min_5h_percent": quota_5h,
            "quota_min_weekly_percent": quota_weekly,
            "priority": priority,
            "gate_command": gate_command,
            "notify_on": notify_on,
            "next_run_at": next_run_at,
        }

    def get_summary(self) -> dict[str, Any]:
        return self._store.get_summary(actions_enabled=self.enabled)

    def list_jobs(self) -> list[dict[str, Any]]:
        return self._store.list_jobs()

    def get_job_with_runs(self, job_id: str, *, limit: int = 20) -> dict[str, Any]:
        job = self._store.get_job(job_id)
        runs = self._store.list_runs(view="all", job_id=job_id, limit=limit, offset=0)
        job["recent_runs"] = runs["items"]
        if job["trigger_type"] == "cron" and job.get("cron_expr"):
            try:
                job["next_runs_preview"] = preview_cron_runs_utc(
                    str(job["cron_expr"]), str(job["timezone"]), count=3
                )
            except GatewayError:
                job["next_runs_preview"] = []
        else:
            job["next_runs_preview"] = [job["next_run_at"]] if job.get("next_run_at") else []
        return job

    def create_job(self, body: dict[str, Any]) -> dict[str, Any]:
        self._require_enabled()
        normalized = self._validate_and_normalize_job_fields(body)
        job = self._store.create_job(normalized)
        self._emit_job_updated(job)
        self._wakeup.set()
        return job

    def update_job(self, job_id: str, body: dict[str, Any]) -> dict[str, Any]:
        self._require_enabled()
        existing = self._store.get_job(job_id)
        normalized = self._validate_and_normalize_job_fields(body, existing=existing)
        # Re-enabling a previously auto-paused job clears its pause reason and streak
        if normalized["enabled"] and not existing["enabled"]:
            normalized["auto_paused_reason"] = None
            normalized["failure_streak"] = 0
        job = self._store.update_job(job_id, normalized)
        self._emit_job_updated(job)
        self._wakeup.set()
        return job

    def delete_job(self, job_id: str) -> dict[str, Any]:
        self._require_enabled()
        res = self._store.delete_job(job_id)
        self._replay.emit(None, "action_job_updated", {"job_id": job_id, "deleted": True})
        return res

    # ── Trigger, Execute & Cancel Runs ───────────────────────────────────────

    def trigger_job(
        self,
        job_id: str,
        *,
        trigger_source: str = "manual",
        payload: str | None = None,
        bypass_gate: bool = False,
        bypass_quota: bool = False,
    ) -> dict[str, Any]:
        self._require_enabled()
        job = self._store.get_job(job_id)
        return self._enqueue_job_run(
            job,
            trigger_source=trigger_source,
            payload=payload,
            bypass_gate=bypass_gate,
            bypass_quota=bypass_quota,
        )

    def _enqueue_job_run(
        self,
        job: dict[str, Any],
        *,
        trigger_source: str,
        payload: str | None = None,
        bypass_gate: bool = False,
        bypass_quota: bool = False,
    ) -> dict[str, Any]:
        run = self._store.create_run(
            job_id=job["job_id"],
            job_name=job["name"],
            trigger_source=trigger_source,
            status="queued",
            attention_level="normal",
            model=job["model"],
            thought_level=job["thought_level"],
            summary="Queued...",
        )
        self._replay.emit(
            None,
            "action_run_started",
            {
                "run_id": run["run_id"],
                "job_id": job["job_id"],
                "job_name": job["name"],
                "trigger_source": trigger_source,
                "status": "queued",
            },
        )
        task = asyncio.create_task(
            self._execute_run(
                job=dict(job),
                run_id=run["run_id"],
                payload=payload,
                bypass_gate=bypass_gate,
                bypass_quota=bypass_quota,
            )
        )
        self._active_tasks[run["run_id"]] = task
        task.add_done_callback(lambda _t, rid=run["run_id"]: self._active_tasks.pop(rid, None))
        return run

    async def cancel_run(self, run_id: str) -> dict[str, Any]:
        self._require_enabled()
        run = self._store.get_run(run_id)
        task = self._active_tasks.get(run_id)
        sid = self._active_run_sessions.get(run_id) or run.get("session_id")
        if sid and self._supervisor.has_live_session(str(sid)):
            try:
                await self._supervisor.cancel_turn(str(sid))
            except Exception:
                pass
        if task is not None and not task.done():
            task.cancel()
        updated = self._store.update_run(
            run_id,
            {
                "status": "cancelled",
                "attention_level": "quiet",
                "summary": "Cancelled by user.",
                "finished_at": utc_now_iso(),
            },
        )
        self._emit_run_updated(updated)
        return updated

    async def retry_run(self, run_id: str) -> dict[str, Any]:
        self._require_enabled()
        run = self._store.get_run(run_id)
        return self.trigger_job(run["job_id"], trigger_source="retry", bypass_gate=True)

    async def continue_in_chat(self, run_id: str) -> dict[str, Any]:
        run = self._store.get_run(run_id)
        sid = run.get("session_id")
        if not sid:
            raise GatewayError(
                400,
                "bad_request",
                "This run does not have a linked Antigravity session (e.g. skipped by gate or quota).",
            )
        job = self._store.get_job(run["job_id"])
        snap = await self._supervisor.promote_action_session_to_chat(
            str(sid),
            cwd=job["cwd"],
            title=f"{job['name']}"[:120],
        )
        self._store.update_run(run_id, {"is_read": True})
        return snap

    async def _check_quota_floor(self, job: dict[str, Any]) -> tuple[bool, str | None]:
        if job.get("priority") == "critical":
            return True, None
        min_5h = int(job.get("quota_min_5h_percent") or 0)
        min_wk = int(job.get("quota_min_weekly_percent") or 0)
        if min_5h <= 0 and min_wk <= 0:
            return True, None
        try:
            usage = await self._observatory.get_usage(refresh=False)
        except Exception:
            # If /usage temporarily fails, don't block the job blindly
            return True, None

        target_group = _quota_group_for_model(str(job.get("model") or ""))
        for grp in usage.get("groups") or []:
            gname = str(grp.get("name") or "").lower()
            is_match = (
                (target_group == "claude" and ("claude" in gname or "gpt" in gname))
                or (target_group == "gemini" and "gemini" in gname and "argon" not in gname)
            )
            if not is_match:
                continue
            for bucket in grp.get("buckets") or []:
                window = str(bucket.get("window") or "").lower()
                pct = float(bucket.get("remaining_percent") or 0.0)
                if window == "5h" and min_5h > 0 and pct < min_5h:
                    return False, f"5h quota at {pct:.1f}% (below {min_5h}% floor)"
                if window == "weekly" and min_wk > 0 and pct < min_wk:
                    return False, f"Weekly quota at {pct:.1f}% (below {min_wk}% floor)"
        return True, None

    async def _execute_run(
        self,
        *,
        job: dict[str, Any],
        run_id: str,
        payload: str | None,
        bypass_gate: bool,
        bypass_quota: bool,
    ) -> None:
        started_mono = time.monotonic()
        job_id = job["job_id"]
        try:
            # 1. Quota Floor Guard
            if not bypass_quota:
                ok_quota, quota_reason = await self._check_quota_floor(job)
                if not ok_quota:
                    dur_ms = int((time.monotonic() - started_mono) * 1000)
                    run = self._store.update_run(
                        run_id,
                        {
                            "status": "skipped_quota",
                            "attention_level": "quiet",
                            "attention_reason": quota_reason,
                            "summary": f"Skipped: {quota_reason}",
                            "duration_ms": dur_ms,
                            "is_read": True,
                            "finished_at": utc_now_iso(),
                        },
                    )
                    self._store.update_job(
                        job_id,
                        {"last_run_at": utc_now_iso(), "last_run_status": "skipped_quota"},
                    )
                    self._emit_run_updated(run)
                    return

            # 2. Tier 0 Deterministic Pre-Flight Gate (0 tokens)
            gate_excerpt: str | None = None
            gate_cmd = list(job.get("gate_command") or [])
            if gate_cmd and not bypass_gate:
                try:
                    rc, out, err = await run_scrubbed_subprocess(
                        self._config,
                        gate_cmd,
                        cwd=job["cwd"],
                        timeout=30.0,
                        budget_bucket="action_gate",
                        max_concurrent=4,
                    )
                except GatewayError as exc:
                    dur_ms = int((time.monotonic() - started_mono) * 1000)
                    await self._record_run_failure(
                        job,
                        run_id,
                        status="failed",
                        error_code=exc.code,
                        error_message=f"Pre-flight gate error: {exc.message}",
                        duration_ms=dur_ms,
                    )
                    return

                combined_gate = redact_text((out or err or "").strip())
                if rc == 0 and not combined_gate:
                    dur_ms = int((time.monotonic() - started_mono) * 1000)
                    run = self._store.update_run(
                        run_id,
                        {
                            "status": "skipped_by_gate",
                            "attention_level": "quiet",
                            "gate_exit_code": 0,
                            "summary": "Skipped by gate (no changes detected).",
                            "duration_ms": dur_ms,
                            "is_read": True,
                            "finished_at": utc_now_iso(),
                        },
                    )
                    self._store.update_job(
                        job_id,
                        {"last_run_at": utc_now_iso(), "last_run_status": "skipped_by_gate"},
                    )
                    self._emit_run_updated(run)
                    return

                gate_excerpt = combined_gate[:MAX_GATE_OUTPUT_CHARS]
                self._store.update_run(
                    run_id,
                    {"gate_exit_code": rc, "gate_output_excerpt": gate_excerpt},
                )

            # 3. Acquire bounded concurrency slot and run ACP turn
            async with self._semaphore:
                running_row = self._store.update_run(
                    run_id,
                    {"status": "running", "summary": "Running Antigravity session..."},
                )
                self._emit_run_updated(running_row)

                full_prompt = str(job["prompt"])
                if gate_excerpt is not None:
                    if "{{gate_output}}" in full_prompt:
                        full_prompt = full_prompt.replace("{{gate_output}}", gate_excerpt)
                    else:
                        full_prompt = f"{full_prompt}\n\n---\nPre-flight gate output:\n```\n{gate_excerpt}\n```"
                if payload and payload.strip():
                    safe_payload = redact_text(payload.strip())[:MAX_GATE_OUTPUT_CHARS]
                    if "{{payload}}" in full_prompt:
                        full_prompt = full_prompt.replace("{{payload}}", safe_payload)
                    else:
                        full_prompt = f"{full_prompt}\n\n---\nTrigger payload:\n{safe_payload}"

                policy = str(job.get("permission_policy") or "auto_sandbox")
                use_sandbox = policy in ("auto_sandbox", "read_only")
                resume_sid = (
                    job.get("rolling_session_id")
                    if job.get("session_mode") == "rolling"
                    else None
                )

                async def _on_session_ready(sid: str) -> None:
                    self._active_run_sessions[run_id] = sid
                    self._store.update_run(run_id, {"session_id": sid})

                async def _on_perm_req(info: dict[str, Any]) -> None:
                    tc = info.get("tool_call") or {}
                    title = str(tc.get("title") or "Tool approval requested")
                    updated = self._store.update_run(
                        run_id,
                        {
                            "status": "awaiting_approval",
                            "attention_level": "attention",
                            "attention_reason": f"Awaiting approval: {title}",
                            "summary": f"Awaiting approval: {title}",
                            "should_notify": job["notify_on"] != "never",
                        },
                    )
                    self._emit_run_updated(updated, notify=False)

                try:
                    result = await self._supervisor.execute_action_session_turn(
                        cwd=job["cwd"],
                        prompt_text=full_prompt,
                        title=f"[Action] {job['name']}",
                        job_id=job_id,
                        run_id=run_id,
                        add_dirs=job.get("add_dirs") or (),
                        agent=job.get("agent"),
                        model=job.get("model"),
                        thought_level=job.get("thought_level"),
                        sandbox=use_sandbox,
                        resume_session_id=resume_sid,
                        permission_policy=policy,
                        allowed_commands=job.get("allowed_commands") or (),
                        approval_timeout_seconds=int(job.get("approval_timeout_seconds") or 900),
                        max_duration_seconds=int(job.get("max_duration_seconds") or 300),
                        max_tool_calls=int(job.get("max_tool_calls") or 40),
                        on_permission_requested=_on_perm_req,
                        on_session_ready=_on_session_ready,
                    )
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    dur_ms = int((time.monotonic() - started_mono) * 1000)
                    err_code = exc.code if isinstance(exc, GatewayError) else "acp_upstream_error"
                    err_msg = exc.message if isinstance(exc, GatewayError) else str(exc)
                    await self._record_run_failure(
                        job,
                        run_id,
                        status="failed",
                        error_code=err_code,
                        error_message=err_msg,
                        duration_ms=dur_ms,
                    )
                    return

            dur_ms = int((time.monotonic() - started_mono) * 1000)
            stop_reason = str(result.get("stop_reason") or "end_turn")
            sid = str(result.get("session_id") or "")
            tokens_used = int(result.get("tokens_used") or 0)
            ctx_size = max(1, int(result.get("context_size") or 1048576))
            tool_calls = int(result.get("tool_call_count") or 0)

            # Rotate rolling session if context usage exceeds threshold
            if job.get("session_mode") == "rolling" and sid:
                if (tokens_used / ctx_size) >= ROLLING_ROTATE_FRACTION:
                    self._store.update_job(job_id, {"rolling_session_id": None})
                else:
                    self._store.update_job(job_id, {"rolling_session_id": sid})

            if stop_reason in ("timed_out", "approval_timed_out", "failed"):
                await self._record_run_failure(
                    job,
                    run_id,
                    status=stop_reason,
                    error_code=result.get("error_code") or stop_reason,
                    error_message=result.get("error_message") or f"Action ended with {stop_reason}.",
                    duration_ms=dur_ms,
                    session_id=sid or None,
                    tokens_used=tokens_used,
                    tool_call_count=tool_calls,
                    partial_text=str(result.get("text") or ""),
                )
                return

            if stop_reason == "cancelled":
                updated = self._store.update_run(
                    run_id,
                    {
                        "status": "cancelled",
                        "attention_level": "quiet",
                        "session_id": sid or None,
                        "tokens_used": tokens_used,
                        "tool_call_count": tool_calls,
                        "duration_ms": dur_ms,
                        "summary": "Action run cancelled.",
                        "finished_at": utc_now_iso(),
                    },
                )
                self._store.update_job(
                    job_id,
                    {"last_run_at": utc_now_iso(), "last_run_status": "cancelled"},
                )
                self._emit_run_updated(updated)
                return

            # 4. Classify report, compute diff vs previous run, reset failure streak
            classified = classify_report_output(str(result.get("text") or ""))
            prev_run = self._store.get_previous_completed_run(job_id, exclude_run_id=run_id)
            diff_text, changed = compute_report_diff(
                prev_run["report_markdown"] if prev_run else None,
                classified["report_markdown"],
            )

            final_status = classified["status"]
            attention_level = classified["attention_level"]
            attention_reason = classified["attention_reason"]
            if (
                final_status == "completed"
                and not changed
                and job.get("trigger_type") == "cron"
                and attention_level == "normal"
            ):
                # Identical to previous cron run -> keep in quiet history to avoid spam
                attention_level = "quiet"
                attention_reason = "Unchanged from previous run"

            is_quiet = attention_level == "quiet"
            should_notify = (
                (job["notify_on"] == "always" and not is_quiet)
                or (
                    job["notify_on"] == "attention_and_errors"
                    and attention_level in ("attention", "error")
                )
            )
            updated_run = self._store.update_run(
                run_id,
                {
                    "status": final_status,
                    "attention_level": attention_level,
                    "attention_reason": attention_reason,
                    "session_id": sid or None,
                    "summary": classified["summary"],
                    "report_markdown": classified["report_markdown"],
                    "diff_vs_previous": diff_text,
                    "changed_from_previous": changed,
                    "tokens_used": tokens_used,
                    "tool_call_count": tool_calls,
                    "duration_ms": dur_ms,
                    "is_read": is_quiet,
                    "should_notify": should_notify,
                    "finished_at": utc_now_iso(),
                },
            )
            updated_job = self._store.update_job(
                job_id,
                {
                    "failure_streak": 0,
                    "auto_paused_reason": None,
                    "last_run_at": utc_now_iso(),
                    "last_run_status": final_status,
                },
            )
            self._emit_run_updated(updated_run, notify=should_notify)
            self._emit_job_updated(updated_job)
        except asyncio.CancelledError:
            try:
                self._store.update_run(
                    run_id,
                    {
                        "status": "cancelled",
                        "attention_level": "quiet",
                        "finished_at": utc_now_iso(),
                    },
                )
            except Exception:
                pass
            raise
        finally:
            self._active_run_sessions.pop(run_id, None)

    async def _record_run_failure(
        self,
        job: dict[str, Any],
        run_id: str,
        *,
        status: str,
        error_code: str,
        error_message: str,
        duration_ms: int,
        session_id: str | None = None,
        tokens_used: int = 0,
        tool_call_count: int = 0,
        partial_text: str = "",
    ) -> None:
        job_id = job["job_id"]
        fresh_job = self._store.get_job(job_id)
        new_streak = int(fresh_job["failure_streak"]) + 1
        job_updates: dict[str, Any] = {
            "failure_streak": new_streak,
            "last_run_at": utc_now_iso(),
            "last_run_status": status,
        }
        if new_streak >= MAX_AUTO_PAUSE_FAILURES and fresh_job["enabled"]:
            job_updates["enabled"] = False
            job_updates["next_run_at"] = None
            job_updates["auto_paused_reason"] = (
                f"Auto-paused after {new_streak} consecutive failures"
            )

        should_notify = job["notify_on"] in ("attention_and_errors", "always")
        updated_run = self._store.update_run(
            run_id,
            {
                "status": status,
                "attention_level": "error",
                "attention_reason": error_code,
                "session_id": session_id,
                "summary": redact_text(error_message)[:180],
                "report_markdown": partial_text,
                "error_code": error_code,
                "error_message": error_message,
                "tokens_used": tokens_used,
                "tool_call_count": tool_call_count,
                "duration_ms": duration_ms,
                "is_read": False,
                "should_notify": should_notify,
                "finished_at": utc_now_iso(),
            },
        )
        updated_job = self._store.update_job(job_id, job_updates)
        self._emit_run_updated(updated_run, notify=should_notify)
        self._emit_job_updated(updated_job)

    def _emit_run_updated(self, run: dict[str, Any], *, notify: bool = False) -> None:
        self._replay.emit(
            None,
            "action_run_updated",
            {
                "run_id": run["run_id"],
                "job_id": run["job_id"],
                "job_name": run["job_name"],
                "status": run["status"],
                "attention_level": run["attention_level"],
                "summary": run["summary"],
                "error_code": run.get("error_code"),
                "error_message": run.get("error_message"),
                "session_id": run.get("session_id"),
                "notify": bool(notify),
            },
        )

    def _emit_job_updated(self, job: dict[str, Any]) -> None:
        self._replay.emit(
            None,
            "action_job_updated",
            {
                "job_id": job["job_id"],
                "name": job["name"],
                "enabled": job["enabled"],
                "next_run_at": job.get("next_run_at"),
                "failure_streak": job["failure_streak"],
                "auto_paused_reason": job.get("auto_paused_reason"),
                "last_run_status": job.get("last_run_status"),
            },
        )
