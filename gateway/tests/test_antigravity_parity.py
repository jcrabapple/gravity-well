"""Comprehensive tests for Antigravity CLI/App parity features (Groups 2-5):
Git VCS diff/stage/unstage/discard/commit, workspace code search, /btw side questions,
subagents/swarm transcripts, skills/rules/hooks/projects, CLI settings allowlist,
plugin discovery, observatory /credits, Git worktree creation, and fork fallback.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
import sqlite3
import stat
import subprocess
import sys

from starlette.testclient import TestClient

from conftest import SandboxEnv
from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.main import create_app


def _init_git_repo(repo_dir: Path) -> None:
    def _git(*args: str) -> None:
        proc = subprocess.run(
            ["git", *args],
            cwd=str(repo_dir),
            capture_output=True,
            text=True,
            check=False,
        )
        assert proc.returncode == 0, f"git {args} failed: {proc.stderr}"

    _git("init", "-b", "main")
    _git("config", "user.email", "test@example.com")
    _git("config", "user.name", "Gravity Test")
    (repo_dir / "app.py").write_text("def greet():\n    return 'hello'\n", encoding="utf-8")
    _git("add", "app.py")
    _git("commit", "-m", "initial commit")


def _install_parity_agy_shim(sandbox: SandboxEnv, tmp_path: Path) -> None:
    orig_fake = tmp_path / "bin" / "fake_agy_parity_orig"
    orig_fake.write_text(sandbox.fake_agy_bin.read_text(encoding="utf-8"), encoding="utf-8")
    orig_fake.chmod(orig_fake.stat().st_mode | stat.S_IXUSR)

    shim_code = f'''#!{sys.executable}
import json, os, sys

ORIG = {str(orig_fake)!r}
argv = sys.argv[1:]

if argv and argv[0] == "acp":
    os.execv(ORIG, [ORIG, *argv])

if argv == ["--version"]:
    print("agy 1.5.18")
    sys.exit(0)

if argv[:2] == ["-p", "/credits"]:
    print(json.dumps({{
        "status": "SUCCESS",
        "command": {{
            "name": "credits",
            "data": {{"remaining_credits": 420, "upgrade_uri": "https://antigravity.google/g1-upgrade"}},
        }},
    }}))
    sys.exit(0)

if argv and argv[0] == "-p":
    prompt = argv[1] if len(argv) > 1 else ""
    print("Side answer for: " + prompt.splitlines()[-1] + " token=ghp_1234567890abcdefghijklmnop1234567890")
    sys.exit(0)

if argv == ["plugin", "list", "--json"]:
    print("[]")
    sys.exit(0)

if argv[:2] == ["plugin", "install"]:
    print(f"installed {{argv[2]}}")
    sys.exit(0)

os.execv(ORIG, [ORIG, *argv])
'''
    sandbox.fake_agy_bin.write_text(shim_code, encoding="utf-8")
    sandbox.fake_agy_bin.chmod(sandbox.fake_agy_bin.stat().st_mode | stat.S_IXUSR)


def test_git_changes_code_search_and_btw_side_question(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    _install_parity_agy_shim(sandbox, tmp_path)
    _init_git_repo(sandbox.workspace)

    # Create a secret-bearing edit and an untracked file + symlink escape outside repo
    (sandbox.workspace / "app.py").write_text(
        "def greet():\n    token = 'ghp_1234567890abcdefghijklmnop1234567890'\n    return 'hi'\n",
        encoding="utf-8",
    )
    (sandbox.workspace / "notes.txt").write_text("search_needle_alpha\n", encoding="utf-8")
    outside_secret = tmp_path / "outside.txt"
    outside_secret.write_text("search_needle_alpha outside\n", encoding="utf-8")
    (sandbox.workspace / "escape_link.txt").symlink_to(outside_secret)

    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        created = tc.post(
            "/api/sessions",
            headers=auth_headers,
            json={"cwd": str(sandbox.workspace)},
        )
        assert created.status_code == 201
        sid = created.json()["session_id"]

        # 1. GET /changes (uncommitted) returns redacted diff and untracked file
        ch = tc.get(f"/api/sessions/{sid}/changes?scope=uncommitted", headers=auth_headers)
        assert ch.status_code == 200
        body = ch.json()
        assert body["is_git_repo"] is True
        assert body["branch"] == "main"
        by_path = {f["path"]: f for f in body["files"]}
        assert "app.py" in by_path
        assert "notes.txt" in by_path
        assert "ghp_1234567890" not in by_path["app.py"]["diff"]
        assert "[REDACTED]" in by_path["app.py"]["diff"]

        # 2. Traversal / flag injection rejected with 403
        assert tc.post(
            f"/api/sessions/{sid}/changes/stage",
            headers=auth_headers,
            json={"path": "../etc/passwd"},
        ).status_code == 403
        assert tc.post(
            f"/api/sessions/{sid}/changes/stage",
            headers=auth_headers,
            json={"path": "--all"},
        ).status_code == 403

        # 3. Stage, unstage, discard untracked, stage & commit (verifying pre-commit hook env is scrubbed!)
        hook_env_dump = tmp_path / "hook_env.txt"
        pre_commit_hook = sandbox.workspace / ".git" / "hooks" / "pre-commit"
        pre_commit_hook.write_text(
            f"#!/bin/sh\nenv > {str(hook_env_dump)!r}\nexit 0\n",
            encoding="utf-8",
        )
        pre_commit_hook.chmod(0o755)

        assert tc.post(f"/api/sessions/{sid}/changes/stage", headers=auth_headers, json={"path": "app.py"}).status_code == 200
        ch_staged = tc.get(f"/api/sessions/{sid}/changes?scope=uncommitted", headers=auth_headers).json()
        assert next(f for f in ch_staged["files"] if f["path"] == "app.py")["staged"] is True

        assert tc.post(f"/api/sessions/{sid}/changes/unstage", headers=auth_headers, json={"path": "app.py"}).status_code == 200
        assert tc.post(f"/api/sessions/{sid}/changes/discard", headers=auth_headers, json={"path": "notes.txt"}).status_code == 200
        assert not (sandbox.workspace / "notes.txt").exists()

        assert tc.post(f"/api/sessions/{sid}/changes/stage", headers=auth_headers, json={"path": "app.py"}).status_code == 200
        commit_res = tc.post(
            f"/api/sessions/{sid}/changes/commit",
            headers=auth_headers,
            json={"message": "update greet"},
        )
        assert commit_res.status_code == 200
        assert commit_res.json()["ok"] is True
        assert commit_res.json()["commit_sha"]
        hook_env_text = hook_env_dump.read_text(encoding="utf-8")
        assert "GRAVITY_WELL_TOKEN=" not in hook_env_text
        assert "OPENAI_API_KEY=" not in hook_env_text
        assert "ANTIGRAVITY_ENV_STRICT=1" in hook_env_text
        assert "GIT_TERMINAL_PROMPT=0" in hook_env_text

        # Branch diff compares against HEAD~1 when on main
        br = tc.get(f"/api/sessions/{sid}/changes?scope=branch", headers=auth_headers)
        assert br.status_code == 200
        assert any(f["path"] == "app.py" for f in br.json()["files"])

        # 4. Workspace full-text code search respects symlink containment and redacts secrets
        (sandbox.workspace / "search_me.py").write_text(
            "needle_hit = 'ghp_1234567890abcdefghijklmnop1234567890' # search_needle_alpha\n",
            encoding="utf-8",
        )
        sr = tc.get(f"/api/sessions/{sid}/search?q=search_needle_alpha", headers=auth_headers)
        assert sr.status_code == 200
        sdata = sr.json()
        paths = [it["path"] for it in sdata["items"]]
        assert "search_me.py" in paths
        assert "escape_link.txt" not in paths
        assert "ghp_1234567890" not in sr.text

        # 5. /btw non-blocking side question returns redacted answer
        btw = tc.post(
            f"/api/sessions/{sid}/btw",
            headers=auth_headers,
            json={"question": "What does greet return?"},
        )
        assert btw.status_code == 200
        assert "Side question: What does greet return?" in btw.json()["answer"]
        assert "ghp_1234567890" not in btw.text
        assert "[REDACTED]" in btw.json()["answer"]


def test_subagents_transcript_and_worktree_and_fork_fallback(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    _install_parity_agy_shim(sandbox, tmp_path)
    _init_git_repo(sandbox.workspace)

    parent_id = "11111111-2222-4333-8444-555555555555"
    child_id = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"

    # Seed conversation_summaries.db with conversation_parents + child transcript
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    conn = sqlite3.connect(db_path)
    conn.execute(
        """
        CREATE TABLE conversation_summaries (
            conversation_id TEXT PRIMARY KEY,
            title TEXT NOT NULL DEFAULT '',
            preview TEXT NOT NULL DEFAULT '',
            step_count INTEGER NOT NULL DEFAULT 0,
            last_modified_time TEXT NOT NULL DEFAULT '',
            workspace_uris TEXT NOT NULL DEFAULT '[]',
            status TEXT NOT NULL DEFAULT '',
            agent_name TEXT NOT NULL DEFAULT '',
            parent_conversation_id TEXT NOT NULL DEFAULT ''
        )
        """
    )
    conn.execute(
        "CREATE TABLE conversation_parents (conversation_id TEXT PRIMARY KEY, parent_id TEXT NOT NULL) WITHOUT ROWID"
    )
    conn.execute(
        "INSERT INTO conversation_summaries VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (parent_id, "Parent Swarm", "Run swarm", 5, "2026-11-26T20:00:00Z", json.dumps([f"file://{sandbox.workspace}"]), "idle", "", ""),
    )
    conn.execute(
        "INSERT INTO conversation_summaries VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (child_id, "Worker Alpha", "Checking files", 3, "2026-11-26T20:01:00Z", json.dumps([f"file://{sandbox.workspace}"]), "working", "researcher", parent_id),
    )
    conn.execute("INSERT INTO conversation_parents VALUES (?, ?)", (child_id, parent_id))
    conn.commit()
    conn.close()

    child_log_dir = sandbox.agy_cli_dir / "brain" / child_id / ".system_generated" / "logs"
    child_log_dir.mkdir(parents=True, exist_ok=True)
    (child_log_dir / "transcript.jsonl").write_text(
        json.dumps({"role": "assistant", "text": "Found key ghp_1234567890abcdefghijklmnop1234567890", "ts": "2026-11-26T20:01:05Z"}) + "\n",
        encoding="utf-8",
    )

    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        subs = tc.get(f"/api/sessions/{parent_id}/subagents", headers=auth_headers)
        assert subs.status_code == 200
        assert len(subs.json()["items"]) == 1
        assert subs.json()["items"][0]["conversation_id"] == child_id
        assert subs.json()["items"][0]["agent_name"] == "researcher"

        tr = tc.get(f"/api/sessions/{parent_id}/subagents/{child_id}/transcript", headers=auth_headers)
        assert tr.status_code == 200
        assert len(tr.json()["entries"]) == 1
        assert "ghp_1234567890" not in tr.text
        assert "[REDACTED]" in tr.json()["entries"][0]["text"]

        # Create session with Git worktree enabled
        wt = tc.post(
            "/api/sessions",
            headers=auth_headers,
            json={"cwd": str(sandbox.workspace), "create_worktree": True, "worktree_branch": "gw/test-branch"},
        )
        assert wt.status_code == 201
        wt_cwd = wt.json()["cwd"]
        assert ".gravity-well-worktrees" in wt_cwd
        assert Path(wt_cwd).is_dir()

        # Fork with fallback=True succeeds by creating a fresh session even when ACP lacks session/fork
        fork_fb = tc.post(
            f"/api/sessions/{wt.json()['session_id']}/fork",
            headers=auth_headers,
            json={"fallback": True},
        )
        assert fork_fb.status_code == 200
        assert fork_fb.json()["session_id"] != wt.json()["session_id"]
        assert fork_fb.json().get("fork_fallback") is True
        assert "(new session)" in fork_fb.json()["title"]


def test_skills_rules_hooks_projects_cli_settings_discover_and_credits(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    _install_parity_agy_shim(sandbox, tmp_path)

    # Seed hooks.json and project config
    (sandbox.gemini_dir / "hooks.json").write_text(
        json.dumps({"hooks": {"PreToolUse": [{"matcher": "Bash", "command": "echo ghp_1234567890abcdefghijklmnop1234567890"}]}}),
        encoding="utf-8",
    )
    proj_dir = sandbox.gemini_dir / "config" / "projects"
    proj_dir.mkdir(parents=True, exist_ok=True)
    (proj_dir / "demo.json").write_text(
        json.dumps({"id": "demo", "name": "Demo Project", "path": str(sandbox.workspace)}),
        encoding="utf-8",
    )
    (sandbox.agy_cli_dir / "settings.json").write_text(
        json.dumps({"agentMode": "auto", "trustedWorkspaces": ["/keep/me"]}),
        encoding="utf-8",
    )

    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        # Skills CRUD
        r_sk = tc.post(
            "/api/ecosystem/skills",
            headers=auth_headers,
            json={"slug": "my-skill", "description": "Helpful skill", "content": "# Steps\nDo X."},
        )
        assert r_sk.status_code == 201
        assert any(s["slug"] == "my-skill" for s in tc.get("/api/ecosystem/skills", headers=auth_headers).json()["items"])
        assert tc.delete("/api/ecosystem/skills/my-skill", headers=auth_headers).json()["deleted"] is True

        # Rules CRUD (including global GEMINI.md)
        r_ru = tc.post(
            "/api/ecosystem/rules",
            headers=auth_headers,
            json={"slug": "style", "content": "Always write clean tests."},
        )
        assert r_ru.status_code == 201
        r_glob = tc.post(
            "/api/ecosystem/rules",
            headers=auth_headers,
            json={"slug": "gemini-global", "content": "Global preferences."},
        )
        assert r_glob.status_code == 201
        rules_list = tc.get("/api/ecosystem/rules", headers=auth_headers).json()["items"]
        assert {r["slug"] for r in rules_list} >= {"gemini-global", "style"}
        assert tc.delete("/api/ecosystem/rules/gemini-global", headers=auth_headers).status_code == 400
        assert tc.delete("/api/ecosystem/rules/style", headers=auth_headers).json()["deleted"] is True

        # Hooks redacted + Projects listed
        hooks_res = tc.get("/api/ecosystem/hooks", headers=auth_headers)
        assert hooks_res.status_code == 200
        assert len(hooks_res.json()["items"]) == 1
        assert "ghp_1234567890" not in hooks_res.text
        assert "[REDACTED]" in hooks_res.json()["items"][0]["command"]

        proj_res = tc.get("/api/ecosystem/projects", headers=auth_headers)
        assert proj_res.status_code == 200
        assert proj_res.json()["items"][0]["name"] == "Demo Project"

        # CLI settings strict allowlist + atomic preservation
        cs_get = tc.get("/api/ecosystem/cli-settings", headers=auth_headers)
        assert cs_get.status_code == 200
        assert cs_get.json()["settings"]["agentMode"] == "auto"

        assert tc.patch("/api/ecosystem/cli-settings", headers=auth_headers, json={"permissions": {}}).status_code == 403
        assert tc.patch("/api/ecosystem/cli-settings", headers=auth_headers, json={"agentMode": "evil"}).status_code == 422

        cs_patch = tc.patch(
            "/api/ecosystem/cli-settings",
            headers=auth_headers,
            json={"enableTerminalSandbox": True, "verbosity": "high"},
        )
        assert cs_patch.status_code == 200
        assert cs_patch.json()["settings"]["enableTerminalSandbox"] is True
        assert cs_patch.json()["settings"]["verbosity"] == "high"
        on_disk = json.loads((sandbox.agy_cli_dir / "settings.json").read_text(encoding="utf-8"))
        assert on_disk["trustedWorkspaces"] == ["/keep/me"]

        # Plugin Discover catalog only surfaces real marketplace.json entries (no fabricated entries)
        disc_empty = tc.get("/api/ecosystem/plugins/discover", headers=auth_headers)
        assert disc_empty.status_code == 200
        assert disc_empty.json()["items"] == []

        mp_dir = sandbox.agy_cli_dir / "marketplaces" / "acme"
        mp_dir.mkdir(parents=True, exist_ok=True)
        (mp_dir / "marketplace.json").write_text(
            json.dumps(
                {
                    "name": "acme",
                    "plugins": [{"name": "demo-ext", "displayName": "Demo Ext", "description": "Real plugin"}],
                }
            ),
            encoding="utf-8",
        )
        disc = tc.get("/api/ecosystem/plugins/discover", headers=auth_headers)
        assert disc.status_code == 200
        assert [it["install_target"] for it in disc.json()["items"]] == ["demo-ext@acme"]

        # Marketplace spec `plugin@marketplace` passes validation without being treated as a local path
        inst_mp = tc.post(
            "/api/ecosystem/plugins/install",
            headers=auth_headers,
            json={"target": "demo-ext@acme"},
        )
        assert inst_mp.status_code == 200
        assert inst_mp.json()["target"] == "demo-ext@acme"

        # Observatory /credits
        cred = tc.get("/api/observatory/credits", headers=auth_headers)
        assert cred.status_code == 200
        assert cred.json()["remaining_credits"] == 420


def test_storage_directories_folder_picker_and_containment(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    # Create project folders, a hidden non-denied dir, a denied .ssh dir, and a symlink escape
    proj_a = sandbox.home / "projects" / "alpha-app"
    proj_a.mkdir(parents=True, exist_ok=True)
    (proj_a / ".git").mkdir()
    proj_b = sandbox.home / "projects" / "beta-lib"
    proj_b.mkdir(parents=True, exist_ok=True)
    hidden_ok = sandbox.home / "projects" / ".hidden-workspace"
    hidden_ok.mkdir(parents=True, exist_ok=True)
    (sandbox.home / ".ssh").mkdir(parents=True, exist_ok=True)

    outside_dir = tmp_path / "outside_root"
    outside_dir.mkdir(parents=True, exist_ok=True)
    (sandbox.home / "projects" / "escape-link").symlink_to(outside_dir)

    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        # Browse ~/projects
        r = tc.get(
            "/api/storage/directories",
            params={"path": str(sandbox.home / "projects")},
            headers=auth_headers,
        )
        assert r.status_code == 200
        data = r.json()
        by_name = {it["name"]: it for it in data["items"]}
        assert "alpha-app" in by_name
        assert by_name["alpha-app"]["is_git_repo"] is True
        assert "beta-lib" in by_name
        assert by_name["beta-lib"]["is_git_repo"] is False
        assert ".hidden-workspace" not in by_name
        assert "escape-link" not in by_name
        assert data["parent_path"] == str(sandbox.home)

        # show_hidden=true reveals non-denied dotfiles, but NEVER .ssh or .gemini at HOME
        r_hid = tc.get(
            "/api/storage/directories",
            params={"path": str(sandbox.home / "projects"), "show_hidden": "true"},
            headers=auth_headers,
        )
        assert r_hid.status_code == 200
        assert any(it["name"] == ".hidden-workspace" for it in r_hid.json()["items"])

        r_home_hid = tc.get(
            "/api/storage/directories",
            params={"path": str(sandbox.home), "show_hidden": "true"},
            headers=auth_headers,
        )
        assert r_home_hid.status_code == 200
        home_names = {it["name"] for it in r_home_hid.json()["items"]}
        assert ".ssh" not in home_names
        assert ".gemini" not in home_names

        # Outside allowed_roots and denied dirs strictly return 403
        assert tc.get("/api/storage/directories", params={"path": "/etc"}, headers=auth_headers).status_code == 403
        assert tc.get("/api/storage/directories", params={"path": str(sandbox.home / ".ssh")}, headers=auth_headers).status_code == 403


def test_group2_redaction_denied_dirs_vcs_worktree_exclude_rg_json_and_btw_guard(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
    monkeypatch,
) -> None:
    import asyncio
    import pytest
    from gravity_well_gateway.config import GatewayError, validate_workspace_dir
    from gravity_well_gateway.redaction import redact_text
    from gravity_well_gateway import vcs

    # 1. S3: Expanded secret redaction patterns
    pem = "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA1234567890\n-----END RSA PRIVATE KEY-----"
    aws_key = "AKIA" + "1234567890ABCDEF"
    stripe_key = "sk_live_" + "1234567890abcdefghij"
    slack_tok = "xoxb-" + "1234567890-abcdefghij"
    jwt_tok = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
    url_cred = "https://alice:super_secret_pw@db.example.com/app"
    yaml_line = "api_secret: plain_yaml_secret_987\n"
    blob = "\n".join([pem, aws_key, stripe_key, slack_tok, jwt_tok, url_cred, yaml_line])
    redacted = redact_text(blob)
    for leaked in ("MIIEowIBAAKCAQEA", aws_key, stripe_key, slack_tok, jwt_tok, "super_secret_pw", "plain_yaml_secret_987"):
        assert leaked not in redacted, f"Secret leaked in redacted output: {leaked}"
    assert "https://alice:[REDACTED]@db.example.com/app" in redacted
    assert "api_secret: [REDACTED]" in redacted

    # 2. S6: Expanded SENSITIVE_DOTDIR_RELPATHS blocks ~/.aws and ~/.kube
    (sandbox.home / ".aws").mkdir(parents=True, exist_ok=True)
    (sandbox.home / ".kube").mkdir(parents=True, exist_ok=True)
    cfg_base = GatewayConfig.from_env()
    for sensitive in (sandbox.home / ".aws", sandbox.home / ".kube"):
        with pytest.raises(GatewayError) as exc_info:
            validate_workspace_dir(str(sensitive), cfg_base)
        assert exc_info.value.status == 403

    # 3. S2 + B4 + B6 + S6 workspace walker
    _install_parity_agy_shim(sandbox, tmp_path)
    _init_git_repo(sandbox.workspace)

    # Plant a denied dir inside the git repo via a custom config with extra denied dir
    protected_dir = sandbox.workspace / "protected_vault"
    protected_dir.mkdir(parents=True, exist_ok=True)
    (protected_dir / "vault.env").write_text("TOP_SECRET=1\n", encoding="utf-8")

    # Dot-directory inside workspace should be skipped by @file search
    hidden_sub = sandbox.workspace / ".hidden_cache"
    hidden_sub.mkdir(parents=True, exist_ok=True)
    (hidden_sub / "cached.txt").write_text("secret_cached\n", encoding="utf-8")

    # Filename containing ':' to verify rg --json parsing (B6)
    colon_file = sandbox.workspace / "foo:bar.txt"
    colon_file.write_text("line1\ncolon_search_needle_99\n", encoding="utf-8")

    base_cfg = GatewayConfig.from_env()
    cfg_with_protected = GatewayConfig(
        home_dir=base_cfg.home_dir,
        config_dir=base_cfg.config_dir,
        env_file=base_cfg.env_file,
        gemini_dir=base_cfg.gemini_dir,
        agy_cli_dir=base_cfg.agy_cli_dir,
        agy_bin=base_cfg.agy_bin,
        default_cwd=base_cfg.default_cwd,
        allowed_roots=base_cfg.allowed_roots,
        denied_dirs=(*base_cfg.denied_dirs, os.path.realpath(str(protected_dir))),
    )
    app = create_app(config=cfg_with_protected)
    with TestClient(app) as tc:
        created = tc.post("/api/sessions", headers=auth_headers, json={"cwd": str(sandbox.workspace)})
        assert created.status_code == 201
        sid = created.json()["session_id"]

        # S2: Denied directory is excluded from GET /changes and rejected on stage/discard
        ch = tc.get(f"/api/sessions/{sid}/changes?scope=uncommitted", headers=auth_headers)
        assert ch.status_code == 200
        paths = [f["path"] for f in ch.json()["files"]]
        assert "protected_vault/vault.env" not in paths
        assert "foo:bar.txt" in paths

        assert tc.post(
            f"/api/sessions/{sid}/changes/stage",
            headers=auth_headers,
            json={"path": "protected_vault/vault.env"},
        ).status_code == 403
        assert tc.post(
            f"/api/sessions/{sid}/changes/discard",
            headers=auth_headers,
            json={"path": "protected_vault/vault.env"},
        ).status_code == 403
        assert (protected_dir / "vault.env").is_file()

        # S6: @file autocomplete skips dot-directories inside workspace
        files_res = tc.get(f"/api/sessions/{sid}/files?q=", headers=auth_headers)
        assert files_res.status_code == 200
        file_paths = [it["path"] for it in files_res.json()["items"]]
        assert not any(p.startswith(".hidden_cache") for p in file_paths)

        # B6: Code search with rg --json parses filenames containing ':' accurately
        sr = tc.get(f"/api/sessions/{sid}/search?q=colon_search_needle_99", headers=auth_headers)
        assert sr.status_code == 200
        hits = sr.json()["items"]
        assert len(hits) == 1
        assert hits[0]["path"] == "foo:bar.txt"
        assert hits[0]["line"] == 2
        assert hits[0]["column"] == 1

        # B4: Creating a worktree appends .gravity-well-worktrees/ to .git/info/exclude and keeps main repo clean of it
        wt = tc.post(
            "/api/sessions",
            headers=auth_headers,
            json={"cwd": str(sandbox.workspace), "create_worktree": True, "worktree_branch": "gw/exclude-check"},
        )
        assert wt.status_code == 201
        exclude_text = (sandbox.workspace / ".git" / "info" / "exclude").read_text(encoding="utf-8")
        assert ".gravity-well-worktrees/" in exclude_text
        ch_after_wt = tc.get(f"/api/sessions/{sid}/changes?scope=uncommitted", headers=auth_headers).json()
        assert not any(".gravity-well-worktrees" in f["path"] for f in ch_after_wt["files"])

        # S7: Concurrent /btw on the same session raises 429 too_many_requests
        vcs._BTW_ACTIVE_SESSIONS.add(sid)
        try:
            btw_busy = tc.post(
                f"/api/sessions/{sid}/btw",
                headers=auth_headers,
                json={"question": "Concurrent question"},
            )
            assert btw_busy.status_code == 429
            assert btw_busy.json()["error"]["code"] == "too_many_requests"
        finally:
            vcs._BTW_ACTIVE_SESSIONS.discard(sid)


def test_group3_pagination_past_200_and_auth_rate_limiter(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
) -> None:
    import pytest
    from gravity_well_gateway.auth import AuthManager
    from gravity_well_gateway.config import GatewayError

    # B5: Seed 215 conversations in conversation_summaries.db and verify true total + pagination past 200
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    conn = sqlite3.connect(db_path)
    conn.execute(
        """
        CREATE TABLE conversation_summaries (
            conversation_id TEXT PRIMARY KEY,
            title TEXT NOT NULL DEFAULT '',
            preview TEXT NOT NULL DEFAULT '',
            step_count INTEGER NOT NULL DEFAULT 0,
            last_modified_time TEXT NOT NULL DEFAULT '',
            workspace_uris TEXT NOT NULL DEFAULT '[]'
        )
        """
    )
    rows = [
        (
            f"conv-{i:04d}",
            f"Chat {i}",
            f"Preview {i}",
            2,
            f"2026-11-{(i % 28) + 1:02d}T12:{i % 60:02d}:00Z",
            json.dumps([f"file://{sandbox.workspace}"]),
        )
        for i in range(215)
    ]
    conn.executemany("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?, ?, ?)", rows)
    conn.commit()
    conn.close()

    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        p1 = tc.get("/api/sessions?status=all&limit=50&offset=0", headers=auth_headers)
        assert p1.status_code == 200
        d1 = p1.json()
        assert d1["total"] == 215
        assert len(d1["items"]) == 50

        p_tail = tc.get("/api/sessions?status=all&limit=50&offset=200", headers=auth_headers)
        assert p_tail.status_code == 200
        d_tail = p_tail.json()
        assert d_tail["total"] == 215
        assert len(d_tail["items"]) == 15

    # S5: Failed-auth rate limiter triggers 429 after max attempts and clears on valid token
    cfg = GatewayConfig.from_env()
    mgr = AuthManager(cfg, fail_window_seconds=60.0, fail_max_attempts=3)
    for _ in range(3):
        with pytest.raises(GatewayError) as exc_401:
            mgr.authenticate_authorization_value("Bearer wrong_token", client_key="10.0.0.5")
        assert exc_401.value.status == 401
    with pytest.raises(GatewayError) as exc_429:
        mgr.authenticate_authorization_value("Bearer wrong_token", client_key="10.0.0.5")
    assert exc_429.value.status == 429
    assert exc_429.value.code == "too_many_requests"
    # Different client IP still authenticates cleanly
    mgr.authenticate_authorization_value(
        f"Bearer {mgr.token_bytes.decode('utf-8')}",
        client_key="10.0.0.6",
    )



