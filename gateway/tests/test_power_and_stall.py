"""Tests for task-time SleepInhibitor and turn_stalled watchdog."""

from __future__ import annotations

import asyncio
from dataclasses import replace
import os

import pytest

from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.power import SleepInhibitor
from gravity_well_gateway.replay import ReplayHub
from gravity_well_gateway.storage import StorageManager
from gravity_well_gateway.supervisor import SessionSupervisor


class _FakeInhibitorProc:
    def __init__(self, argv: list[str]) -> None:
        self.argv = list(argv)
        self.returncode: int | None = None
        self.terminated = False
        self.killed = False
        self._done = asyncio.Event()

    def terminate(self) -> None:
        self.terminated = True
        self.returncode = 0
        self._done.set()

    def kill(self) -> None:
        self.killed = True
        self.returncode = -9
        self._done.set()

    async def wait(self) -> int:
        await self._done.wait()
        return self.returncode or 0


@pytest.mark.asyncio
async def test_sleep_inhibitor_refcount_grace_reacquire_and_fail_open() -> None:
    spawned: list[_FakeInhibitorProc] = []

    async def fake_spawn(argv):
        proc = _FakeInhibitorProc(list(argv))
        spawned.append(proc)
        return proc

    inhibitor = SleepInhibitor(
        enabled=True,
        grace_seconds=0.12,
        platform_name="linux",
        which_fn=lambda name: f"/usr/bin/{name}" if name == "systemd-inhibit" else None,
        spawn_fn=fake_spawn,
    )

    assert inhibitor.status()["backend"] == "systemd-inhibit"
    assert inhibitor.is_active is False

    # Acquiring two concurrent turns spawns only one systemd-inhibit process
    await inhibitor.acquire("s1:t1")
    await inhibitor.acquire("s2:t2")
    assert len(spawned) == 1
    assert inhibitor.is_active is True
    assert spawned[0].argv[:4] == [
        "/usr/bin/systemd-inhibit",
        "--what=idle:sleep",
        "--who=gravity-well-gateway",
        "--why=Active ACP session turn",
    ]

    # Releasing first turn keeps inhibitor alive
    await inhibitor.release("s1:t1")
    await asyncio.sleep(0.05)
    assert inhibitor.is_active is True

    # Releasing last turn starts grace timer; re-acquiring before expiry cancels release without respawning
    await inhibitor.release("s2:t2")
    await asyncio.sleep(0.04)
    assert inhibitor.is_active is True
    await inhibitor.acquire("s3:t3")
    await asyncio.sleep(0.14)
    assert len(spawned) == 1
    assert inhibitor.is_active is True

    # Releasing and letting grace window expire terminates cleanly
    await inhibitor.release("s3:t3")
    await asyncio.sleep(0.18)
    assert inhibitor.is_active is False
    assert spawned[0].terminated is True

    # Linux uses tail --pid=<pid> when tail is present so child exits if gateway crashes
    tail_spawned: list[_FakeInhibitorProc] = []

    async def tail_spawn(argv):
        proc = _FakeInhibitorProc(list(argv))
        tail_spawned.append(proc)
        return proc

    tail_inhibitor = SleepInhibitor(
        enabled=True,
        grace_seconds=0.0,
        platform_name="linux",
        which_fn=lambda name: f"/usr/bin/{name}" if name in ("systemd-inhibit", "tail") else None,
        spawn_fn=tail_spawn,
    )
    await tail_inhibitor.acquire("t-pid")
    assert tail_spawned[0].argv == [
        "/usr/bin/systemd-inhibit",
        "--what=idle:sleep",
        "--who=gravity-well-gateway",
        "--why=Active ACP session turn",
        "/usr/bin/tail",
        f"--pid={os.getpid()}",
        "-f",
        "/dev/null",
    ]
    await tail_inhibitor.close()

    # macOS uses caffeinate -i -w <pid> so child exits if gateway crashes
    mac_spawned: list[_FakeInhibitorProc] = []

    async def mac_spawn(argv):
        proc = _FakeInhibitorProc(list(argv))
        mac_spawned.append(proc)
        return proc

    mac_inhibitor = SleepInhibitor(
        enabled=True,
        grace_seconds=0.0,
        platform_name="darwin",
        which_fn=lambda name: f"/usr/bin/{name}" if name == "caffeinate" else None,
        spawn_fn=mac_spawn,
    )
    await mac_inhibitor.acquire("m1")
    assert mac_spawned[0].argv == ["/usr/bin/caffeinate", "-i", "-w", str(os.getpid())]
    await mac_inhibitor.close()
    assert mac_spawned[0].terminated is True

    # Missing binary fails open cleanly
    noop = SleepInhibitor(
        enabled=True,
        grace_seconds=0.0,
        platform_name="linux",
        which_fn=lambda _: None,
        spawn_fn=fake_spawn,
    )
    await noop.acquire("noop1")
    assert noop.is_active is False
    await noop.release("noop1")
    await noop.close()


@pytest.mark.asyncio
async def test_turn_stalled_watchdog_and_sleep_inhibitor_lifecycle(sandbox) -> None:
    spawned: list[_FakeInhibitorProc] = []

    async def fake_spawn(argv):
        proc = _FakeInhibitorProc(list(argv))
        spawned.append(proc)
        return proc

    base_cfg = GatewayConfig.from_env()
    cfg = replace(
        base_cfg,
        prevent_sleep=True,
        prevent_sleep_grace_seconds=0.05,
        stall_alert_seconds=0.15,
    )
    inhibitor = SleepInhibitor(
        enabled=True,
        grace_seconds=0.05,
        platform_name="linux",
        which_fn=lambda name: f"/usr/bin/{name}" if name == "systemd-inhibit" else None,
        spawn_fn=fake_spawn,
    )
    replay = ReplayHub()
    storage = StorageManager(cfg)
    sup = SessionSupervisor(cfg, replay, storage, sleep_inhibitor=inhibitor)

    try:
        snap = await sup.create_session(cwd=str(sandbox.workspace))
        sid = snap["session_id"]

        # 1. Silent slow turn should acquire sleep inhibitor and emit a single turn_stalled event
        await sup.submit_prompt(sid, text="[SLOW] keep working")
        deadline = asyncio.get_running_loop().time() + 1.0
        while not inhibitor.is_active and asyncio.get_running_loop().time() < deadline:
            await asyncio.sleep(0.01)
        assert inhibitor.is_active is True

        deadline = asyncio.get_running_loop().time() + 1.5
        stalled_events = []
        while asyncio.get_running_loop().time() < deadline:
            events = replay.get_session_events_http(sid, after=0, limit=200)["events"]
            stalled_events = [e for e in events if e["type"] == "turn_stalled"]
            if stalled_events:
                break
            await asyncio.sleep(0.03)

        assert len(stalled_events) == 1
        assert "quiet for" in stalled_events[0]["payload"]["message"].lower()

        # Cancel turn and wait for sleep inhibitor grace release
        await sup.cancel_turn(sid)
        deadline = asyncio.get_running_loop().time() + 2.0
        while asyncio.get_running_loop().time() < deadline:
            if not inhibitor.is_active and sup.get_session(sid)["status"] == "idle":
                break
            await asyncio.sleep(0.03)
        assert inhibitor.is_active is False
        assert len(spawned) == 1 and spawned[0].terminated is True

        # 2. Waiting on a pending permission gate must NOT emit turn_stalled
        before_count = len(stalled_events)
        await sup.submit_prompt(sid, text="[ASK_PERMISSION:echo ok] run check")

        # Wait until permission request arrives, then hold > stall_alert_seconds
        perm_req_id = None
        deadline = asyncio.get_running_loop().time() + 2.0
        while asyncio.get_running_loop().time() < deadline:
            cur = sup.get_session(sid)
            if cur["pending_permissions"]:
                perm_req_id = cur["pending_permissions"][0]["request_id"]
                break
            await asyncio.sleep(0.02)
        assert perm_req_id is not None

        await asyncio.sleep(0.28)
        events_during_gate = replay.get_session_events_http(sid, after=0, limit=200)["events"]
        assert len([e for e in events_during_gate if e["type"] == "turn_stalled"]) == before_count

        sup.resolve_permission(sid, perm_req_id, decision="allow_once")
        deadline = asyncio.get_running_loop().time() + 2.0
        while asyncio.get_running_loop().time() < deadline:
            if sup.get_session(sid)["status"] == "idle":
                break
            await asyncio.sleep(0.02)
    finally:
        await sup.shutdown()


@pytest.mark.asyncio
async def test_stall_watchdog_gives_open_tool_calls_3x_headroom(sandbox) -> None:
    import time as _time

    cfg = replace(
        GatewayConfig.from_env(),
        prevent_sleep=False,
        stall_alert_seconds=0.12,
    )
    replay = ReplayHub()
    storage = StorageManager(cfg)
    sup = SessionSupervisor(cfg, replay, storage)

    try:
        created = await sup.create_session(cwd=str(sandbox.workspace), title="Tool Headroom")
        sid = created["session_id"]
        live = sup._sessions[sid]

        # Simulate an active turn with an open in_progress tool call
        live.active_turn_id = "turn-tool-1"
        live.status = "running"
        live.last_activity_monotonic = _time.monotonic()
        live.active_tool_call_ids.add("tc_build_1")

        # Run watchdog for ~0.20s (> 1x 0.12s, < 3x 0.36s): must NOT alert yet
        watch_task = asyncio.create_task(sup._watch_turn_stall(live, "turn-tool-1"))
        try:
            await asyncio.sleep(0.20)
            events_mid = replay.get_session_events_http(sid, after=0, limit=50)["events"]
            assert not any(ev["type"] == "turn_stalled" for ev in events_mid)

            # Once tool call finishes, normal 1x threshold applies and alerts cleanly
            live.active_tool_call_ids.clear()
            await asyncio.sleep(0.18)
            events_after = replay.get_session_events_http(sid, after=0, limit=50)["events"]
            assert any(ev["type"] == "turn_stalled" for ev in events_after)
        finally:
            watch_task.cancel()
            try:
                await watch_task
            except asyncio.CancelledError:
                pass
    finally:
        await sup.shutdown()
