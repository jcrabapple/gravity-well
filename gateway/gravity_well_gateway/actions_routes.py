"""Authenticated `/api/actions/*` FastAPI router for Gravity Well proactive personal assistant."""

from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Query, Request
from pydantic import BaseModel, Field

from .actions_engine import ActionsManager, preview_cron_runs_utc
from .actions_store import ActionsStore
from .auth import require_auth
from .config import GatewayError


class CreateActionJobRequest(BaseModel):
    name: str
    description: str = ""
    enabled: bool = True
    trigger_type: str = "cron"
    cron_expr: str | None = None
    timezone: str = "America/New_York"
    run_at: str | None = None
    misfire_policy: str = "skip"
    cwd: str | None = None
    add_dirs: list[str] = Field(default_factory=list)
    prompt: str
    agent: str | None = None
    model: str = "gemini-3.8-flash"
    thought_level: str = "low"
    session_mode: str = "ephemeral"
    permission_policy: str = "auto_sandbox"
    allowed_commands: list[str] = Field(default_factory=list)
    approval_timeout_seconds: int = 900
    max_duration_seconds: int = 300
    max_tool_calls: int = 40
    quota_min_5h_percent: int = 20
    quota_min_weekly_percent: int = 15
    priority: str = "normal"
    gate_command: list[str] = Field(default_factory=list)
    notify_on: str = "attention_and_errors"


class UpdateActionJobRequest(BaseModel):
    name: str | None = None
    description: str | None = None
    enabled: bool | None = None
    trigger_type: str | None = None
    cron_expr: str | None = None
    timezone: str | None = None
    run_at: str | None = None
    misfire_policy: str | None = None
    cwd: str | None = None
    add_dirs: list[str] | None = None
    prompt: str | None = None
    agent: str | None = None
    model: str | None = None
    thought_level: str | None = None
    session_mode: str | None = None
    permission_policy: str | None = None
    allowed_commands: list[str] | None = None
    approval_timeout_seconds: int | None = None
    max_duration_seconds: int | None = None
    max_tool_calls: int | None = None
    quota_min_5h_percent: int | None = None
    quota_min_weekly_percent: int | None = None
    priority: str | None = None
    gate_command: list[str] | None = None
    notify_on: str | None = None


class TriggerActionJobRequest(BaseModel):
    trigger_source: str = "manual"
    payload: str | None = None
    bypass_gate: bool = False
    bypass_quota: bool = False


class UpdateActionRunRequest(BaseModel):
    is_read: bool | None = None
    is_starred: bool | None = None
    is_archived: bool | None = None
    snoozed_until: str | None = None


class CronPreviewRequest(BaseModel):
    cron_expr: str
    timezone: str = "America/New_York"
    count: int = 3


def create_actions_router() -> APIRouter:
    router = APIRouter(
        prefix="/api/actions",
        dependencies=[Depends(require_auth)],
        tags=["actions"],
    )

    @router.get("/summary")
    async def get_summary(request: Request) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return mgr.get_summary()

    @router.post("/cron/preview")
    async def preview_cron(body: CronPreviewRequest) -> dict[str, Any]:
        runs = preview_cron_runs_utc(body.cron_expr, body.timezone, count=body.count)
        return {"cron_expr": body.cron_expr, "timezone": body.timezone, "next_runs": runs}

    # ── Jobs ─────────────────────────────────────────────────────────────────

    @router.get("/jobs")
    async def list_jobs(request: Request) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return {"actions_enabled": mgr.enabled, "items": mgr.list_jobs()}

    @router.post("/jobs", status_code=201)
    async def create_job(request: Request, body: CreateActionJobRequest) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return mgr.create_job(body.model_dump())

    @router.get("/jobs/{job_id}")
    async def get_job(
        request: Request,
        job_id: str,
        limit: int = Query(default=20, ge=1, le=100),
    ) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return mgr.get_job_with_runs(job_id, limit=limit)

    @router.patch("/jobs/{job_id}")
    async def update_job(
        request: Request,
        job_id: str,
        body: UpdateActionJobRequest,
    ) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        patch = body.model_dump(exclude_unset=True)
        return mgr.update_job(job_id, patch)

    @router.delete("/jobs/{job_id}")
    async def delete_job(request: Request, job_id: str) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return mgr.delete_job(job_id)

    @router.post("/jobs/{job_id}/run", status_code=202)
    async def trigger_job(
        request: Request,
        job_id: str,
        body: TriggerActionJobRequest | None = None,
    ) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        req = body or TriggerActionJobRequest()
        src = req.trigger_source if req.trigger_source in ("manual", "webhook", "mcp", "retry") else "manual"
        return mgr.trigger_job(
            job_id,
            trigger_source=src,
            payload=req.payload,
            bypass_gate=req.bypass_gate,
            bypass_quota=req.bypass_quota,
        )

    # ── Runs / Inbox ─────────────────────────────────────────────────────────

    @router.get("/runs")
    async def list_runs(
        request: Request,
        view: str = Query(default="inbox"),
        job_id: str | None = Query(default=None),
        q: str | None = Query(default=None),
        limit: int = Query(default=50, ge=1, le=200),
        offset: int = Query(default=0, ge=0),
    ) -> dict[str, Any]:
        store: ActionsStore = request.app.state.actions_store
        return store.list_runs(view=view, job_id=job_id, q=q, limit=limit, offset=offset)

    @router.get("/runs/{run_id}")
    async def get_run(request: Request, run_id: str) -> dict[str, Any]:
        store: ActionsStore = request.app.state.actions_store
        return store.get_run(run_id)

    @router.patch("/runs/{run_id}")
    async def update_run(
        request: Request,
        run_id: str,
        body: UpdateActionRunRequest,
    ) -> dict[str, Any]:
        store: ActionsStore = request.app.state.actions_store
        patch = body.model_dump(exclude_unset=True)
        if not patch:
            raise GatewayError(400, "bad_request", "No updatable run fields provided.")
        return store.update_run(run_id, patch)

    @router.post("/runs/{run_id}/cancel")
    async def cancel_run(request: Request, run_id: str) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return await mgr.cancel_run(run_id)

    @router.post("/runs/{run_id}/retry", status_code=202)
    async def retry_run(request: Request, run_id: str) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return await mgr.retry_run(run_id)

    @router.post("/runs/{run_id}/continue-in-chat")
    async def continue_in_chat(request: Request, run_id: str) -> dict[str, Any]:
        mgr: ActionsManager = request.app.state.actions
        return await mgr.continue_in_chat(run_id)

    # ── Issues ───────────────────────────────────────────────────────────────

    @router.get("/issues")
    async def get_issues(request: Request) -> dict[str, Any]:
        store: ActionsStore = request.app.state.actions_store
        return store.get_issues()

    return router
