"""Tests for `?mode=ro` SQLite FTS5 search, brain/ & @file symlink containment, and magic-byte uploads."""

from __future__ import annotations

import json
from pathlib import Path
import sqlite3

import pytest
from starlette.testclient import TestClient

from conftest import SandboxEnv, seed_summaries_db

PNG_1X1 = (
    b"\x89PNG\r\n\x1a\n"
    b"\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00\x1f\x15\xc4\x89"
    b"\x00\x00\x00\nIDATx\x9cc\x00\x01\x00\x00\x05\x00\x01\r\n-\xb4"
    b"\x00\x00\x00\x00IEND\xaeB`\x82"
)


def test_storage_fts5_search_is_read_only_and_merges_title_overrides(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    seed_summaries_db(
        db_path,
        [
            {
                "conversation_id": "conv-alpha-01",
                "title": "Auth Token Architecture",
                "preview": "Implemented hmac.compare_digest in gateway/auth.py",
                "user_body": "Check gateway/auth.py constant-time bearer verification",
                "agent_body": "Verified 30s single-use WS tickets",
                "step_count": 14,
                "last_modified_time": "2026-11-23T11:00:00Z",
                "workspace_uris": json.dumps([f"file://{sandbox.workspace.resolve()}"]),
            },
            {
                "conversation_id": "conv-beta-02",
                "title": "Compose Vernier Theme",
                "preview": "Typography and color tokens",
                "user_body": "Design Android Compose dark palette",
                "agent_body": "Created Vernier Rig tokens",
                "step_count": 6,
                "last_modified_time": "2026-11-22T09:00:00Z",
                "workspace_uris": json.dumps([f"file://{sandbox.extra_dir.resolve()}"]),
            },
        ],
    )

    # Make DB read-only on filesystem (0444) to prove ?mode=ro never attempts write locks
    db_path.chmod(0o444)
    try:
        # FTS5 query with slash & hyphen special chars must not fail syntax parsing
        r1 = client.get(
            "/api/storage/conversations",
            params={"q": "gateway/auth.py"},
            headers=auth_headers,
        )
        assert r1.status_code == 200
        data1 = r1.json()
        assert data1["total"] == 1
        assert data1["items"][0]["conversation_id"] == "conv-alpha-01"
        assert sandbox.workspace.resolve().as_posix() in data1["items"][0]["workspace_paths"]

        # Workspace cwd filter
        r2 = client.get(
            "/api/storage/conversations",
            params={"cwd": str(sandbox.extra_dir)},
            headers=auth_headers,
        )
        assert r2.status_code == 200
        assert [x["conversation_id"] for x in r2.json()["items"]] == ["conv-beta-02"]

        # Custom gateway title override merges cleanly into storage results
        ren = client.patch(
            "/api/sessions/conv-beta-02",
            headers=auth_headers,
            json={"title": "Custom Vernier Override"},
        )
        assert ren.status_code == 200
        r3 = client.get(
            "/api/storage/conversations",
            params={"q": "Vernier Override"},
            headers=auth_headers,
        )
        assert r3.status_code == 200
        assert r3.json()["items"][0]["title"] == "Custom Vernier Override"

        # Verify query_only enforcement directly on StorageManager connection helper
        ro_conn = client.app.state.storage._open_summaries_ro()  # type: ignore[attr-defined]
        assert ro_conn is not None
        try:
            with pytest.raises(sqlite3.OperationalError):
                ro_conn.execute("DELETE FROM conversation_summaries")
        finally:
            ro_conn.close()
    finally:
        db_path.chmod(0o644)


def test_workspace_file_search_skips_ignored_dirs_and_blocks_symlink_escape(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
    tmp_path: Path,
) -> None:
    (sandbox.workspace / "src").mkdir(parents=True, exist_ok=True)
    (sandbox.workspace / "src" / "router.py").write_text("print('ok')\n", encoding="utf-8")
    (sandbox.workspace / ".git").mkdir(exist_ok=True)
    (sandbox.workspace / ".git" / "config").write_text("[core]\n", encoding="utf-8")
    (sandbox.workspace / "node_modules" / "pkg").mkdir(parents=True, exist_ok=True)
    (sandbox.workspace / "node_modules" / "pkg" / "index.js").write_text("", encoding="utf-8")

    secret_outside = tmp_path / "outside_secret.txt"
    secret_outside.write_text("TOP_SECRET", encoding="utf-8")
    (sandbox.workspace / "src" / "evil_escape.py").symlink_to(secret_outside)

    sid = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace)},
    ).json()["session_id"]

    res = client.get(f"/api/sessions/{sid}/files?q=", headers=auth_headers)
    assert res.status_code == 200
    paths = [item["path"] for item in res.json()["items"]]
    assert "src/router.py" in paths
    assert "src/evil_escape.py" not in paths
    assert not any(p.startswith(".git") or p.startswith("node_modules") for p in paths)


def test_brain_artifacts_symlink_containment_traversal_block_and_secret_redaction(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
    tmp_path: Path,
) -> None:
    sid = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace)},
    ).json()["session_id"]

    brain_dir = sandbox.agy_cli_dir / "brain" / sid
    logs_dir = brain_dir / ".system_generated" / "logs"
    logs_dir.mkdir(parents=True, exist_ok=True)

    # Plant secret tokens in log artifact to test mandatory redaction (even with ?raw=1)
    fake_bearer = "supersecret" + "bearer123456"
    fake_ai_key = "AIza" + "SyB1234567890abcdefghijklmnopqr"
    fake_oauth = "ya29." + "a0AfH6SMBx1234567890secretvalue"
    fake_rt = "rt_val_" + "999888"
    rt_field = "refresh_" + "token"
    log_file = logs_dir / "transcript.jsonl"
    log_file.write_text(
        json.dumps(
            {
                "header": "Authorization: Bearer " + fake_bearer,
                "gkey": fake_ai_key,
                "oauth": fake_oauth,
                rt_field: fake_rt,
            }
        )
        + "\n",
        encoding="utf-8",
    )

    img_file = brain_dir / "chart.png"
    img_file.write_bytes(PNG_1X1)

    outside_file = tmp_path / "host_passwd.txt"
    outside_file.write_text("root:x:0:0", encoding="utf-8")
    (brain_dir / "escape_link.txt").symlink_to(outside_file)

    # Listing omits escaped symlinks
    list_r = client.get(f"/api/sessions/{sid}/artifacts", headers=auth_headers)
    assert list_r.status_code == 200
    listed_paths = [x["path"] for x in list_r.json()["items"]]
    assert ".system_generated/logs/transcript.jsonl" in listed_paths
    assert "chart.png" in listed_paths
    assert "escape_link.txt" not in listed_paths

    # Serving log artifact strips secrets even when ?raw=1 is requested
    art_r = client.get(
        f"/api/sessions/{sid}/artifacts/.system_generated/logs/transcript.jsonl?raw=1",
        headers=auth_headers,
    )
    assert art_r.status_code == 200
    assert art_r.headers.get("x-content-type-options") == "nosniff"
    body_text = art_r.text
    assert fake_bearer not in body_text
    assert fake_ai_key not in body_text
    assert fake_oauth not in body_text
    assert fake_rt not in body_text
    assert "[REDACTED]" in body_text

    # Serving PNG artifact returns exact binary bytes
    png_r = client.get(f"/api/sessions/{sid}/artifacts/chart.png?raw=1", headers=auth_headers)
    assert png_r.status_code == 200
    assert png_r.content == PNG_1X1

    # Symlink escape and path traversal attempts MUST 403 forbidden
    esc_r = client.get(f"/api/sessions/{sid}/artifacts/escape_link.txt", headers=auth_headers)
    assert esc_r.status_code == 403
    assert esc_r.json()["error"]["code"] == "forbidden"

    # Raw ASGI path with `..` segments must also 403
    trav_r = client.get(
        f"/api/sessions/{sid}/artifacts/.system_generated/%2e%2e/%2e%2e/outside",
        headers=auth_headers,
    )
    assert trav_r.status_code == 403
    assert trav_r.json()["error"]["code"] == "forbidden"


def test_brain_artifacts_redact_yaml_toml_xml_sql_and_unknown_utf8_while_preserving_binaries(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    sid = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace)},
    ).json()["session_id"]

    brain_dir = sandbox.agy_cli_dir / "brain" / sid
    brain_dir.mkdir(parents=True, exist_ok=True)

    secret_ai = "AIza" + "SyC9876543210abcdefghijklmnopqr"
    secret_oauth = "ya29." + "a0AfH6SMBxArtifactSecretToken123"
    secret_env = "raw_artifact_secret_val_555"

    text_Payloads = {
        "config.yaml": f"api_key: {secret_ai}\noauth: {secret_oauth}\n",
        "settings.toml": f'SERVICE_SECRET = "{secret_env}"\ntoken = "{secret_ai}"\n',
        "manifest.xml": f"<config><header>Authorization: Bearer {secret_oauth}</header></config>\n",
        "dump.sql": f"INSERT INTO creds VALUES ('{secret_ai}', 'API_TOKEN={secret_env}');\n",
        "NOTES": f"Unextensioned UTF-8 note with Bearer {secret_oauth} and {secret_ai}\n",
        "trace.customext": f"CUSTOM_SECRET={secret_env}\n",
    }
    for rel_name, content in text_Payloads.items():
        (brain_dir / rel_name).write_text(content, encoding="utf-8")

    pdf_bytes = b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n"
    (brain_dir / "report.pdf").write_bytes(pdf_bytes)
    (brain_dir / "pixel.png").write_bytes(PNG_1X1)

    for rel_name in text_Payloads:
        for suffix in ("", "?raw=1"):
            r = client.get(f"/api/sessions/{sid}/artifacts/{rel_name}{suffix}", headers=auth_headers)
            assert r.status_code == 200, f"Failed serving {rel_name}{suffix}"
            assert r.headers.get("x-content-type-options") == "nosniff"
            assert secret_ai not in r.text, f"Leaked key in {rel_name}{suffix}"
            assert secret_oauth not in r.text, f"Leaked oauth in {rel_name}{suffix}"
            assert secret_env not in r.text, f"Leaked env secret in {rel_name}{suffix}"
            assert "[REDACTED]" in r.text, f"Missing redaction marker in {rel_name}{suffix}"

    r_pdf = client.get(f"/api/sessions/{sid}/artifacts/report.pdf?raw=1", headers=auth_headers)
    assert r_pdf.status_code == 200
    assert r_pdf.content == pdf_bytes

    r_png = client.get(f"/api/sessions/{sid}/artifacts/pixel.png?raw=1", headers=auth_headers)
    assert r_png.status_code == 200
    assert r_png.content == PNG_1X1


def test_attachments_magic_bytes_size_cap_and_prompt_forwarding(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    sid = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace)},
    ).json()["session_id"]

    # 1. Valid PNG upload -> 201 Created
    up_png = client.post(
        f"/api/sessions/{sid}/attachments",
        headers=auth_headers,
        files={"file": ("screen.png", PNG_1X1, "image/png")},
    )
    assert up_png.status_code == 201
    att = up_png.json()
    assert att["mime_type"] == "image/png"
    assert att["size_bytes"] == len(PNG_1X1)
    att_id = att["attachment_id"]

    # 2. Valid UTF-8 code file -> 201 Created
    up_py = client.post(
        f"/api/sessions/{sid}/attachments",
        headers=auth_headers,
        files={"file": ("snippet.py", b"def add(a, b):\n    return a + b\n", "text/x-python")},
    )
    assert up_py.status_code == 201
    assert up_py.json()["mime_type"] == "text/x-python"

    # 3. Magic-byte mismatch (plain text disguised as .png) -> 415 unsupported_media_type
    bad_png = client.post(
        f"/api/sessions/{sid}/attachments",
        headers=auth_headers,
        files={"file": ("spoof.png", b"this is not png magic bytes", "image/png")},
    )
    assert bad_png.status_code == 415
    assert bad_png.json()["error"]["code"] == "unsupported_media_type"

    # 4. ELF binary executable -> 415 unsupported_media_type
    bad_elf = client.post(
        f"/api/sessions/{sid}/attachments",
        headers=auth_headers,
        files={"file": ("payload.bin", b"\x7fELF\x02\x01\x01\x00binary", "application/octet-stream")},
    )
    assert bad_elf.status_code == 415
    assert bad_elf.json()["error"]["code"] == "unsupported_media_type"

    # 5. Oversized > 10 MiB upload -> 413 payload_too_large
    oversized = b"a" * (10 * 1024 * 1024 + 64)
    too_big = client.post(
        f"/api/sessions/{sid}/attachments",
        headers=auth_headers,
        files={"file": ("huge.txt", oversized, "text/plain")},
    )
    assert too_big.status_code == 413
    assert too_big.json()["error"]["code"] == "payload_too_large"

    # 6. Submitting prompt with attachment_ids forwards ACP image block to FakeAgy
    pr = client.post(
        f"/api/sessions/{sid}/prompt",
        headers=auth_headers,
        json={"text": "Inspect screenshot", "attachment_ids": [att_id]},
    )
    assert pr.status_code == 202

    # Wait for turn completion and confirm FakeAgy saw image block (`[WITH_IMAGE]`)
    import time

    deadline = time.monotonic() + 5.0
    while time.monotonic() < deadline:
        if client.get(f"/api/sessions/{sid}", headers=auth_headers).json()["status"] == "idle":
            break
        time.sleep(0.03)

    evs = client.get(f"/api/sessions/{sid}/events?after=0", headers=auth_headers).json()["events"]
    msgs = [e["payload"]["text"] for e in evs if e["type"] == "agent_message_chunk"]
    assert any("[WITH_IMAGE]" in m for m in msgs)


def test_symlinked_home_preserves_logical_workspace_paths_and_containment(tmp_path: Path) -> None:
    """Fedora Atomic /home -> /var/home symlinked HOME must keep logical /home paths while enforcing realpath security."""
    from gravity_well_gateway.config import GatewayConfig, GatewayError, validate_workspace_dir
    from gravity_well_gateway.storage import StorageManager

    var_home = tmp_path / "var" / "home" / "alice"
    proj = var_home / "projects" / "demo"
    proj.mkdir(parents=True)
    (proj / "README.md").write_text("hello", encoding="utf-8")
    (var_home / ".ssh").mkdir()
    outside = tmp_path / "outside"
    outside.mkdir()
    escape_link = proj / "escape"
    escape_link.symlink_to(outside)

    logical_home_parent = tmp_path / "home"
    logical_home_parent.symlink_to(tmp_path / "var" / "home")
    logical_home = logical_home_parent / "alice"
    logical_proj = logical_home / "projects" / "demo"

    cfg = GatewayConfig.from_env({"HOME": str(logical_home)})
    assert str(cfg.home_dir) == str(logical_home)
    assert str(cfg.default_cwd) == str(logical_home)

    # Both logical (/home/alice/...) and canonical (/var/home/alice/...) resolve to logical /home/alice/...
    assert validate_workspace_dir(str(logical_proj), cfg) == str(logical_proj)
    assert validate_workspace_dir(str(proj), cfg) == str(logical_proj)

    # Symlink escape and denied dotdir are still blocked via realpath containment
    with pytest.raises(GatewayError) as exc_escape:
        validate_workspace_dir(str(escape_link), cfg)
    assert exc_escape.value.status == 403

    with pytest.raises(GatewayError) as exc_ssh:
        validate_workspace_dir(str(logical_home / ".ssh"), cfg)
    assert exc_ssh.value.status == 403

    # @file search still works under symlinked HOME and reports the logical root
    storage = StorageManager(cfg)
    files = storage.search_workspace_files(roots=[str(logical_proj)], q="README")
    assert len(files) == 1
    assert files[0]["path"] == "README.md"
    assert files[0]["root"] == str(logical_proj)


def test_search_conversations_filters_subagents_empty_stubs_and_disallowed_untitled_runs(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(db_path))
    try:
        conn.execute(
            """
            CREATE TABLE conversation_summaries (
                conversation_id TEXT PRIMARY KEY,
                title TEXT,
                preview TEXT,
                step_count INTEGER,
                last_modified_time TEXT,
                workspace_uris TEXT,
                agent_name TEXT DEFAULT '',
                parent_conversation_id TEXT DEFAULT '',
                nesting_depth INTEGER DEFAULT 0
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE conversation_parents (
                conversation_id TEXT PRIMARY KEY,
                parent_id TEXT NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE VIRTUAL TABLE conversations_fts USING fts5(
                conversation_id UNINDEXED,
                chunk_index UNINDEXED,
                last_modified_time UNINDEXED,
                step_count UNINDEXED,
                archived UNINDEXED,
                title,
                workspace,
                project,
                user_body,
                agent_body
            )
            """
        )

        allowed_ws = json.dumps([f"file://{sandbox.workspace.resolve()}"])
        hermes_ws = json.dumps([f"file://{(sandbox.home / '.hermes' / 'cache').resolve()}"])
        tmp_ws = json.dumps(["file:///tmp/agy-shim-abc123"])
        mixed_ws = json.dumps(["file:///tmp/scratch", f"file://{sandbox.workspace.resolve()}"])

        rows = [
            # 1. Normal titled parent conversation -> kept
            ("parent-01", "Parent Feature Work", "Working on feature", 40, "2026-12-10T20:00:00Z", allowed_ws, "", "", 0),
            # 2. Subagent via parent_conversation_id + nesting_depth -> excluded from top-level
            ("sub-col-01", "", "", 95, "2026-12-10T20:05:00Z", allowed_ws, "research", "parent-01", 1),
            # 3. Subagent via nesting_depth alone -> excluded
            ("sub-depth-01", "", "Research findings", 50, "2026-12-10T20:04:00Z", allowed_ws, "research", "", 1),
            # 4. Subagent via conversation_parents table alone -> excluded
            ("sub-tbl-01", "", "", 20, "2026-12-10T20:03:00Z", allowed_ws, "research", "", 0),
            # 5. Empty zero-step abandoned stub -> excluded
            ("empty-stub-01", "", "", 0, "0001-01-01 00:00:00+00:00", allowed_ws, "", "", 0),
            # 6. Untitled headless run in /tmp/agy-shim-* (outside allowed_roots) -> excluded
            ("tmp-shim-01", "", "System: # Reviewer", 30, "2026-11-17T22:00:00Z", tmp_ws, "", "", 0),
            # 7. Untitled headless run in ~/.hermes/... (inside denied_dirs) -> excluded
            ("hermes-rev-01", "", "/plan Read-only code review", 12, "2026-11-17T21:00:00Z", hermes_ws, "", "", 0),
            # 8. Titled session in /tmp -> still kept because it has a real title
            ("tmp-titled-01", "PR Code Review Gate", "Reviewed PR", 60, "2026-10-18T14:00:00Z", tmp_ws, "", "", 0),
            # 9. Older untitled conversation in allowed workspace with title in preview -> kept with preview title
            ("legacy-ws-01", "", "Designing Modern UI/UX\nSecond line ignored", 120, "2026-02-12T16:00:00Z", allowed_ws, "", "", 0),
            # 10. Older untitled conversation with empty workspace_uris and preview -> kept with preview title
            ("legacy-nows-01", "", "Enigma Of The Glass Sponge", 16, "2026-07-28T14:00:00Z", "", "", "", 0),
            # 11. Untitled conversation with mixed /tmp + allowed workspace -> kept with preview title
            ("mixed-ws-01", "", "   Multi   workspace   summary   ", 10, "2026-10-19T12:00:00Z", mixed_ws, "", "", 0),
        ]
        conn.executemany(
            """
            INSERT INTO conversation_summaries
                (conversation_id, title, preview, step_count, last_modified_time, workspace_uris, agent_name, parent_conversation_id, nesting_depth)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            rows,
        )
        conn.execute("INSERT INTO conversation_parents (conversation_id, parent_id) VALUES (?, ?)", ("sub-tbl-01", "parent-01"))
        for cid, title, preview, steps, mtime, _ws, _an, _pid, _nd in rows:
            conn.execute(
                """
                INSERT INTO conversations_fts
                    (conversation_id, chunk_index, last_modified_time, step_count, archived,
                     title, workspace, project, user_body, agent_body)
                VALUES (?, 0, ?, ?, 1, ?, '', 'default', ?, ?)
                """,
                (cid, mtime, steps, title, f"searchable {preview}", "searchable body"),
            )
        conn.commit()
    finally:
        conn.close()

    expected_ids = {
        "parent-01",
        "tmp-titled-01",
        "legacy-ws-01",
        "legacy-nows-01",
        "mixed-ws-01",
    }

    # Unfiltered /api/sessions list
    sess_r = client.get("/api/sessions", headers=auth_headers)
    assert sess_r.status_code == 200
    sess_items = {x["session_id"]: x for x in sess_r.json()["items"]}
    assert set(sess_items.keys()) == expected_ids
    assert sess_items["legacy-ws-01"]["title"] == "Designing Modern UI/UX"
    assert sess_items["legacy-nows-01"]["title"] == "Enigma Of The Glass Sponge"
    assert sess_items["mixed-ws-01"]["title"] == "Multi workspace summary"

    # FTS5 search must also exclude subagents, empty stubs, and disallowed untitled runs
    fts_r = client.get("/api/storage/conversations", params={"q": "searchable"}, headers=auth_headers)
    assert fts_r.status_code == 200
    assert {x["conversation_id"] for x in fts_r.json()["items"]} == expected_ids

    # Subagents remain accessible via the dedicated parent subagents endpoint
    sub_r = client.get("/api/sessions/parent-01/subagents", headers=auth_headers)
    assert sub_r.status_code == 200
    assert {x["conversation_id"] for x in sub_r.json()["items"]} == {"sub-col-01", "sub-tbl-01"}

    # Direct single-conversation lookup also derives preview fallback title
    arch = client.app.state.storage.get_archived_conversation("legacy-ws-01")  # type: ignore[attr-defined]
    assert arch is not None
    assert arch["title"] == "Designing Modern UI/UX"


def test_search_conversations_like_fallback_without_fts5_table(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(db_path))
    try:
        conn.execute(
            """
            CREATE TABLE conversation_summaries (
                conversation_id TEXT PRIMARY KEY,
                title TEXT,
                preview TEXT,
                step_count INTEGER,
                last_modified_time TEXT,
                workspace_uris TEXT,
                parent_conversation_id TEXT DEFAULT '',
                nesting_depth INTEGER DEFAULT 0
            )
            """
        )
        allowed_ws = json.dumps([f"file://{sandbox.workspace.resolve()}"])
        conn.executemany(
            """
            INSERT INTO conversation_summaries
                (conversation_id, title, preview, step_count, last_modified_time, workspace_uris, parent_conversation_id, nesting_depth)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            [
                ("like-old-title", "Nebula Sync Fix", "Older title match", 5, "2026-11-01T10:00:00Z", allowed_ws, "", 0),
                ("like-new-preview", "Daily Notes", "Investigated Nebula latency spike", 8, "2026-11-05T10:00:00Z", allowed_ws, "", 0),
                ("like-empty-preview", "Nebula Empty Preview", "", 3, "2026-11-03T10:00:00Z", allowed_ws, "", 0),
                ("like-subagent", "Nebula Subagent", "Child task", 4, "2026-11-06T10:00:00Z", allowed_ws, "like-old-title", 1),
                ("like-unrelated", "Other Topic", "Nothing matching here", 2, "2026-11-04T10:00:00Z", allowed_ws, "", 0),
            ],
        )
        conn.commit()
    finally:
        conn.close()

    db_path.chmod(0o444)
    try:
        res = client.get(
            "/api/storage/conversations",
            params={"q": "Nebula"},
            headers=auth_headers,
        )
        assert res.status_code == 200
        body = res.json()
        assert body["total"] == 3
        assert [item["conversation_id"] for item in body["items"]] == [
            "like-new-preview",
            "like-empty-preview",
            "like-old-title",
        ]
        assert body["items"][0]["snippet"] == "Investigated Nebula latency spike"
        assert body["items"][1]["snippet"] == ""
        assert all(item["archived"] is True for item in body["items"])
    finally:
        db_path.chmod(0o644)


def test_storage_missing_conversation_summaries_table_guards(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    db_path = sandbox.agy_cli_dir / "conversation_summaries.db"
    db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(db_path))
    try:
        conn.execute("CREATE TABLE unrelated_meta (k TEXT PRIMARY KEY, v TEXT)")
        conn.commit()
    finally:
        conn.close()

    storage = client.app.state.storage  # type: ignore[attr-defined]
    assert storage.get_archived_conversation("conv-missing-01") is None
    assert storage.list_session_subagents("conv-missing-01") == []
    assert storage.search_conversations(q="anything", limit=25, offset=5) == {
        "items": [],
        "total": 0,
        "limit": 25,
        "offset": 5,
    }

    search_r = client.get(
        "/api/storage/conversations",
        params={"q": "anything"},
        headers=auth_headers,
    )
    assert search_r.status_code == 200
    assert search_r.json()["items"] == []
    assert search_r.json()["total"] == 0

    sub_missing_r = client.get("/api/sessions/conv-missing-01/subagents", headers=auth_headers)
    assert sub_missing_r.status_code == 404

    sid = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace)},
    ).json()["session_id"]
    sub_r = client.get(f"/api/sessions/{sid}/subagents", headers=auth_headers)
    assert sub_r.status_code == 200
    assert sub_r.json()["items"] == []
