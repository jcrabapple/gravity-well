"""SQLite WAL + FTS5 persistence for Gravity Well proactive Actions subsystem (`actions.db`)."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import secrets
import sqlite3
import threading
from typing import Any

from .config import GatewayConfig, GatewayError, utc_now_iso
from .redaction import redact_text
from .storage import build_fts5_match_query

VALID_TRIGGER_TYPES: frozenset[str] = frozenset({"cron", "once", "manual", "webhook"})
VALID_MISFIRE_POLICIES: frozenset[str] = frozenset({"skip", "run_once"})
VALID_SESSION_MODES: frozenset[str] = frozenset({"ephemeral", "rolling"})
VALID_PERMISSION_POLICIES: frozenset[str] = frozenset(
    {"read_only", "allowlist_only", "ask_with_timeout", "auto_sandbox", "unrestricted"}
)
VALID_PRIORITIES: frozenset[str] = frozenset({"normal", "critical"})
VALID_NOTIFY_ON: frozenset[str] = frozenset({"never", "attention_and_errors", "always"})
VALID_RUN_STATUSES: frozenset[str] = frozenset(
    {
        "queued",
        "running",
        "awaiting_approval",
        "completed",
        "silent",
        "skipped_by_gate",
        "skipped_quota",
        "failed",
        "timed_out",
        "approval_timed_out",
        "cancelled",
    }
)
VALID_ATTENTION_LEVELS: frozenset[str] = frozenset({"quiet", "normal", "attention", "error"})


def _json_loads_list(raw: str | None) -> list[str]:
    if not raw:
        return []
    try:
        val = json.loads(raw)
        if isinstance(val, list):
            return [str(x) for x in val]
    except json.JSONDecodeError:
        pass
    return []


class ActionsStore:
    """Thread-safe SQLite WAL + FTS5 store for Action jobs, runs, and push channels."""

    def __init__(self, config: GatewayConfig) -> None:
        self._config = config
        self._db_path = config.config_dir / "actions.db"
        self._lock = threading.RLock()
        self._conn = self._open_and_init()

    @property
    def db_path(self) -> Path:
        return self._db_path

    def _open_and_init(self) -> sqlite3.Connection:
        self._db_path.parent.mkdir(parents=True, exist_ok=True)
        existed = self._db_path.exists()
        conn = sqlite3.connect(str(self._db_path), check_same_thread=False)
        conn.row_factory = sqlite3.Row
        if not existed:
            try:
                os.chmod(self._db_path, 0o600)
            except OSError:
                pass
        else:
            try:
                os.chmod(self._db_path, 0o600)
            except OSError:
                pass
        conn.execute("PRAGMA journal_mode=WAL;")
        conn.execute("PRAGMA foreign_keys=ON;")
        conn.execute("PRAGMA synchronous=NORMAL;")
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS action_jobs (
                job_id                   TEXT PRIMARY KEY,
                name                     TEXT NOT NULL,
                description              TEXT NOT NULL DEFAULT '',
                enabled                  INTEGER NOT NULL DEFAULT 1,
                trigger_type             TEXT NOT NULL,
                cron_expr                TEXT,
                timezone                 TEXT NOT NULL DEFAULT 'America/New_York',
                run_at                   TEXT,
                misfire_policy           TEXT NOT NULL DEFAULT 'skip',
                cwd                      TEXT NOT NULL,
                add_dirs_json            TEXT NOT NULL DEFAULT '[]',
                prompt                   TEXT NOT NULL,
                agent                    TEXT,
                model                    TEXT NOT NULL DEFAULT 'gemini-3.8-flash',
                thought_level            TEXT NOT NULL DEFAULT 'low',
                session_mode             TEXT NOT NULL DEFAULT 'ephemeral',
                rolling_session_id       TEXT,
                permission_policy        TEXT NOT NULL DEFAULT 'auto_sandbox',
                allowed_commands_json    TEXT NOT NULL DEFAULT '[]',
                approval_timeout_seconds INTEGER NOT NULL DEFAULT 900,
                max_duration_seconds     INTEGER NOT NULL DEFAULT 300,
                max_tool_calls           INTEGER NOT NULL DEFAULT 40,
                quota_min_5h_percent     INTEGER NOT NULL DEFAULT 20,
                quota_min_weekly_percent INTEGER NOT NULL DEFAULT 15,
                priority                 TEXT NOT NULL DEFAULT 'normal',
                gate_command_json        TEXT NOT NULL DEFAULT '[]',
                notify_on                TEXT NOT NULL DEFAULT 'attention_and_errors',
                failure_streak           INTEGER NOT NULL DEFAULT 0,
                auto_paused_reason       TEXT,
                next_run_at              TEXT,
                last_run_at              TEXT,
                last_run_status          TEXT,
                created_at               TEXT NOT NULL,
                updated_at               TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS action_runs (
                run_id                   TEXT PRIMARY KEY,
                job_id                   TEXT NOT NULL,
                job_name                 TEXT NOT NULL,
                trigger_source           TEXT NOT NULL,
                status                   TEXT NOT NULL,
                attention_level          TEXT NOT NULL DEFAULT 'normal',
                attention_reason         TEXT,
                session_id               TEXT,
                model                    TEXT,
                thought_level            TEXT,
                gate_exit_code           INTEGER,
                gate_output_excerpt      TEXT,
                summary                  TEXT NOT NULL DEFAULT '',
                report_markdown          TEXT NOT NULL DEFAULT '',
                diff_vs_previous         TEXT,
                changed_from_previous    INTEGER NOT NULL DEFAULT 1,
                error_code               TEXT,
                error_message            TEXT,
                tokens_used              INTEGER NOT NULL DEFAULT 0,
                tool_call_count          INTEGER NOT NULL DEFAULT 0,
                duration_ms              INTEGER NOT NULL DEFAULT 0,
                is_read                  INTEGER NOT NULL DEFAULT 0,
                is_starred               INTEGER NOT NULL DEFAULT 0,
                is_archived              INTEGER NOT NULL DEFAULT 0,
                should_notify            INTEGER NOT NULL DEFAULT 0,
                snoozed_until            TEXT,
                started_at               TEXT NOT NULL,
                finished_at              TEXT,
                FOREIGN KEY (job_id) REFERENCES action_jobs(job_id) ON DELETE CASCADE
            );

            CREATE INDEX IF NOT EXISTS idx_action_runs_inbox
                ON action_runs(is_archived, attention_level, started_at DESC);
            CREATE INDEX IF NOT EXISTS idx_action_runs_job
                ON action_runs(job_id, started_at DESC);
            CREATE INDEX IF NOT EXISTS idx_action_runs_status
                ON action_runs(status, started_at DESC);

            CREATE VIRTUAL TABLE IF NOT EXISTS action_runs_fts USING fts5(
                run_id UNINDEXED,
                job_name,
                summary,
                report_markdown,
                error_message,
                tokenize='unicode61 remove_diacritics 2'
            );
            """
        )
        run_cols = {r["name"] for r in conn.execute("PRAGMA table_info(action_runs)").fetchall()}
        if "should_notify" not in run_cols:
            conn.execute("ALTER TABLE action_runs ADD COLUMN should_notify INTEGER NOT NULL DEFAULT 0;")
        conn.commit()
        return conn

    def close(self) -> None:
        with self._lock:
            try:
                self._conn.close()
            except Exception:
                pass

    # ── Row Serializers ──────────────────────────────────────────────────────

    def _row_to_job(self, row: sqlite3.Row) -> dict[str, Any]:
        return {
            "job_id": str(row["job_id"]),
            "name": str(row["name"]),
            "description": str(row["description"] or ""),
            "enabled": bool(row["enabled"]),
            "trigger_type": str(row["trigger_type"]),
            "cron_expr": row["cron_expr"],
            "timezone": str(row["timezone"] or "America/New_York"),
            "run_at": row["run_at"],
            "misfire_policy": str(row["misfire_policy"] or "skip"),
            "cwd": str(row["cwd"]),
            "add_dirs": _json_loads_list(row["add_dirs_json"]),
            "prompt": str(row["prompt"]),
            "agent": row["agent"],
            "model": str(row["model"] or "gemini-3.8-flash"),
            "thought_level": str(row["thought_level"] or "low"),
            "session_mode": str(row["session_mode"] or "ephemeral"),
            "rolling_session_id": row["rolling_session_id"],
            "permission_policy": str(row["permission_policy"] or "auto_sandbox"),
            "allowed_commands": _json_loads_list(row["allowed_commands_json"]),
            "approval_timeout_seconds": int(row["approval_timeout_seconds"] or 900),
            "max_duration_seconds": int(row["max_duration_seconds"] or 300),
            "max_tool_calls": int(row["max_tool_calls"] or 40),
            "quota_min_5h_percent": int(row["quota_min_5h_percent"] or 0),
            "quota_min_weekly_percent": int(row["quota_min_weekly_percent"] or 0),
            "priority": str(row["priority"] or "normal"),
            "gate_command": _json_loads_list(row["gate_command_json"]),
            "notify_on": str(row["notify_on"] or "attention_and_errors"),
            "failure_streak": int(row["failure_streak"] or 0),
            "auto_paused_reason": row["auto_paused_reason"],
            "next_run_at": row["next_run_at"],
            "last_run_at": row["last_run_at"],
            "last_run_status": row["last_run_status"],
            "created_at": str(row["created_at"]),
            "updated_at": str(row["updated_at"]),
        }

    def _row_to_run(self, row: sqlite3.Row, *, include_body: bool = True) -> dict[str, Any]:
        item: dict[str, Any] = {
            "run_id": str(row["run_id"]),
            "job_id": str(row["job_id"]),
            "job_name": str(row["job_name"]),
            "trigger_source": str(row["trigger_source"]),
            "status": str(row["status"]),
            "attention_level": str(row["attention_level"] or "normal"),
            "attention_reason": row["attention_reason"],
            "session_id": row["session_id"],
            "model": row["model"],
            "thought_level": row["thought_level"],
            "gate_exit_code": row["gate_exit_code"],
            "summary": str(row["summary"] or ""),
            "changed_from_previous": bool(row["changed_from_previous"]),
            "has_diff": bool(row["diff_vs_previous"]),
            "error_code": row["error_code"],
            "error_message": row["error_message"],
            "tokens_used": int(row["tokens_used"] or 0),
            "tool_call_count": int(row["tool_call_count"] or 0),
            "duration_ms": int(row["duration_ms"] or 0),
            "is_read": bool(row["is_read"]),
            "is_starred": bool(row["is_starred"]),
            "is_archived": bool(row["is_archived"]),
            "should_notify": bool(row["should_notify"]) if "should_notify" in row.keys() else False,
            "snoozed_until": row["snoozed_until"],
            "started_at": str(row["started_at"]),
            "finished_at": row["finished_at"],
        }
        if include_body:
            item["report_markdown"] = str(row["report_markdown"] or "")
            item["diff_vs_previous"] = row["diff_vs_previous"]
            item["gate_output_excerpt"] = row["gate_output_excerpt"]
        return item

    # ── FTS5 Helpers ─────────────────────────────────────────────────────────

    def _upsert_fts_locked(
        self,
        run_id: str,
        job_name: str,
        summary: str,
        report_markdown: str,
        error_message: str | None,
    ) -> None:
        self._conn.execute("DELETE FROM action_runs_fts WHERE run_id = ?", (run_id,))
        self._conn.execute(
            """
            INSERT INTO action_runs_fts (run_id, job_name, summary, report_markdown, error_message)
            VALUES (?, ?, ?, ?, ?)
            """,
            (run_id, job_name, summary, report_markdown, error_message or ""),
        )

    # ── Jobs CRUD ────────────────────────────────────────────────────────────

    def create_job(self, data: dict[str, Any]) -> dict[str, Any]:
        now = utc_now_iso()
        job_id = str(data.get("job_id") or f"job_{secrets.token_hex(6)}")
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO action_jobs (
                    job_id, name, description, enabled, trigger_type, cron_expr, timezone,
                    run_at, misfire_policy, cwd, add_dirs_json, prompt, agent, model,
                    thought_level, session_mode, rolling_session_id, permission_policy,
                    allowed_commands_json, approval_timeout_seconds, max_duration_seconds,
                    max_tool_calls, quota_min_5h_percent, quota_min_weekly_percent,
                    priority, gate_command_json, notify_on, failure_streak,
                    auto_paused_reason, next_run_at, last_run_at, last_run_status,
                    created_at, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?,
                    ?, ?, ?,
                    ?, ?, ?,
                    ?, ?, ?, 0,
                    NULL, ?, NULL, NULL,
                    ?, ?
                )
                """,
                (
                    job_id,
                    str(data["name"]),
                    str(data.get("description") or ""),
                    1 if data.get("enabled", True) else 0,
                    str(data["trigger_type"]),
                    data.get("cron_expr"),
                    str(data.get("timezone") or "America/New_York"),
                    data.get("run_at"),
                    str(data.get("misfire_policy") or "skip"),
                    str(data["cwd"]),
                    json.dumps(list(data.get("add_dirs") or [])),
                    str(data["prompt"]),
                    data.get("agent"),
                    str(data.get("model") or "gemini-3.8-flash"),
                    str(data.get("thought_level") or "low"),
                    str(data.get("session_mode") or "ephemeral"),
                    data.get("rolling_session_id"),
                    str(data.get("permission_policy") or "auto_sandbox"),
                    json.dumps(list(data.get("allowed_commands") or [])),
                    int(data.get("approval_timeout_seconds", 900)),
                    int(data.get("max_duration_seconds", 300)),
                    int(data.get("max_tool_calls", 40)),
                    int(data.get("quota_min_5h_percent", 20)),
                    int(data.get("quota_min_weekly_percent", 15)),
                    str(data.get("priority") or "normal"),
                    json.dumps(list(data.get("gate_command") or [])),
                    str(data.get("notify_on") or "attention_and_errors"),
                    data.get("next_run_at"),
                    now,
                    now,
                ),
            )
            self._conn.commit()
            return self.get_job(job_id)

    def get_job(self, job_id: str) -> dict[str, Any]:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM action_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
            if row is None:
                raise GatewayError(404, "not_found", f"Action job not found: {job_id}")
            return self._row_to_job(row)

    def list_jobs(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM action_jobs ORDER BY enabled DESC, name COLLATE NOCASE ASC"
            ).fetchall()
            return [self._row_to_job(r) for r in rows]

    def update_job(self, job_id: str, updates: dict[str, Any]) -> dict[str, Any]:
        column_map = {
            "name": "name",
            "description": "description",
            "enabled": "enabled",
            "trigger_type": "trigger_type",
            "cron_expr": "cron_expr",
            "timezone": "timezone",
            "run_at": "run_at",
            "misfire_policy": "misfire_policy",
            "cwd": "cwd",
            "add_dirs": "add_dirs_json",
            "prompt": "prompt",
            "agent": "agent",
            "model": "model",
            "thought_level": "thought_level",
            "session_mode": "session_mode",
            "rolling_session_id": "rolling_session_id",
            "permission_policy": "permission_policy",
            "allowed_commands": "allowed_commands_json",
            "approval_timeout_seconds": "approval_timeout_seconds",
            "max_duration_seconds": "max_duration_seconds",
            "max_tool_calls": "max_tool_calls",
            "quota_min_5h_percent": "quota_min_5h_percent",
            "quota_min_weekly_percent": "quota_min_weekly_percent",
            "priority": "priority",
            "gate_command": "gate_command_json",
            "notify_on": "notify_on",
            "failure_streak": "failure_streak",
            "auto_paused_reason": "auto_paused_reason",
            "next_run_at": "next_run_at",
            "last_run_at": "last_run_at",
            "last_run_status": "last_run_status",
        }
        with self._lock:
            _ = self.get_job(job_id)
            set_clauses: list[str] = []
            params: list[Any] = []
            for key, val in updates.items():
                col = column_map.get(key)
                if col is None:
                    continue
                if key == "enabled":
                    params.append(1 if val else 0)
                elif key in ("add_dirs", "allowed_commands", "gate_command"):
                    params.append(json.dumps(list(val or [])))
                else:
                    params.append(val)
                set_clauses.append(f"{col} = ?")
            if set_clauses:
                set_clauses.append("updated_at = ?")
                params.append(utc_now_iso())
                params.append(job_id)
                self._conn.execute(
                    f"UPDATE action_jobs SET {', '.join(set_clauses)} WHERE job_id = ?",
                    params,
                )
                self._conn.commit()
            return self.get_job(job_id)

    def delete_job(self, job_id: str) -> dict[str, Any]:
        with self._lock:
            _ = self.get_job(job_id)
            run_ids = [
                str(r["run_id"])
                for r in self._conn.execute(
                    "SELECT run_id FROM action_runs WHERE job_id = ?", (job_id,)
                ).fetchall()
            ]
            for rid in run_ids:
                self._conn.execute("DELETE FROM action_runs_fts WHERE run_id = ?", (rid,))
            self._conn.execute("DELETE FROM action_jobs WHERE job_id = ?", (job_id,))
            self._conn.commit()
            return {"deleted": True, "job_id": job_id}

    def list_due_jobs(self, now_iso: str) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT * FROM action_jobs
                WHERE enabled = 1
                  AND trigger_type IN ('cron', 'once')
                  AND next_run_at IS NOT NULL
                  AND next_run_at <= ?
                ORDER BY next_run_at ASC
                """,
                (now_iso,),
            ).fetchall()
            return [self._row_to_job(r) for r in rows]

    # ── Runs CRUD & Queries ──────────────────────────────────────────────────

    def create_run(
        self,
        *,
        job_id: str,
        job_name: str,
        trigger_source: str,
        status: str = "queued",
        attention_level: str = "normal",
        model: str | None = None,
        thought_level: str | None = None,
        summary: str = "",
    ) -> dict[str, Any]:
        run_id = f"run_{secrets.token_hex(6)}"
        now = utc_now_iso()
        safe_summary = redact_text(summary)
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO action_runs (
                    run_id, job_id, job_name, trigger_source, status, attention_level,
                    model, thought_level, summary, started_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    run_id,
                    job_id,
                    job_name,
                    trigger_source,
                    status,
                    attention_level,
                    model,
                    thought_level,
                    safe_summary,
                    now,
                ),
            )
            self._upsert_fts_locked(run_id, job_name, safe_summary, "", "")
            self._conn.commit()
            return self.get_run(run_id)

    def get_run(self, run_id: str) -> dict[str, Any]:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM action_runs WHERE run_id = ?", (run_id,)
            ).fetchone()
            if row is None:
                raise GatewayError(404, "not_found", f"Action run not found: {run_id}")
            return self._row_to_run(row, include_body=True)

    def update_run(self, run_id: str, updates: dict[str, Any]) -> dict[str, Any]:
        allowed = {
            "status",
            "attention_level",
            "attention_reason",
            "session_id",
            "model",
            "thought_level",
            "gate_exit_code",
            "gate_output_excerpt",
            "summary",
            "report_markdown",
            "diff_vs_previous",
            "changed_from_previous",
            "error_code",
            "error_message",
            "tokens_used",
            "tool_call_count",
            "duration_ms",
            "is_read",
            "is_starred",
            "is_archived",
            "should_notify",
            "snoozed_until",
            "finished_at",
        }
        redact_fields = {
            "summary",
            "report_markdown",
            "diff_vs_previous",
            "gate_output_excerpt",
            "error_message",
            "attention_reason",
        }
        with self._lock:
            existing = self.get_run(run_id)
            set_clauses: list[str] = []
            params: list[Any] = []
            fts_dirty = False
            for key, val in updates.items():
                if key not in allowed:
                    continue
                if key in redact_fields and isinstance(val, str):
                    val = redact_text(val)
                if key in ("is_read", "is_starred", "is_archived", "should_notify", "changed_from_previous"):
                    val = 1 if val else 0
                set_clauses.append(f"{key} = ?")
                params.append(val)
                if key in ("summary", "report_markdown", "error_message"):
                    fts_dirty = True
            if set_clauses:
                params.append(run_id)
                self._conn.execute(
                    f"UPDATE action_runs SET {', '.join(set_clauses)} WHERE run_id = ?",
                    params,
                )
                if fts_dirty:
                    updated_row = self._conn.execute(
                        "SELECT job_name, summary, report_markdown, error_message FROM action_runs WHERE run_id = ?",
                        (run_id,),
                    ).fetchone()
                    if updated_row is not None:
                        self._upsert_fts_locked(
                            run_id,
                            str(updated_row["job_name"]),
                            str(updated_row["summary"] or ""),
                            str(updated_row["report_markdown"] or ""),
                            updated_row["error_message"],
                        )
                self._conn.commit()
            return self.get_run(run_id) if set_clauses else existing

    def get_previous_completed_run(self, job_id: str, exclude_run_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                """
                SELECT * FROM action_runs
                WHERE job_id = ?
                  AND run_id != ?
                  AND status IN ('completed', 'silent')
                  AND report_markdown != ''
                ORDER BY started_at DESC
                LIMIT 1
                """,
                (job_id, exclude_run_id),
            ).fetchone()
            return self._row_to_run(row, include_body=True) if row is not None else None

    def recover_interrupted_runs(self) -> int:
        """Mark stale in-flight runs from a previous process crash as failed."""
        now = utc_now_iso()
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT run_id, job_name, summary, report_markdown
                FROM action_runs
                WHERE status IN ('queued', 'running', 'awaiting_approval')
                """
            ).fetchall()
            if not rows:
                return 0
            err_msg = "Gateway restarted while this action run was in progress."
            for r in rows:
                rid = str(r["run_id"])
                self._conn.execute(
                    """
                    UPDATE action_runs
                    SET status = 'failed',
                        attention_level = 'error',
                        attention_reason = 'Gateway restarted mid-run',
                        error_code = 'gateway_restarted',
                        error_message = ?,
                        finished_at = ?
                    WHERE run_id = ?
                    """,
                    (err_msg, now, rid),
                )
                self._upsert_fts_locked(
                    rid,
                    str(r["job_name"]),
                    str(r["summary"] or ""),
                    str(r["report_markdown"] or ""),
                    err_msg,
                )
            self._conn.commit()
            return len(rows)

    def list_runs(
        self,
        *,
        view: str = "inbox",
        job_id: str | None = None,
        q: str | None = None,
        limit: int = 50,
        offset: int = 0,
    ) -> dict[str, Any]:
        clamped_limit = max(1, min(limit, 200))
        clamped_offset = max(0, offset)
        now = utc_now_iso()

        where: list[str] = []
        params: list[Any] = []

        if job_id:
            where.append("r.job_id = ?")
            params.append(job_id)

        if view == "inbox":
            where.append("r.is_archived = 0")
            where.append("(r.snoozed_until IS NULL OR r.snoozed_until <= ?)")
            params.append(now)
            where.append(
                "(r.attention_level != 'quiet' OR r.status IN ('queued', 'running', 'awaiting_approval'))"
            )
        elif view == "attention":
            where.append("r.is_archived = 0")
            where.append(
                "(r.attention_level IN ('attention', 'error') OR r.status IN ('awaiting_approval', 'failed', 'timed_out', 'approval_timed_out'))"
            )
        elif view == "reports":
            where.append("r.is_archived = 0")
            where.append("r.status = 'completed'")
        elif view == "errors":
            where.append(
                "r.status IN ('failed', 'timed_out', 'approval_timed_out', 'skipped_quota')"
            )
        elif view == "starred":
            where.append("r.is_starred = 1")
        elif view == "quiet":
            where.append(
                "(r.attention_level = 'quiet' OR r.status IN ('silent', 'skipped_by_gate', 'skipped_quota'))"
            )
        elif view == "archive":
            where.append("r.is_archived = 1")
        elif view == "all":
            pass
        else:
            raise GatewayError(400, "bad_request", f"Invalid runs view: {view}")

        join_sql = ""
        fts_expr = build_fts5_match_query(q) if q and q.strip() else ""
        if fts_expr:
            join_sql = "JOIN action_runs_fts f ON f.run_id = r.run_id"
            where.append("action_runs_fts MATCH ?")
            params.append(fts_expr)

        where_sql = f"WHERE {' AND '.join(where)}" if where else ""
        with self._lock:
            total_row = self._conn.execute(
                f"SELECT COUNT(*) AS cnt FROM action_runs r {join_sql} {where_sql}",
                params,
            ).fetchone()
            total = int(total_row["cnt"]) if total_row else 0
            rows = self._conn.execute(
                f"""
                SELECT r.* FROM action_runs r
                {join_sql}
                {where_sql}
                ORDER BY
                    CASE WHEN r.status IN ('awaiting_approval', 'running', 'queued') THEN 0 ELSE 1 END ASC,
                    r.started_at DESC
                LIMIT ? OFFSET ?
                """,
                [*params, clamped_limit, clamped_offset],
            ).fetchall()
            return {
                "items": [self._row_to_run(r, include_body=False) for r in rows],
                "total": total,
                "limit": clamped_limit,
                "offset": clamped_offset,
            }

    def get_summary(self, *, actions_enabled: bool) -> dict[str, Any]:
        now = utc_now_iso()
        with self._lock:
            unread_inbox = int(
                self._conn.execute(
                    """
                    SELECT COUNT(*) FROM action_runs
                    WHERE is_archived = 0
                      AND is_read = 0
                      AND (snoozed_until IS NULL OR snoozed_until <= ?)
                      AND (attention_level != 'quiet' OR status IN ('queued', 'running', 'awaiting_approval'))
                    """,
                    (now,),
                ).fetchone()[0]
            )
            attention_count = int(
                self._conn.execute(
                    """
                    SELECT COUNT(*) FROM action_runs
                    WHERE is_archived = 0
                      AND is_read = 0
                      AND (attention_level IN ('attention', 'error') OR status = 'awaiting_approval')
                    """
                ).fetchone()[0]
            )
            active_runs = int(
                self._conn.execute(
                    "SELECT COUNT(*) FROM action_runs WHERE status IN ('queued', 'running', 'awaiting_approval')"
                ).fetchone()[0]
            )
            awaiting_approval = int(
                self._conn.execute(
                    "SELECT COUNT(*) FROM action_runs WHERE status = 'awaiting_approval'"
                ).fetchone()[0]
            )
            broken_jobs = int(
                self._conn.execute(
                    """
                    SELECT COUNT(*) FROM action_jobs
                    WHERE failure_streak >= 2
                       OR auto_paused_reason IS NOT NULL
                    """
                ).fetchone()[0]
            )
            unread_errors = int(
                self._conn.execute(
                    """
                    SELECT COUNT(*) FROM action_runs
                    WHERE is_archived = 0
                      AND is_read = 0
                      AND status IN ('failed', 'timed_out', 'approval_timed_out')
                    """
                ).fetchone()[0]
            )
            enabled_jobs = int(
                self._conn.execute("SELECT COUNT(*) FROM action_jobs WHERE enabled = 1").fetchone()[0]
            )
            total_jobs = int(self._conn.execute("SELECT COUNT(*) FROM action_jobs").fetchone()[0])
            latest_row = self._conn.execute(
                "SELECT run_id, started_at FROM action_runs ORDER BY started_at DESC LIMIT 1"
            ).fetchone()
            return {
                "actions_enabled": actions_enabled,
                "unread_inbox": unread_inbox,
                "attention_count": attention_count,
                "active_runs": active_runs,
                "awaiting_approval": awaiting_approval,
                "issues_count": broken_jobs + unread_errors,
                "broken_jobs_count": broken_jobs,
                "unread_errors_count": unread_errors,
                "enabled_jobs": enabled_jobs,
                "total_jobs": total_jobs,
                "latest_run_id": str(latest_row["run_id"]) if latest_row else None,
                "latest_run_at": str(latest_row["started_at"]) if latest_row else None,
            }

    def get_issues(self, *, overdue_grace_minutes: int = 30) -> dict[str, Any]:
        now_dt = datetime.now(timezone.utc)
        overdue_cutoff = (now_dt - timedelta(minutes=overdue_grace_minutes)).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        )
        with self._lock:
            job_rows = self._conn.execute(
                """
                SELECT * FROM action_jobs
                WHERE failure_streak >= 2
                   OR auto_paused_reason IS NOT NULL
                   OR (enabled = 1 AND trigger_type IN ('cron', 'once') AND next_run_at IS NOT NULL AND next_run_at < ?)
                ORDER BY failure_streak DESC, updated_at DESC
                """,
                (overdue_cutoff,),
            ).fetchall()
            broken_jobs: list[dict[str, Any]] = []
            for r in job_rows:
                job = self._row_to_job(r)
                reasons: list[str] = []
                if job["auto_paused_reason"]:
                    reasons.append(str(job["auto_paused_reason"]))
                if job["failure_streak"] >= 2:
                    reasons.append(f"{job['failure_streak']} consecutive failures")
                if (
                    job["enabled"]
                    and job["trigger_type"] in ("cron", "once")
                    and job["next_run_at"]
                    and str(job["next_run_at"]) < overdue_cutoff
                ):
                    reasons.append("Schedule overdue")
                job["issue_reasons"] = reasons
                broken_jobs.append(job)

            run_rows = self._conn.execute(
                """
                SELECT * FROM action_runs
                WHERE is_archived = 0
                  AND status IN ('failed', 'timed_out', 'approval_timed_out', 'skipped_quota')
                ORDER BY started_at DESC
                LIMIT 100
                """
            ).fetchall()
            failed_runs = [self._row_to_run(r, include_body=False) for r in run_rows]
            return {
                "broken_jobs": broken_jobs,
                "failed_runs": failed_runs,
                "total_issues": len(broken_jobs) + sum(1 for r in failed_runs if not r["is_read"]),
            }

    def prune_quiet_runs(self, keep_days: int) -> int:
        if keep_days <= 0:
            return 0
        cutoff = (datetime.now(timezone.utc) - timedelta(days=keep_days)).strftime(
            "%Y-%m-%dT%H:%M:%SZ"
        )
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT run_id FROM action_runs
                WHERE is_starred = 0
                  AND (attention_level = 'quiet' OR status IN ('silent', 'skipped_by_gate', 'skipped_quota'))
                  AND started_at < ?
                """,
                (cutoff,),
            ).fetchall()
            if not rows:
                return 0
            ids = [str(r["run_id"]) for r in rows]
            for rid in ids:
                self._conn.execute("DELETE FROM action_runs_fts WHERE run_id = ?", (rid,))
                self._conn.execute("DELETE FROM action_runs WHERE run_id = ?", (rid,))
            self._conn.commit()
            return len(ids)
