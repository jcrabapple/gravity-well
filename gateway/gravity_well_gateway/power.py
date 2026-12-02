"""Task-time OS idle-sleep inhibitor for active ACP turns.

Holds an OS sleep inhibitor (`systemd-inhibit` on Linux, `caffeinate` on macOS)
only while at least one ACP turn is actively running, with a configurable idle
grace window before releasing. Fails open cleanly if no inhibitor binary is
available (e.g. containers or minimal headless environments).
"""

from __future__ import annotations

import asyncio
import logging
import os
import shutil
import sys
from collections.abc import Awaitable, Callable, Sequence
from typing import Any

logger = logging.getLogger(__name__)


async def _default_spawn(argv: Sequence[str]) -> asyncio.subprocess.Process:
    return await asyncio.create_subprocess_exec(
        *argv,
        stdin=asyncio.subprocess.DEVNULL,
        stdout=asyncio.subprocess.DEVNULL,
        stderr=asyncio.subprocess.DEVNULL,
    )


class SleepInhibitor:
    """Reference-counted OS idle-sleep guard with an idle grace window."""

    def __init__(
        self,
        *,
        enabled: bool = True,
        grace_seconds: float = 120.0,
        platform_name: str | None = None,
        which_fn: Callable[[str], str | None] | None = None,
        spawn_fn: Callable[[Sequence[str]], Awaitable[Any]] | None = None,
    ) -> None:
        self._enabled = bool(enabled)
        self._grace_seconds = max(0.0, float(grace_seconds))
        self._platform = (platform_name or sys.platform).lower()
        self._which = which_fn or shutil.which
        self._spawn = spawn_fn or _default_spawn
        self._backend, self._argv = self._resolve_backend()
        self._lock = asyncio.Lock()
        self._held_tokens: set[str] = set()
        self._proc: Any | None = None
        self._release_task: asyncio.Task[None] | None = None

    def _resolve_backend(self) -> tuple[str | None, list[str] | None]:
        pid = str(os.getpid())
        if self._platform.startswith("linux"):
            binary = self._which("systemd-inhibit")
            if binary:
                tail_bin = self._which("tail")
                if tail_bin:
                    hold_cmd = [tail_bin, f"--pid={pid}", "-f", "/dev/null"]
                else:
                    hold_cmd = ["sleep", "infinity"]
                return (
                    "systemd-inhibit",
                    [
                        binary,
                        "--what=idle:sleep",
                        "--who=gravity-well-gateway",
                        "--why=Active ACP session turn",
                        *hold_cmd,
                    ],
                )
        elif self._platform == "darwin":
            binary = self._which("caffeinate")
            if binary:
                return ("caffeinate", [binary, "-i", "-w", pid])
        return (None, None)

    @property
    def is_active(self) -> bool:
        return self._proc is not None and getattr(self._proc, "returncode", None) is None

    def status(self) -> dict[str, Any]:
        return {
            "enabled": self._enabled,
            "active": self.is_active,
            "backend": self._backend,
            "held_turns": len(self._held_tokens),
            "grace_seconds": self._grace_seconds,
        }

    async def acquire(self, token: str) -> None:
        """Hold the sleep inhibitor while `token` is active."""
        if not self._enabled or not self._argv:
            return
        async with self._lock:
            self._held_tokens.add(token)
            if self._release_task is not None:
                self._release_task.cancel()
                self._release_task = None
            if self.is_active:
                return
            try:
                self._proc = await self._spawn(self._argv)
            except Exception as exc:  # pragma: no cover - defensive fail-open
                logger.debug("SleepInhibitor failed to spawn %s: %s", self._backend, exc)
                self._proc = None

    async def release(self, token: str) -> None:
        """Release `token`; terminates the inhibitor after the idle grace period."""
        if not self._enabled:
            return
        async with self._lock:
            self._held_tokens.discard(token)
            if self._held_tokens or not self.is_active:
                return
            if self._grace_seconds <= 0.0:
                await self._terminate_locked()
                return
            if self._release_task is not None:
                self._release_task.cancel()
            self._release_task = asyncio.create_task(self._delayed_release())

    async def _delayed_release(self) -> None:
        try:
            await asyncio.sleep(self._grace_seconds)
            async with self._lock:
                self._release_task = None
                if not self._held_tokens:
                    await self._terminate_locked()
        except asyncio.CancelledError:
            return

    async def _terminate_locked(self) -> None:
        proc = self._proc
        self._proc = None
        if proc is None:
            return
        if getattr(proc, "returncode", None) is not None:
            return
        try:
            proc.terminate()
        except ProcessLookupError:
            return
        except Exception:
            return
        wait_fn = getattr(proc, "wait", None)
        if callable(wait_fn):
            try:
                await asyncio.wait_for(wait_fn(), timeout=2.0)
            except asyncio.TimeoutError:
                try:
                    proc.kill()
                except Exception:
                    pass
                try:
                    await asyncio.wait_for(wait_fn(), timeout=1.0)
                except Exception:
                    pass
            except Exception:
                pass

    async def close(self) -> None:
        """Immediately cancel any grace timer and terminate the inhibitor."""
        async with self._lock:
            if self._release_task is not None:
                self._release_task.cancel()
                self._release_task = None
            self._held_tokens.clear()
            await self._terminate_locked()
