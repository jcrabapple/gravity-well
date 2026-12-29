"""Git VCS review/actions, workspace full-text code search, and non-blocking /btw side questions."""

from __future__ import annotations

import asyncio
from collections.abc import Sequence
import json
import os
from pathlib import Path, PurePosixPath
import shutil
from typing import Any
import weakref

from .cli_runner import run_agy_cli, run_scrubbed_subprocess
from .config import (
    GatewayConfig,
    GatewayError,
    is_subpath,
    utc_now_iso,
    validate_session_id,
    validate_workspace_dir,
)
from .redaction import redact_text
from .storage import SKIP_WORKSPACE_DIRS, StorageManager

MAX_DIFF_FILES = 100
MAX_FILE_DIFF_CHARS = 65_536
MAX_SEARCH_FILE_BYTES = 512 * 1024
MAX_SEARCH_LINE_CHARS = 240
MAX_TRANSCRIPT_CONTEXT_CHARS = 12_000
MAX_CONCURRENT_BTW = 2

_BTW_LOOP_SEMAPHORES: weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Semaphore] = (
    weakref.WeakKeyDictionary()
)
_BTW_ACTIVE_SESSIONS: set[str] = set()


def _get_btw_semaphore() -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    sem = _BTW_LOOP_SEMAPHORES.get(loop)
    if sem is None:
        sem = asyncio.Semaphore(MAX_CONCURRENT_BTW)
        _BTW_LOOP_SEMAPHORES[loop] = sem
    return sem


async def _run_git(
    config: GatewayConfig,
    cwd: str,
    args: list[str],
    *,
    timeout: float = 20.0,
) -> tuple[int, str, str]:
    return await run_scrubbed_subprocess(
        config,
        ["git", *args],
        cwd=cwd,
        timeout=timeout,
        extra_env={"GIT_TERMINAL_PROMPT": "0"},
        budget_bucket="git",
        max_concurrent=6,
        not_found_message="git binary not found on gateway host.",
    )


async def _resolve_git_repo_root(config: GatewayConfig, cwd: str) -> str | None:
    validated = validate_workspace_dir(cwd, config)
    rc, out, _ = await _run_git(config, validated, ["rev-parse", "--show-toplevel"])
    if rc != 0:
        return None
    repo_root = out.strip()
    if not repo_root:
        return None
    real_repo = os.path.realpath(repo_root)
    if not any(is_subpath(real_repo, allowed) for allowed in config.allowed_roots):
        return None
    if any(is_subpath(real_repo, denied) for denied in config.denied_dirs):
        return None
    return real_repo


def _is_denied_repo_path(config: GatewayConfig, repo_root: str, rel_path: str) -> bool:
    parts = PurePosixPath(rel_path).parts
    if not parts or any(p in ("..", ".") for p in parts):
        return True
    candidate = os.path.join(repo_root, *parts)
    real_target = os.path.realpath(candidate)
    if not is_subpath(real_target, repo_root):
        return True
    return any(is_subpath(real_target, denied) for denied in config.denied_dirs)


def _denied_repo_excludes(config: GatewayConfig, repo_root: str) -> list[str]:
    excludes: list[str] = []
    for denied in config.denied_dirs:
        if denied != repo_root and is_subpath(denied, repo_root):
            rel = os.path.relpath(denied, repo_root).replace(os.sep, "/")
            if rel and rel != ".":
                excludes.append(f":(exclude){rel}")
    return excludes


def _validate_relative_repo_path(config: GatewayConfig, repo_root: str, raw_path: str) -> str:
    if not isinstance(raw_path, str):
        raise GatewayError(422, "validation_error", "Path must be a string.")
    cleaned = raw_path.strip()
    if not cleaned:
        raise GatewayError(422, "validation_error", "Path must not be empty.")
    if cleaned == ".":
        return "."
    if "\x00" in cleaned or "\\" in cleaned or cleaned.startswith("/") or cleaned.startswith("-"):
        raise GatewayError(403, "forbidden", "Invalid repository file path.")
    parts = PurePosixPath(cleaned).parts
    if not parts or any(p in ("..", ".") for p in parts):
        raise GatewayError(403, "forbidden", "Path traversal is forbidden.")
    candidate = os.path.join(repo_root, *parts)
    real_target = os.path.realpath(candidate)
    if not is_subpath(real_target, repo_root):
        raise GatewayError(403, "forbidden", "Path escapes repository root.")
    if any(is_subpath(real_target, denied) for denied in config.denied_dirs):
        raise GatewayError(403, "forbidden", "Path targets a protected directory.")
    return "/".join(parts)


def _extract_diff_chunk_path(chunk: str) -> str | None:
    lines = chunk.splitlines()
    if not lines:
        return None
    header = lines[0]
    for line in lines[1:8]:
        if line.startswith("rename to "):
            return line[len("rename to ") :].strip()
        if line.startswith("copy to "):
            return line[len("copy to ") :].strip()
        if line.startswith("+++ b/"):
            return line[len("+++ b/") :].strip()
    for line in lines[1:8]:
        if line.startswith("--- a/"):
            return line[len("--- a/") :].strip()
    if header.startswith("diff --git a/"):
        rest = header[len("diff --git ") :]
        # Common symmetric case: "a/<path> b/<path>" (works even with spaces in <path>)
        if (len(rest) - 1) % 2 == 0:
            mid = (len(rest) - 1) // 2
            if rest[mid : mid + 3] == " b/" and rest[2:mid] == rest[mid + 3 :]:
                return rest[2:mid]
        marker = " b/"
        idx = rest.rfind(marker)
        if idx >= 0:
            return rest[idx + len(marker) :]
    return None


def _split_unified_diff_by_file(full_diff: str) -> dict[str, str]:
    """Split a multi-file `git diff` output into a `{rel_path: diff_text}` map."""
    if not full_diff:
        return {}
    chunks: list[list[str]] = []
    current: list[str] = []
    for line in full_diff.splitlines():
        if line.startswith("diff --git "):
            if current:
                chunks.append(current)
            current = [line]
        elif current:
            current.append(line)
    if current:
        chunks.append(current)

    by_path: dict[str, str] = {}
    for ch_lines in chunks:
        chunk_text = "\n".join(ch_lines)
        rel = _extract_diff_chunk_path(chunk_text)
        if rel:
            if rel in by_path:
                by_path[rel] = by_path[rel] + "\n" + chunk_text
            else:
                by_path[rel] = chunk_text
    return by_path


def _count_diff_stats(diff_text: str) -> tuple[int, int]:
    added = 0
    removed = 0
    for line in diff_text.splitlines():
        if line.startswith("+++ ") or line.startswith("--- ") or line.startswith("@@"):
            continue
        if line.startswith("+"):
            added += 1
        elif line.startswith("-"):
            removed += 1
    return added, removed


def _synthesize_untracked_diff(config: GatewayConfig, repo_root: str, rel_path: str) -> str:
    if _is_denied_repo_path(config, repo_root, rel_path):
        return ""
    full_path = os.path.join(repo_root, *PurePosixPath(rel_path).parts)
    real_path = os.path.realpath(full_path)
    if not is_subpath(real_path, repo_root) or not os.path.isfile(real_path):
        return ""
    try:
        st = os.stat(real_path)
        if st.st_size > MAX_FILE_DIFF_CHARS:
            return f"--- /dev/null\n+++ b/{rel_path}\n@@ -0,0 +1,1 @@\n+[Untracked file too large to preview ({st.st_size} bytes)]"
        raw = Path(real_path).read_bytes()
    except OSError:
        return ""
    if b"\x00" in raw:
        return f"--- /dev/null\n+++ b/{rel_path}\n@@ -0,0 +1,1 @@\n+[Binary untracked file ({len(raw)} bytes)]"
    text = raw.decode("utf-8", errors="replace")
    lines = text.splitlines()
    if not lines:
        return f"--- /dev/null\n+++ b/{rel_path}\n@@ -0,0 +0,0 @@\n"
    body = "\n".join(f"+{ln}" for ln in lines[:400])
    suffix = "\n+[... truncated ...]" if len(lines) > 400 else ""
    return f"--- /dev/null\n+++ b/{rel_path}\n@@ -0,0 +1,{len(lines)} @@\n{body}{suffix}"


def _parse_porcelain_z(raw_stdout: str) -> list[dict[str, Any]]:
    """Parse `git status --porcelain=v1 -uall -z` output accurately."""
    tokens = raw_stdout.split("\x00")
    entries: list[dict[str, Any]] = []
    idx = 0
    while idx < len(tokens):
        tok = tokens[idx]
        idx += 1
        if not tok or len(tok) < 4:
            continue
        xy = tok[:2]
        path = tok[3:]
        orig_path: str | None = None
        if xy[0] in ("R", "C") or xy[1] in ("R", "C"):
            if idx < len(tokens):
                orig_path = tokens[idx]
                idx += 1
        index_code = xy[0]
        worktree_code = xy[1]
        is_untracked = xy == "??"
        staged = (not is_untracked) and index_code not in (" ", "?")
        unstaged = is_untracked or worktree_code not in (" ", "?")
        if is_untracked:
            status_label = "untracked"
        elif index_code == "A" or worktree_code == "A":
            status_label = "added"
        elif index_code == "D" or worktree_code == "D":
            status_label = "deleted"
        elif index_code == "R" or worktree_code == "R":
            status_label = "renamed"
        else:
            status_label = "modified"
        entries.append(
            {
                "path": path,
                "orig_path": orig_path,
                "index_status": index_code,
                "worktree_status": worktree_code,
                "status": status_label,
                "staged": staged,
                "unstaged": unstaged,
            }
        )
    return entries


async def get_git_changes(
    config: GatewayConfig,
    cwd: str,
    *,
    scope: str = "uncommitted",
) -> dict[str, Any]:
    """Inspect uncommitted or branch Git diffs in the session workspace with secret redaction."""
    if scope not in ("uncommitted", "branch"):
        raise GatewayError(422, "validation_error", "scope must be 'uncommitted' or 'branch'.")

    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        return {
            "is_git_repo": False,
            "repo_root": "",
            "branch": "",
            "scope": scope,
            "ahead": 0,
            "behind": 0,
            "base_ref": "",
            "files": [],
        }

    _, branch_out, _ = await _run_git(config, repo_root, ["rev-parse", "--abbrev-ref", "HEAD"])
    branch = branch_out.strip() or "HEAD"

    ahead = 0
    behind = 0
    rc_ab, ab_out, _ = await _run_git(config, repo_root, ["rev-list", "--left-right", "--count", "@{u}...HEAD"])
    if rc_ab == 0:
        parts = ab_out.strip().split()
        if len(parts) == 2 and parts[0].isdigit() and parts[1].isdigit():
            behind = int(parts[0])
            ahead = int(parts[1])

    files_out: list[dict[str, Any]] = []
    base_ref = ""

    if scope == "uncommitted":
        rc_st, st_out, _ = await _run_git(config, repo_root, ["status", "--porcelain=v1", "-uall", "-z"])
        if rc_st != 0:
            return {
                "is_git_repo": True,
                "repo_root": config.to_logical_path(repo_root),
                "branch": branch,
                "scope": scope,
                "ahead": ahead,
                "behind": behind,
                "base_ref": "",
                "files": [],
            }
        parsed = [
            entry
            for entry in _parse_porcelain_z(st_out)
            if not _is_denied_repo_path(config, repo_root, entry["path"])
        ][:MAX_DIFF_FILES]

        batch_diffs: dict[str, str] = {}
        has_tracked = any(entry["status"] != "untracked" for entry in parsed)
        if has_tracked:
            rc_d, d_out, _ = await _run_git(
                config, repo_root, ["-c", "core.quotepath=false", "diff", "--no-ext-diff", "--no-color", "HEAD"]
            )
            if rc_d == 0:
                batch_diffs = _split_unified_diff_by_file(d_out)
            else:
                # Repo has no HEAD commit yet: merge cached and working-tree diffs in two single calls
                rc_c, c_out, _ = await _run_git(
                    config, repo_root, ["-c", "core.quotepath=false", "diff", "--no-ext-diff", "--no-color", "--cached"]
                )
                rc_w, w_out, _ = await _run_git(
                    config, repo_root, ["-c", "core.quotepath=false", "diff", "--no-ext-diff", "--no-color"]
                )
                cached_map = _split_unified_diff_by_file(c_out) if rc_c == 0 else {}
                wt_map = _split_unified_diff_by_file(w_out) if rc_w == 0 else {}
                for k in set(cached_map) | set(wt_map):
                    batch_diffs[k] = "\n".join(part for part in (cached_map.get(k, ""), wt_map.get(k, "")) if part)

        for entry in parsed:
            rel_path = entry["path"]
            if entry["status"] == "untracked":
                raw_diff = _synthesize_untracked_diff(config, repo_root, rel_path)
            else:
                raw_diff = batch_diffs.get(rel_path, "")
            if len(raw_diff) > MAX_FILE_DIFF_CHARS:
                raw_diff = raw_diff[:MAX_FILE_DIFF_CHARS] + "\n... [diff truncated]"
            redacted_diff = redact_text(raw_diff)
            add_cnt, del_cnt = _count_diff_stats(redacted_diff)
            files_out.append(
                {
                    "path": rel_path,
                    "status": entry["status"],
                    "staged": entry["staged"],
                    "unstaged": entry["unstaged"],
                    "additions": add_cnt,
                    "deletions": del_cnt,
                    "diff": redacted_diff,
                }
            )
    else:
        # Branch scope: compare against merge-base with main/master/origin/main (skipping current branch), or HEAD~1 fallback
        for candidate in ("main", "master", "origin/main", "origin/master"):
            if candidate == branch:
                continue
            rc_mb, mb_out, _ = await _run_git(config, repo_root, ["merge-base", "HEAD", candidate])
            if rc_mb == 0 and mb_out.strip():
                base_ref = candidate
                base_sha = mb_out.strip()
                break
        else:
            rc_prev, prev_out, _ = await _run_git(config, repo_root, ["rev-parse", "HEAD~1"])
            if rc_prev == 0 and prev_out.strip():
                base_ref = "HEAD~1"
                base_sha = prev_out.strip()
            else:
                base_sha = ""

        if base_sha:
            rc_ns, ns_out, _ = await _run_git(
                config, repo_root, ["-c", "core.quotepath=false", "diff", "--name-status", f"{base_sha}...HEAD"]
            )
            if rc_ns == 0:
                rc_bd, bd_out, _ = await _run_git(
                    config,
                    repo_root,
                    ["-c", "core.quotepath=false", "diff", "--no-ext-diff", "--no-color", f"{base_sha}...HEAD"],
                )
                branch_diffs = _split_unified_diff_by_file(bd_out) if rc_bd == 0 else {}
                status_map = {"A": "added", "D": "deleted", "M": "modified", "R": "renamed", "C": "copied"}
                for line in ns_out.splitlines():
                    if len(files_out) >= MAX_DIFF_FILES:
                        break
                    cols = line.split("\t")
                    if len(cols) < 2:
                        continue
                    code = cols[0][:1]
                    rel_path = cols[-1]
                    if _is_denied_repo_path(config, repo_root, rel_path):
                        continue
                    raw_diff = branch_diffs.get(rel_path, "")
                    if len(raw_diff) > MAX_FILE_DIFF_CHARS:
                        raw_diff = raw_diff[:MAX_FILE_DIFF_CHARS] + "\n... [diff truncated]"
                    redacted_diff = redact_text(raw_diff)
                    add_cnt, del_cnt = _count_diff_stats(redacted_diff)
                    files_out.append(
                        {
                            "path": rel_path,
                            "status": status_map.get(code, "modified"),
                            "staged": True,
                            "unstaged": False,
                            "additions": add_cnt,
                            "deletions": del_cnt,
                            "diff": redacted_diff,
                        }
                    )

    return {
        "is_git_repo": True,
        "repo_root": config.to_logical_path(repo_root),
        "branch": branch,
        "scope": scope,
        "ahead": ahead,
        "behind": behind,
        "base_ref": base_ref,
        "files": files_out,
    }


async def stage_git_path(config: GatewayConfig, cwd: str, path: str) -> dict[str, Any]:
    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        raise GatewayError(400, "bad_request", "Workspace is not a Git repository.")
    safe_path = _validate_relative_repo_path(config, repo_root, path)
    if safe_path == ".":
        excludes = _denied_repo_excludes(config, repo_root)
        args = ["add", "-A", "--", ".", *excludes] if excludes else ["add", "-A"]
    else:
        args = ["add", "--", safe_path]
    rc, _, err = await _run_git(config, repo_root, args)
    if rc != 0:
        raise GatewayError(400, "git_error", redact_text(err.strip()) or "git add failed.")
    return {"ok": True, "path": safe_path, "action": "stage"}


async def unstage_git_path(config: GatewayConfig, cwd: str, path: str) -> dict[str, Any]:
    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        raise GatewayError(400, "bad_request", "Workspace is not a Git repository.")
    safe_path = _validate_relative_repo_path(config, repo_root, path)
    # Check if HEAD exists; on initial unborn branch use git rm --cached
    rc_head, _, _ = await _run_git(config, repo_root, ["rev-parse", "--verify", "HEAD"])
    if rc_head == 0:
        args = ["reset", "HEAD"] if safe_path == "." else ["reset", "HEAD", "--", safe_path]
    else:
        args = ["rm", "--cached", "-r", "."] if safe_path == "." else ["rm", "--cached", "--", safe_path]
    rc, _, err = await _run_git(config, repo_root, args)
    if rc != 0:
        raise GatewayError(400, "git_error", redact_text(err.strip()) or "git reset failed.")
    return {"ok": True, "path": safe_path, "action": "unstage"}


async def discard_git_path(config: GatewayConfig, cwd: str, path: str) -> dict[str, Any]:
    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        raise GatewayError(400, "bad_request", "Workspace is not a Git repository.")
    safe_path = _validate_relative_repo_path(config, repo_root, path)
    if safe_path == ".":
        raise GatewayError(400, "bad_request", "Discarding the entire repository at once is not allowed; discard individual files.")
    rc_ls, _, _ = await _run_git(config, repo_root, ["ls-files", "--error-unmatch", "--", safe_path])
    if rc_ls != 0:
        # Untracked file inside repo root
        target = os.path.realpath(os.path.join(repo_root, *PurePosixPath(safe_path).parts))
        if not is_subpath(target, repo_root) or target == repo_root:
            raise GatewayError(403, "forbidden", "Path escapes repository root.")
        if any(is_subpath(target, denied) for denied in config.denied_dirs):
            raise GatewayError(403, "forbidden", "Path targets a protected directory.")
        if os.path.isfile(target):
            os.unlink(target)
        return {"ok": True, "path": safe_path, "action": "discard"}
    rc, _, err = await _run_git(config, repo_root, ["checkout", "--", safe_path])
    if rc != 0:
        raise GatewayError(400, "git_error", redact_text(err.strip()) or "git checkout failed.")
    return {"ok": True, "path": safe_path, "action": "discard"}


async def commit_git_changes(
    config: GatewayConfig,
    cwd: str,
    *,
    message: str,
    amend: bool = False,
) -> dict[str, Any]:
    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        raise GatewayError(400, "bad_request", "Workspace is not a Git repository.")
    clean_msg = message.strip()
    if not clean_msg:
        raise GatewayError(422, "validation_error", "Commit message must not be empty.")
    args = ["commit", "-m", clean_msg]
    if amend:
        args.insert(1, "--amend")
    rc, out, err = await _run_git(config, repo_root, args, timeout=30.0)
    if rc != 0:
        detail = redact_text((err or out).strip()) or "git commit failed."
        raise GatewayError(400, "git_error", detail)
    _, sha_out, _ = await _run_git(config, repo_root, ["rev-parse", "--short", "HEAD"])
    return {
        "ok": True,
        "commit_sha": sha_out.strip(),
        "output": redact_text(out.strip()),
    }


async def push_git_changes(config: GatewayConfig, cwd: str) -> dict[str, Any]:
    repo_root = await _resolve_git_repo_root(config, cwd)
    if repo_root is None:
        raise GatewayError(400, "bad_request", "Workspace is not a Git repository.")
    rc, out, err = await _run_git(config, repo_root, ["push"], timeout=45.0)
    if rc != 0:
        detail = redact_text((err or out).strip()) or "git push failed."
        raise GatewayError(400, "git_error", detail)
    return {
        "ok": True,
        "output": redact_text((out or err).strip() or "Pushed successfully."),
    }


async def search_workspace_code(
    config: GatewayConfig,
    roots: Sequence[str],
    q: str,
    *,
    limit: int = 50,
) -> dict[str, Any]:
    """Full-text code search across validated session roots with symlink containment and redaction."""
    query = q.strip()
    clamped_limit = max(1, min(limit, 100))
    if not query:
        return {"query": "", "items": [], "truncated": False}

    validated_roots = [validate_workspace_dir(r, config) for r in roots]
    rg_bin = shutil.which("rg")
    items: list[dict[str, Any]] = []
    truncated = False

    if rg_bin:
        for root_logical in validated_roots:
            if len(items) >= clamped_limit:
                truncated = True
                break
            root_real = os.path.realpath(root_logical)
            cmd = [
                rg_bin,
                "--json",
                "--smart-case",
                "--fixed-strings",
                "--max-count",
                "8",
                "--max-filesize",
                "512K",
            ]
            for skip in sorted(SKIP_WORKSPACE_DIRS):
                cmd.extend(["--glob", f"!{skip}/**"])
            cmd.extend(["--", query, root_real])
            try:
                _, out_text, _ = await run_scrubbed_subprocess(
                    config,
                    cmd,
                    cwd=root_real,
                    timeout=10.0,
                    budget_bucket="rg",
                    max_concurrent=4,
                )
            except GatewayError:
                continue

            for raw_line in out_text.splitlines():
                if not raw_line.strip():
                    continue
                try:
                    ev = json.loads(raw_line)
                except json.JSONDecodeError:
                    continue
                if not isinstance(ev, dict) or ev.get("type") != "match":
                    continue
                data = ev.get("data")
                if not isinstance(data, dict):
                    continue
                path_obj = data.get("path")
                fpath = path_obj.get("text") if isinstance(path_obj, dict) else None
                if not isinstance(fpath, str) or not fpath:
                    continue
                real_f = os.path.realpath(fpath)
                if not is_subpath(real_f, root_real):
                    continue
                if any(is_subpath(real_f, denied) for denied in config.denied_dirs):
                    continue
                rel_path = os.path.relpath(real_f, root_real).replace(os.sep, "/")
                line_num = int(data.get("line_number") or 1)
                col_num = 1
                submatches = data.get("submatches")
                if isinstance(submatches, list) and submatches and isinstance(submatches[0], dict):
                    start_val = submatches[0].get("start")
                    if isinstance(start_val, int):
                        col_num = start_val + 1
                lines_obj = data.get("lines")
                raw_text = lines_obj.get("text") if isinstance(lines_obj, dict) else ""
                snippet = redact_text(str(raw_text or "").strip())[:MAX_SEARCH_LINE_CHARS]
                items.append(
                    {
                        "path": rel_path,
                        "root": root_logical,
                        "line": line_num,
                        "column": col_num,
                        "text": snippet,
                    }
                )
                if len(items) >= clamped_limit:
                    truncated = True
                    break
        return {"query": query, "items": items, "truncated": truncated}

    # Pure-Python fallback when ripgrep is unavailable
    q_lower = query.lower()
    for root_logical in validated_roots:
        if len(items) >= clamped_limit:
            truncated = True
            break
        root_real = os.path.realpath(root_logical)
        for dirpath, dirnames, filenames in os.walk(root_real, followlinks=False):
            kept: list[str] = []
            for d in sorted(dirnames):
                if d in SKIP_WORKSPACE_DIRS or d.startswith("."):
                    continue
                full_d = os.path.join(dirpath, d)
                if os.path.islink(full_d):
                    continue
                real_d = os.path.realpath(full_d)
                if is_subpath(real_d, root_real) and not any(
                    is_subpath(real_d, denied) for denied in config.denied_dirs
                ):
                    kept.append(d)
            dirnames[:] = kept

            for fname in sorted(filenames):
                full_f = os.path.join(dirpath, fname)
                real_f = os.path.realpath(full_f)
                if not is_subpath(real_f, root_real) or not os.path.isfile(real_f):
                    continue
                if any(is_subpath(real_f, denied) for denied in config.denied_dirs):
                    continue
                try:
                    if os.path.getsize(real_f) > MAX_SEARCH_FILE_BYTES:
                        continue
                    raw = Path(real_f).read_bytes()
                except OSError:
                    continue
                if b"\x00" in raw:
                    continue
                rel_path = os.path.relpath(real_f, root_real).replace(os.sep, "/")
                per_file = 0
                for idx, line in enumerate(raw.decode("utf-8", errors="replace").splitlines(), start=1):
                    col_idx = line.lower().find(q_lower)
                    if col_idx >= 0:
                        items.append(
                            {
                                "path": rel_path,
                                "root": root_logical,
                                "line": idx,
                                "column": col_idx + 1,
                                "text": redact_text(line.strip())[:MAX_SEARCH_LINE_CHARS],
                            }
                        )
                        per_file += 1
                        if len(items) >= clamped_limit:
                            truncated = True
                            break
                        if per_file >= 8:
                            break
                if truncated:
                    break
            if truncated:
                break

    return {"query": query, "items": items, "truncated": truncated}


def _build_recent_transcript_context(storage: StorageManager, session_id: str) -> str:
    """Read recent redacted transcript turns from brain/{session_id} for /btw context."""
    try:
        content, _ = storage.read_brain_artifact(
            session_id=session_id,
            artifact_path=".system_generated/logs/transcript.jsonl",
            raw=False,
        )
    except GatewayError:
        return ""
    lines = content.decode("utf-8", errors="replace").splitlines()
    snippets: list[str] = []
    for raw in lines[-24:]:
        raw = raw.strip()
        if not raw:
            continue
        try:
            obj = json.loads(raw)
        except json.JSONDecodeError:
            continue
        if not isinstance(obj, dict):
            continue
        role = str(obj.get("role") or obj.get("type") or "")
        text = obj.get("text") or obj.get("content") or obj.get("message") or ""
        if isinstance(text, list):
            parts = [
                str(p.get("text") or "")
                for p in text
                if isinstance(p, dict) and p.get("text")
            ]
            text = " ".join(parts)
        text_s = str(text).strip()
        if text_s:
            snippets.append(f"[{role or 'turn'}] {text_s[:600]}")
    joined = "\n".join(snippets)
    return joined[-MAX_TRANSCRIPT_CONTEXT_CHARS:]


async def ask_side_question(
    config: GatewayConfig,
    storage: StorageManager,
    *,
    session_id: str,
    cwd: str,
    question: str,
    model: str | None = None,
) -> dict[str, Any]:
    """Run a non-blocking read-only /btw side question in the session workspace."""
    validate_session_id(session_id)
    clean_q = question.strip()
    if not clean_q:
        raise GatewayError(422, "validation_error", "Side question must not be empty.")
    validated_cwd = validate_workspace_dir(cwd, config)

    context_excerpt = _build_recent_transcript_context(storage, session_id)
    prompt_parts = [
        "You are answering a quick read-only /btw side question alongside an active Antigravity session.",
        "Do NOT edit files, do NOT run mutating commands, and keep your answer concise and accurate.",
    ]
    if context_excerpt:
        prompt_parts.append(f"\nRecent main conversation context:\n{context_excerpt}\n")
    prompt_parts.append(f"Side question: {clean_q}")
    full_prompt = "\n".join(prompt_parts)

    args = [
        "-p",
        full_prompt,
        "--mode",
        "plan",
        "--output-format",
        "text",
        "--disable-slash-commands",
        "--print-timeout",
        "60s",
    ]
    if model and not model.startswith("-"):
        args.extend(["--model", model])

    if session_id in _BTW_ACTIVE_SESSIONS:
        raise GatewayError(
            429,
            "too_many_requests",
            "A /btw side question is already running for this session.",
        )

    _BTW_ACTIVE_SESSIONS.add(session_id)
    try:
        async with _get_btw_semaphore():
            rc, stdout, stderr = await run_agy_cli(config, args, cwd=validated_cwd, timeout=65.0)
    finally:
        _BTW_ACTIVE_SESSIONS.discard(session_id)
    answer = redact_text(stdout.strip())
    if rc != 0 and not answer:
        detail = redact_text(stderr.strip()) or f"agy -p exited with code {rc}"
        raise GatewayError(502, "acp_upstream_error", detail)
    return {
        "session_id": session_id,
        "question": clean_q,
        "answer": answer or "(No response)",
        "ts": utc_now_iso(),
    }
