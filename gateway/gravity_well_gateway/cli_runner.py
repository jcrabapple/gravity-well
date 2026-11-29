"""Safe one-shot `agy` CLI subprocess runner immune to orphaned descendants holding stdio pipes."""

from __future__ import annotations

import asyncio
import os
import signal
from typing import Mapping
import weakref

from .config import GatewayConfig, GatewayError, build_child_env

DEFAULT_PROCESS_BUDGET_CONCURRENCY = 8

_BUDGET_SEMAPHORES: weakref.WeakKeyDictionary[
    asyncio.AbstractEventLoop, dict[tuple[str, int], asyncio.Semaphore]
] = weakref.WeakKeyDictionary()


def _get_budget_semaphore(bucket: str, limit: int) -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    per_loop = _BUDGET_SEMAPHORES.get(loop)
    if per_loop is None:
        per_loop = {}
        _BUDGET_SEMAPHORES[loop] = per_loop
    key = (bucket, max(1, limit))
    sem = per_loop.get(key)
    if sem is None:
        sem = asyncio.Semaphore(key[1])
        per_loop[key] = sem
    return sem


async def run_scrubbed_subprocess(
    config: GatewayConfig,
    argv: list[str],
    *,
    cwd: str | os.PathLike[str],
    timeout: float = 20.0,
    extra_env: Mapping[str, str] | None = None,
    budget_bucket: str = "default",
    max_concurrent: int = DEFAULT_PROCESS_BUDGET_CONCURRENCY,
    not_found_message: str | None = None,
    timeout_status: int = 504,
    timeout_code: str = "gateway_timeout",
) -> tuple[int, str, str]:
    """Central ProcessBudget runner: enforces scrubbed child env, concurrency cap, and timeout cleanup."""
    if not argv:
        raise GatewayError(400, "bad_request", "Subprocess argv must not be empty.")
    child_env = build_child_env(home_override=config.home_dir)
    if extra_env:
        child_env.update(extra_env)

    sem = _get_budget_semaphore(budget_bucket, max_concurrent)
    async with sem:
        try:
            proc = await asyncio.create_subprocess_exec(
                *argv,
                cwd=str(cwd),
                env=child_env,
                stdin=asyncio.subprocess.DEVNULL,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE,
            )
        except FileNotFoundError as exc:
            raise GatewayError(
                503,
                "service_unavailable",
                not_found_message or f"{argv[0]} binary not found on gateway host.",
            ) from exc
        except OSError as exc:
            raise GatewayError(502, "bad_gateway", f"Failed to launch {argv[0]}: {exc}") from exc

        try:
            out_b, err_b = await asyncio.wait_for(proc.communicate(), timeout=timeout)
        except asyncio.TimeoutError as exc:
            try:
                proc.kill()
            except ProcessLookupError:
                pass
            await proc.wait()
            label = " ".join(argv[:2])
            raise GatewayError(timeout_status, timeout_code, f"{label} timed out.") from exc

    return (
        int(proc.returncode or 0),
        out_b.decode("utf-8", errors="replace"),
        err_b.decode("utf-8", errors="replace"),
    )


def _kill_process_group(pgid: int, sig: int) -> None:
    if pgid <= 0 or not hasattr(os, "killpg"):
        return
    try:
        os.killpg(pgid, sig)
    except (ProcessLookupError, PermissionError, OSError):
        pass


def _close_proc_pipes(proc: asyncio.subprocess.Process) -> None:
    transport = getattr(proc, "_transport", None)
    if transport is None:
        return
    for fd in (1, 2):
        try:
            pipe_tr = transport.get_pipe_transport(fd)
            if pipe_tr is not None:
                pipe_tr.close()
        except Exception:
            pass


async def _drain_stream(stream: asyncio.StreamReader | None, buf: bytearray) -> None:
    if stream is None:
        return
    try:
        while True:
            chunk = await stream.read(65536)
            if not chunk:
                break
            buf.extend(chunk)
    except asyncio.CancelledError:
        raise
    except Exception:
        return


async def run_agy_cli(
    config: GatewayConfig,
    args: list[str],
    *,
    cwd: str | os.PathLike[str] | None = None,
    timeout: float = 15.0,
    cleanup_process_group: bool = True,
    drain_grace: float = 0.25,
) -> tuple[int, str, str]:
    """Run a one-shot `agy` command in its own process group without hanging on leaked stdio FDs.

    Under uvloop, subprocess stdout/stderr use socketpairs. If `agy` spawns a child (e.g. an MCP
    server wrapper) whose grandchild survives after `agy` exits while still holding inherited
    stdout/stderr FDs, `proc.communicate()` hangs waiting for EOF until `timeout` expires.
    Waiting on `proc.wait()`, draining stdout/stderr concurrently, and reaping the one-shot
    process group avoids both false timeouts and orphaned grandchild leaks.
    """
    resolved_cwd = (
        str(cwd)
        if cwd is not None and os.path.isdir(str(cwd))
        else str(config.default_cwd if config.default_cwd.is_dir() else config.home_dir)
    )
    try:
        proc = await asyncio.create_subprocess_exec(
            config.agy_bin,
            *args,
            cwd=resolved_cwd,
            env=build_child_env(home_override=config.home_dir),
            stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            start_new_session=True,
        )
    except FileNotFoundError as exc:
        raise GatewayError(
            503,
            "service_unavailable",
            f"Antigravity CLI binary not found: {config.agy_bin}",
        ) from exc
    except OSError as exc:
        raise GatewayError(
            502,
            "acp_upstream_error",
            f"Failed to launch agy CLI: {exc}",
        ) from exc

    out_buf = bytearray()
    err_buf = bytearray()
    out_task = asyncio.create_task(_drain_stream(proc.stdout, out_buf))
    err_task = asyncio.create_task(_drain_stream(proc.stderr, err_buf))
    pgid = proc.pid

    try:
        try:
            await asyncio.wait_for(proc.wait(), timeout=timeout)
        except asyncio.TimeoutError as exc:
            _kill_process_group(pgid, signal.SIGKILL)
            try:
                proc.kill()
            except ProcessLookupError:
                pass
            try:
                await asyncio.wait_for(proc.wait(), timeout=2.0)
            except asyncio.TimeoutError:
                pass
            raise GatewayError(
                502,
                "acp_upstream_error",
                f"agy {' '.join(args[:2])} timed out after {timeout:.0f}s.",
            ) from exc

        # Primary CLI process has exited; allow any final buffered output to drain.
        pending = [t for t in (out_task, err_task) if not t.done()]
        if pending:
            _, still_pending = await asyncio.wait(pending, timeout=drain_grace)
            if still_pending and cleanup_process_group:
                # Reap any orphaned descendants in the one-shot process group holding stdio open.
                _kill_process_group(pgid, signal.SIGTERM)
                _, still_pending = await asyncio.wait(still_pending, timeout=0.3)
                if still_pending:
                    _kill_process_group(pgid, signal.SIGKILL)
                    await asyncio.wait(still_pending, timeout=0.5)

        if cleanup_process_group:
            _kill_process_group(pgid, signal.SIGKILL)
    finally:
        for task in (out_task, err_task):
            if not task.done():
                task.cancel()
        await asyncio.gather(out_task, err_task, return_exceptions=True)
        _close_proc_pipes(proc)

    return (
        int(proc.returncode or 0),
        bytes(out_buf).decode("utf-8", errors="replace"),
        bytes(err_buf).decode("utf-8", errors="replace"),
    )
