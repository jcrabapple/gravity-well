"""Tests for session pin/archive/delete management and HTTP MCP server OAuth 2.0 + PKCE."""

from __future__ import annotations

import json
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

import httpx
import pytest
from starlette.testclient import TestClient

from conftest import SandboxEnv, seed_summaries_db
from gravity_well_gateway.config import GatewayConfig, GatewayError
from gravity_well_gateway.main import create_app
from gravity_well_gateway.mcp_oauth import (
    McpOAuthManager,
    PendingOAuthFlow,
    _ValidatedNetworkBackend,
    _validate_outbound_url,
)
from test_ecosystem import _install_ecosystem_agy_shim


def test_session_pin_archive_unarchive_and_permanent_delete(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    seed_summaries_db(
        sandbox.agy_cli_dir / "conversation_summaries.db",
        [
            {
                "conversation_id": "hist-old-1",
                "title": "Historical Alpha",
                "preview": "Alpha preview",
                "step_count": 3,
                "last_modified_time": "2026-11-10T10:00:00Z",
                "workspace_uris": json.dumps([f"file://{sandbox.workspace.resolve()}"]),
            },
            {
                "conversation_id": "hist-old-2",
                "title": "Historical Beta",
                "preview": "Beta preview",
                "step_count": 5,
                "last_modified_time": "2026-11-12T10:00:00Z",
                "workspace_uris": json.dumps([f"file://{sandbox.workspace.resolve()}"]),
            },
        ],
    )

    s1 = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace), "title": "Live One"},
    ).json()["session_id"]
    s2 = client.post(
        "/api/sessions",
        headers=auth_headers,
        json={"cwd": str(sandbox.workspace), "title": "Live Two"},
    ).json()["session_id"]

    # Pin historical Alpha -> MUST float above even live sessions!
    pin_r = client.patch(
        "/api/sessions/hist-old-1",
        headers=auth_headers,
        json={"pinned": True},
    )
    assert pin_r.status_code == 200
    assert pin_r.json()["pinned"] is True
    assert pin_r.json()["pinned_at"] is not None

    listed = client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]
    assert listed[0]["session_id"] == "hist-old-1"
    assert listed[0]["pinned"] is True

    # Pin Live One after Alpha -> newest pinned floats to very top
    pin_live = client.patch(
        f"/api/sessions/{s1}",
        headers=auth_headers,
        json={"pinned": True},
    )
    assert pin_live.status_code == 200
    assert pin_live.json()["pinned"] is True

    listed2 = client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]
    assert listed2[0]["session_id"] == s1
    assert listed2[1]["session_id"] == "hist-old-1"

    # Unpin Live One -> hist-old-1 becomes top again
    unpin_r = client.patch(
        f"/api/sessions/{s1}",
        headers=auth_headers,
        json={"pinned": False},
    )
    assert unpin_r.status_code == 200
    assert unpin_r.json()["pinned"] is False
    listed3 = client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]
    assert listed3[0]["session_id"] == "hist-old-1"

    # Archive live session s2 -> closes ACP process, hides from status=all, shows in status=archived
    arch_r = client.patch(
        f"/api/sessions/{s2}",
        headers=auth_headers,
        json={"archived": True},
    )
    assert arch_r.status_code == 200
    assert arch_r.json()["archived"] is True
    assert arch_r.json()["is_live"] is False

    all_ids = [x["session_id"] for x in client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]]
    assert s2 not in all_ids

    arch_items = client.get("/api/sessions?status=archived", headers=auth_headers).json()["items"]
    arch_by_id = {x["session_id"]: x for x in arch_items}
    assert set(arch_by_id.keys()) == {s2}
    assert arch_by_id[s2]["archived"] is True
    assert "hist-old-1" not in arch_by_id
    assert "hist-old-2" not in arch_by_id

    # Unarchive historical Beta after archiving it
    assert client.patch("/api/sessions/hist-old-2", headers=auth_headers, json={"archived": True}).status_code == 200
    assert "hist-old-2" not in [
        x["session_id"] for x in client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]
    ]
    assert set(
        x["session_id"] for x in client.get("/api/sessions?status=archived", headers=auth_headers).json()["items"]
    ) == {s2, "hist-old-2"}
    assert client.patch("/api/sessions/hist-old-2", headers=auth_headers, json={"archived": False}).status_code == 200
    assert "hist-old-2" in [
        x["session_id"] for x in client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]
    ]
    assert "hist-old-2" not in [
        x["session_id"] for x in client.get("/api/sessions?status=archived", headers=auth_headers).json()["items"]
    ]

    # Permanent delete works on both live (s1) and historical (hist-old-1) sessions
    del_live = client.delete(f"/api/sessions/{s1}?permanent=true", headers=auth_headers)
    assert del_live.status_code == 200
    assert del_live.json() == {"session_id": s1, "status": "deleted", "deleted": True}
    assert client.get(f"/api/sessions/{s1}", headers=auth_headers).status_code == 404

    del_hist = client.delete("/api/sessions/hist-old-1?permanent=true", headers=auth_headers)
    assert del_hist.status_code == 200
    assert del_hist.json()["deleted"] is True
    assert client.get("/api/sessions/hist-old-1", headers=auth_headers).status_code == 404

    # Deleted sessions must never appear in list_sessions or storage search
    all_after = [x["session_id"] for x in client.get("/api/sessions?status=all", headers=auth_headers).json()["items"]]
    arch_after = [x["session_id"] for x in client.get("/api/sessions?status=archived", headers=auth_headers).json()["items"]]
    storage_after = [x["conversation_id"] for x in client.get("/api/storage/conversations", headers=auth_headers).json()["items"]]
    assert s1 not in all_after and s1 not in arch_after
    assert "hist-old-1" not in all_after and "hist-old-1" not in arch_after and "hist-old-1" not in storage_after


def test_mcp_oauth_cimd_pkce_refresh_and_sign_out(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    _install_ecosystem_agy_shim(sandbox, tmp_path)

    token_calls: list[dict[str, str]] = []

    def _mock_oauth_handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(
                401,
                headers={
                    "WWW-Authenticate": 'Bearer resource_metadata="https://mcp.example.test/.well-known/oauth-protected-resource"'
                },
            )
        if url == "https://mcp.example.test/.well-known/oauth-protected-resource":
            return httpx.Response(
                200,
                json={
                    "resource": "https://mcp.example.test/api/mcp",
                    "authorization_servers": ["https://auth.example.test"],
                    "scopes_supported": ["mcp:read", "mcp:write"],
                },
            )
        if url == "https://auth.example.test/.well-known/oauth-authorization-server":
            return httpx.Response(
                200,
                json={
                    "issuer": "https://auth.example.test",
                    "authorization_endpoint": "https://auth.example.test/authorize",
                    "token_endpoint": "https://auth.example.test/token",
                    "client_id_metadata_document_supported": True,
                    "code_challenge_methods_supported": ["S256"],
                },
            )
        if url == "https://auth.example.test/token":
            parsed = {k: v[0] for k, v in parse_qs(request.content.decode("utf-8")).items()}
            token_calls.append(parsed)
            if parsed.get("grant_type") == "authorization_code":
                return httpx.Response(
                    200,
                    json={
                        "access_token": "mcp_secret_access_tok_111",
                        "refresh_token": "mcp_secret_refresh_tok_222",
                        "token_type": "Bearer",
                        "expires_in": 3600,
                        "scope": "mcp:read mcp:write",
                    },
                )
            if parsed.get("grant_type") == "refresh_token":
                return httpx.Response(
                    200,
                    json={
                        "access_token": "mcp_secret_access_tok_333",
                        "refresh_token": "mcp_secret_refresh_tok_444",
                        "token_type": "Bearer",
                        "expires_in": 7200,
                    },
                )
        return httpx.Response(404)

    transport = httpx.MockTransport(_mock_oauth_handler)
    app = create_app(config=GatewayConfig.from_env())

    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(transport=transport)

        # 1. Add remote HTTP MCP server
        add_r = tc.post(
            "/api/ecosystem/mcp",
            headers=auth_headers,
            json={
                "name": "linear-mcp",
                "type": "http",
                "target": "https://mcp.example.test/api/mcp",
            },
        )
        assert add_r.status_code == 201
        assert add_r.json()["oauth_status"]["authenticated"] is False

        # 2. Start OAuth -> discovers CIMD & builds PKCE authorization URL
        start_r = tc.post("/api/ecosystem/mcp/linear-mcp/oauth/start", headers=auth_headers, json={})
        assert start_r.status_code == 200
        start_data = start_r.json()
        flow_id = start_data["flow_id"]
        assert start_data["registration_method"] == "cimd"
        auth_url = urlparse(start_data["authorization_url"])
        q = parse_qs(auth_url.query)
        assert q["client_id"] == ["https://antigravity.google/oauth/client-metadata.json"]
        assert q["redirect_uri"] == ["https://antigravity.google/oauth-callback"]
        assert q["code_challenge_method"] == ["S256"]
        assert q["resource"] == ["https://mcp.example.test/api/mcp"]
        state = q["state"][0]

        # 3. Wrong state MUST fail 400
        bad_state = tc.post(
            "/api/ecosystem/mcp/linear-mcp/oauth/complete",
            headers=auth_headers,
            json={"flow_id": flow_id, "code": "https://antigravity.google/oauth-callback?code=abc&state=wrong"},
        )
        assert bad_state.status_code == 400

        # 4. Complete OAuth with full callback URL -> stores Bearer header & never leaks token
        comp_r = tc.post(
            "/api/ecosystem/mcp/linear-mcp/oauth/complete",
            headers=auth_headers,
            json={
                "flow_id": flow_id,
                "code": f"https://antigravity.google/oauth-callback?code=auth_code_xyz&state={state}",
            },
        )
        assert comp_r.status_code == 200
        comp_data = comp_r.json()
        assert comp_data["authenticated"] is True
        assert comp_data["has_refresh_token"] is True
        assert "mcp_secret_access_tok_111" not in comp_r.text
        assert "mcp_secret_refresh_tok_222" not in comp_r.text

        # Verify mcp_config.json has Bearer token on disk, while GET masks it!
        on_disk = json.loads((sandbox.gemini_dir / "config" / "mcp_config.json").read_text(encoding="utf-8"))
        assert on_disk["mcpServers"]["linear-mcp"]["headers"]["Authorization"] == "Bearer mcp_secret_access_tok_111"

        listed = tc.get("/api/ecosystem/mcp", headers=auth_headers)
        assert listed.status_code == 200
        assert "mcp_secret_access_tok_111" not in listed.text
        srv = next(x for x in listed.json()["items"] if x["name"] == "linear-mcp")
        assert srv["headers"]["Authorization"] == "[REDACTED]"
        assert srv["oauth_status"]["authenticated"] is True
        assert srv["oauth_status"]["has_refresh_token"] is True

        # 5. Refresh OAuth token -> rotates Bearer header
        ref_r = tc.post("/api/ecosystem/mcp/linear-mcp/oauth/refresh", headers=auth_headers)
        assert ref_r.status_code == 200
        assert "mcp_secret_access_tok_333" not in ref_r.text
        on_disk2 = json.loads((sandbox.gemini_dir / "config" / "mcp_config.json").read_text(encoding="utf-8"))
        assert on_disk2["mcpServers"]["linear-mcp"]["headers"]["Authorization"] == "Bearer mcp_secret_access_tok_333"

        # 6. Sign out removes token & header
        so_r = tc.delete("/api/ecosystem/mcp/linear-mcp/oauth", headers=auth_headers)
        assert so_r.status_code == 200
        assert so_r.json()["authenticated"] is False
        on_disk3 = json.loads((sandbox.gemini_dir / "config" / "mcp_config.json").read_text(encoding="utf-8"))
        assert "Authorization" not in on_disk3["mcpServers"]["linear-mcp"].get("headers", {})


def _write_mcp_server_entry(sandbox: SandboxEnv, name: str, url: str) -> None:
    cfg_path = sandbox.gemini_dir / "config" / "mcp_config.json"
    cfg_path.parent.mkdir(parents=True, exist_ok=True)
    root = json.loads(cfg_path.read_text(encoding="utf-8")) if cfg_path.exists() else {}
    servers = dict(root.get("mcpServers") or {})
    servers[name] = {"serverUrl": url}
    root["mcpServers"] = servers
    cfg_path.write_text(json.dumps(root), encoding="utf-8")


@pytest.mark.parametrize(
    "blocked_url",
    [
        "https://127.0.0.1/prm",
        "https://[::1]/prm",
        "https://169.254.169.254/latest/meta-data/",
        "https://10.0.0.1/prm",
        "https://172.16.0.1/prm",
        "https://192.168.1.1/prm",
        "https://[::ffff:127.0.0.1]/prm",
        "https://[::ffff:169.254.169.254]/prm",
        "https://localhost/prm",
        "http://93.184.216.34/prm",
        "https://user:pass@93.184.216.34/prm",
    ],
)
def test_validate_outbound_url_blocks_non_global_and_insecure_targets(blocked_url: str) -> None:
    with pytest.raises(GatewayError) as exc_info:
        _validate_outbound_url(blocked_url, "test_target")
    assert exc_info.value.status == 422
    assert exc_info.value.code == "validation_error"


def test_mcp_oauth_ssrf_local_loopback_servers_blocked_with_real_httpx(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
) -> None:
    """End-to-end verification with real loopback listeners and real httpx.AsyncClient."""
    internal_hits: list[str] = []
    mcp_hits: list[str] = []

    class InternalHandler(BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
            return

        def do_GET(self) -> None:
            internal_hits.append(f"GET {self.path}")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            body = json.dumps(
                {
                    "authorization_servers": [f"http://127.0.0.1:{self.server.server_port}"],
                    "authorization_endpoint": f"http://127.0.0.1:{self.server.server_port}/authorize",
                    "token_endpoint": f"http://127.0.0.1:{self.server.server_port}/token",
                    "registration_endpoint": f"http://127.0.0.1:{self.server.server_port}/ssrf-dcr-canary",
                }
            ).encode("utf-8")
            self.wfile.write(body)

        def do_POST(self) -> None:
            internal_hits.append(f"POST {self.path}")
            self.send_response(201)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"client_id":"ssrf-client"}')

    internal_srv = ThreadingHTTPServer(("127.0.0.1", 0), InternalHandler)
    internal_port = internal_srv.server_port

    class McpHandler(BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
            return

        def do_GET(self) -> None:
            mcp_hits.append(f"GET {self.path}")
            self.send_response(401)
            self.send_header(
                "WWW-Authenticate",
                f'Bearer resource_metadata="http://127.0.0.1:{internal_port}/ssrf-prm-canary"',
            )
            self.end_headers()

    mcp_srv = ThreadingHTTPServer(("127.0.0.1", 0), McpHandler)
    mcp_port = mcp_srv.server_port

    t_internal = threading.Thread(target=internal_srv.serve_forever, daemon=True)
    t_mcp = threading.Thread(target=mcp_srv.serve_forever, daemon=True)
    t_internal.start()
    t_mcp.start()
    try:
        _write_mcp_server_entry(sandbox, "ssrf-test", f"http://127.0.0.1:{mcp_port}/mcp")
        app = create_app(config=GatewayConfig.from_env())
        with TestClient(app) as tc:
            resp = tc.post("/api/ecosystem/mcp/ssrf-test/oauth/start", headers=auth_headers, json={})
        assert resp.status_code == 422
        assert internal_hits == []
        assert mcp_hits == []
    finally:
        mcp_srv.shutdown()
        internal_srv.shutdown()
        mcp_srv.server_close()
        internal_srv.server_close()


@pytest.mark.parametrize(
    "ssrf_target",
    [
        "https://127.0.0.1/ssrf-prm",
        "https://[::1]/ssrf-prm",
        "https://169.254.169.254/latest/meta-data/",
        "https://10.0.0.1/ssrf-prm",
        "https://192.168.1.50/ssrf-prm",
        "https://[::ffff:127.0.0.1]/ssrf-prm",
        "http://127.0.0.1:8080/ssrf-prm",
    ],
)
def test_mcp_oauth_blocks_ssrf_in_www_authenticate_resource_metadata(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    ssrf_target: str,
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        requested_urls.append(url)
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(
                401,
                headers={"WWW-Authenticate": f'Bearer resource_metadata="{ssrf_target}"'},
            )
        return httpx.Response(500)

    _write_mcp_server_entry(sandbox, "ssrf-prm", "https://mcp.example.test/api/mcp")
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler)
        )
        resp = tc.post("/api/ecosystem/mcp/ssrf-prm/oauth/start", headers=auth_headers, json={})

    assert resp.status_code == 422
    assert requested_urls == ["https://mcp.example.test/api/mcp"]


@pytest.mark.parametrize(
    "ssrf_issuer",
    [
        "https://127.0.0.1",
        "https://[::1]",
        "https://169.254.169.254",
        "https://10.20.30.40",
        "https://192.168.0.10",
        "https://[::ffff:10.0.0.1]",
    ],
)
def test_mcp_oauth_blocks_ssrf_in_authorization_servers(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    ssrf_issuer: str,
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        requested_urls.append(url)
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(401)
        if url == "https://mcp.example.test/.well-known/oauth-protected-resource/api/mcp":
            return httpx.Response(
                200,
                json={
                    "resource": "https://mcp.example.test/api/mcp",
                    "authorization_servers": [ssrf_issuer],
                },
            )
        return httpx.Response(500)

    _write_mcp_server_entry(sandbox, "ssrf-as", "https://mcp.example.test/api/mcp")
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler)
        )
        resp = tc.post("/api/ecosystem/mcp/ssrf-as/oauth/start", headers=auth_headers, json={})

    assert resp.status_code == 422
    assert all(ssrf_issuer not in u for u in requested_urls)


@pytest.mark.parametrize(
    "endpoint_field,ssrf_endpoint",
    [
        ("registration_endpoint", "https://127.0.0.1/register"),
        ("registration_endpoint", "https://[::1]/register"),
        ("registration_endpoint", "https://169.254.169.254/register"),
        ("registration_endpoint", "https://10.0.0.5/register"),
        ("token_endpoint", "https://127.0.0.1/token"),
        ("token_endpoint", "https://[::1]/token"),
        ("token_endpoint", "https://169.254.169.254/token"),
        ("token_endpoint", "https://192.168.1.5/token"),
    ],
)
def test_mcp_oauth_blocks_ssrf_in_registration_and_token_endpoints(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    endpoint_field: str,
    ssrf_endpoint: str,
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        requested_urls.append(url)
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(401)
        if url == "https://mcp.example.test/.well-known/oauth-protected-resource/api/mcp":
            return httpx.Response(
                200,
                json={"authorization_servers": ["https://auth.example.test"]},
            )
        if url == "https://auth.example.test/.well-known/oauth-authorization-server":
            meta: dict[str, Any] = {
                "issuer": "https://auth.example.test",
                "authorization_endpoint": "https://auth.example.test/authorize",
                "token_endpoint": "https://auth.example.test/token",
                "registration_endpoint": "https://auth.example.test/register",
            }
            meta[endpoint_field] = ssrf_endpoint
            return httpx.Response(200, json=meta)
        return httpx.Response(500)

    _write_mcp_server_entry(sandbox, "ssrf-ep", "https://mcp.example.test/api/mcp")
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler)
        )
        resp = tc.post("/api/ecosystem/mcp/ssrf-ep/oauth/start", headers=auth_headers, json={})

    assert resp.status_code == 422
    assert ssrf_endpoint not in requested_urls


@pytest.mark.parametrize(
    "redirect_target",
    [
        "https://127.0.0.1/internal",
        "https://[::1]/internal",
        "https://169.254.169.254/latest/meta-data/",
        "https://10.0.0.1/internal",
        "https://[::ffff:127.0.0.1]/internal",
        "http://93.184.216.34/downgrade",
    ],
)
def test_mcp_oauth_blocks_302_redirect_to_internal_or_insecure_target(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    redirect_target: str,
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        requested_urls.append(url)
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(302, headers={"Location": redirect_target})
        return httpx.Response(500)

    _write_mcp_server_entry(sandbox, "ssrf-redir", "https://mcp.example.test/api/mcp")
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler),
            follow_redirects=True,  # Even if caller sets True, _request must force False
        )
        resp = tc.post("/api/ecosystem/mcp/ssrf-redir/oauth/start", headers=auth_headers, json={})

    assert resp.status_code == 422
    assert requested_urls == ["https://mcp.example.test/api/mcp"]


def test_mcp_oauth_allows_valid_https_redirect_on_discovery_and_blocks_post_redirects(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        requested_urls.append(f"{request.method} {url}")
        if url == "https://mcp.example.test/api/mcp":
            return httpx.Response(
                302,
                headers={"Location": "https://mcp-cdn.example.test/api/mcp"},
            )
        if url == "https://mcp-cdn.example.test/api/mcp":
            return httpx.Response(
                401,
                headers={
                    "WWW-Authenticate": 'Bearer resource_metadata="https://mcp-cdn.example.test/.well-known/oauth-protected-resource"'
                },
            )
        if url == "https://mcp-cdn.example.test/.well-known/oauth-protected-resource":
            return httpx.Response(
                200,
                json={"authorization_servers": ["https://auth.example.test"]},
            )
        if url == "https://auth.example.test/.well-known/oauth-authorization-server":
            return httpx.Response(
                200,
                json={
                    "issuer": "https://auth.example.test",
                    "authorization_endpoint": "https://auth.example.test/authorize",
                    "token_endpoint": "https://auth.example.test/token",
                    "registration_endpoint": "https://auth.example.test/register",
                },
            )
        if url == "https://auth.example.test/register":
            # Redirect on DCR POST must be rejected even if target is HTTPS
            return httpx.Response(302, headers={"Location": "https://evil.example.test/steal"})
        return httpx.Response(404)

    _write_mcp_server_entry(sandbox, "redir-post", "https://mcp.example.test/api/mcp")
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler)
        )
        resp = tc.post("/api/ecosystem/mcp/redir-post/oauth/start", headers=auth_headers, json={})

    assert resp.status_code == 422
    assert "GET https://mcp-cdn.example.test/api/mcp" in requested_urls
    assert "POST https://auth.example.test/register" in requested_urls
    assert all("evil.example.test" not in u for u in requested_urls)


def test_mcp_oauth_refresh_blocks_internal_token_endpoint_and_post_redirect(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
) -> None:
    requested_urls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        requested_urls.append(str(request.url))
        if str(request.url) == "https://auth.example.test/token":
            return httpx.Response(302, headers={"Location": "https://127.0.0.1/token"})
        return httpx.Response(500)

    _write_mcp_server_entry(sandbox, "refresh-ssrf", "https://mcp.example.test/api/mcp")
    state_path = sandbox.config_dir / "mcp_oauth_state.json"
    state_path.parent.mkdir(parents=True, exist_ok=True)

    # 1. Stored token_endpoint pointing directly to internal metadata IP
    state_path.write_text(
        json.dumps(
            {
                "refresh-ssrf": {
                    "authenticated": True,
                    "server_url": "https://mcp.example.test/api/mcp",
                    "token_endpoint": "https://169.254.169.254/latest/meta-data/",
                    "client_id": "cid",
                    "refresh_token": "rtok",
                }
            }
        ),
        encoding="utf-8",
    )
    app = create_app(config=GatewayConfig.from_env())
    with TestClient(app) as tc:
        app.state.ecosystem.oauth._http_client_factory = lambda: httpx.AsyncClient(
            transport=httpx.MockTransport(_handler)
        )
        resp1 = tc.post("/api/ecosystem/mcp/refresh-ssrf/oauth/refresh", headers=auth_headers)
        assert resp1.status_code == 422
        assert requested_urls == []

        # 2. Stored token_endpoint returning 302 redirect to loopback
        state_path.write_text(
            json.dumps(
                {
                    "refresh-ssrf": {
                        "authenticated": True,
                        "server_url": "https://mcp.example.test/api/mcp",
                        "token_endpoint": "https://auth.example.test/token",
                        "client_id": "cid",
                        "refresh_token": "rtok",
                    }
                }
            ),
            encoding="utf-8",
        )
        resp2 = tc.post("/api/ecosystem/mcp/refresh-ssrf/oauth/refresh", headers=auth_headers)
        assert resp2.status_code == 422
        assert requested_urls == ["https://auth.example.test/token"]


def test_mcp_oauth_blocks_hostname_resolving_to_private_ip_and_dns_rebinding(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """Verify DNS resolution checks and connection-time DNS rebinding protection."""
    import asyncio

    # 1. Hostname resolving to RFC1918 / loopback / link-local is rejected
    for ip_addr, family in [
        ("127.0.0.1", socket.AF_INET),
        ("::1", socket.AF_INET6),
        ("169.254.169.254", socket.AF_INET),
        ("10.0.0.1", socket.AF_INET),
        ("::ffff:127.0.0.1", socket.AF_INET6),
    ]:
        sockaddr = (ip_addr, 443) if family == socket.AF_INET else (ip_addr, 443, 0, 0)
        monkeypatch.setattr(
            socket,
            "getaddrinfo",
            lambda host, port, type=0, _f=family, _s=sockaddr: [(_f, socket.SOCK_STREAM, 6, "", _s)],
        )
        with pytest.raises(GatewayError) as exc_info:
            _validate_outbound_url("https://rebind.example.com/mcp", "MCP server")
        assert exc_info.value.status == 422

    # 2. DNS rebinding: first resolution returns public IP, connection-time resolution returns 127.0.0.1
    call_count = 0

    def _rebinding_getaddrinfo(host: str, port: int, type: int = 0) -> list[Any]:  # noqa: A002
        nonlocal call_count
        call_count += 1
        if call_count == 1:
            return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", port))]
        return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("127.0.0.1", port))]

    monkeypatch.setattr(socket, "getaddrinfo", _rebinding_getaddrinfo)

    # Pre-flight validation sees public IP and passes
    assert _validate_outbound_url("https://rebind.example.com/mcp", "MCP server") == "https://rebind.example.com/mcp"

    # Connection-time backend re-resolves and blocks the rebound loopback IP before opening any socket
    backend = _ValidatedNetworkBackend()
    with pytest.raises(GatewayError) as exc_info:
        asyncio.run(backend.connect_tcp("rebind.example.com", 443))
    assert exc_info.value.status == 422
    assert call_count == 2


def _seed_pending_flow(manager: McpOAuthManager, server_name: str, *, scope: str | None = "mcp:read") -> PendingOAuthFlow:
    flow = PendingOAuthFlow(
        flow_id="oauth_test_flow",
        server_name=server_name,
        server_url="https://mcp.example.test/api/mcp",
        token_endpoint="https://auth.example.test/token",
        client_id="cid",
        client_secret=None,
        redirect_uri="https://antigravity.google/oauth-callback",
        code_verifier="verifier123",
        state="state123",
        scope=scope,
        registration_method="cimd",
        created_mono=time.monotonic(),
    )
    manager._pending[flow.flow_id] = flow
    return flow


def _seed_stored_oauth_record(
    sandbox: SandboxEnv,
    server_name: str,
    *,
    refresh_token: str = "stored_refresh_tok",
    scope: str | None = "mcp:read",
) -> None:
    state_path = sandbox.config_dir / "mcp_oauth_state.json"
    state_path.parent.mkdir(parents=True, exist_ok=True)
    state_path.write_text(
        json.dumps(
            {
                server_name: {
                    "authenticated": True,
                    "server_url": "https://mcp.example.test/api/mcp",
                    "token_endpoint": "https://auth.example.test/token",
                    "client_id": "cid",
                    "refresh_token": refresh_token,
                    "scope": scope,
                }
            }
        ),
        encoding="utf-8",
    )


@pytest.mark.parametrize(
    ("response", "expected_status", "expected_code", "expected_msg_substrings", "forbidden_substrings"),
    [
        (
            httpx.Response(400, json={"error": "invalid_grant", "error_description": "Code expired"}),
            400,
            "bad_request",
            ["OAuth token exchange rejected (400): Code expired"],
            [],
        ),
        (
            httpx.Response(401, json={"error": "invalid_client"}),
            400,
            "bad_request",
            ["OAuth token exchange rejected (401): invalid_client"],
            [],
        ),
        (
            httpx.Response(500, text="upstream failed with Bearer secret_leak_tok_999"),
            502,
            "bad_request",
            ["OAuth token exchange rejected (500):"],
            ["secret_leak_tok_999"],
        ),
        (
            httpx.Response(200, text="not-valid-json"),
            502,
            "acp_upstream_error",
            ["Invalid JSON returned by OAuth token endpoint."],
            [],
        ),
        (
            httpx.Response(200, json={"access_token": "   "}),
            502,
            "acp_upstream_error",
            ["OAuth token endpoint did not return an access_token."],
            [],
        ),
        (
            httpx.Response(200, json=["not", "a", "dict"]),
            502,
            "acp_upstream_error",
            ["OAuth token endpoint did not return an access_token."],
            [],
        ),
    ],
)
async def test_mcp_oauth_complete_token_endpoint_errors(
    sandbox: SandboxEnv,
    response: httpx.Response,
    expected_status: int,
    expected_code: str,
    expected_msg_substrings: list[str],
    forbidden_substrings: list[str],
) -> None:
    _write_mcp_server_entry(sandbox, "err-complete", "https://mcp.example.test/api/mcp")
    transport = httpx.MockTransport(lambda _req: response)
    manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=transport),
    )
    flow = _seed_pending_flow(manager, "err-complete")

    with pytest.raises(GatewayError) as exc_info:
        await manager.complete_oauth("err-complete", flow_id=flow.flow_id, code=f"code123&state={flow.state}")

    assert exc_info.value.status == expected_status
    assert exc_info.value.code == expected_code
    for part in expected_msg_substrings:
        assert part in exc_info.value.message
    for secret in forbidden_substrings:
        assert secret not in exc_info.value.message
    # Pending flow remains available when token exchange fails
    assert flow.flow_id in manager._pending


async def test_mcp_oauth_complete_http_error_and_side_effect_order(sandbox: SandboxEnv) -> None:
    def _raise_http_error(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("boom Bearer secret_http_tok_123", request=request)

    _write_mcp_server_entry(sandbox, "http-err", "https://mcp.example.test/api/mcp")
    manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=httpx.MockTransport(_raise_http_error)),
    )
    flow = _seed_pending_flow(manager, "http-err")

    with pytest.raises(GatewayError) as exc_info:
        await manager.complete_oauth("http-err", flow_id=flow.flow_id, code=f"code123&state={flow.state}")
    assert exc_info.value.status == 502
    assert exc_info.value.code == "acp_upstream_error"
    assert exc_info.value.message.startswith("OAuth token exchange failed:")
    assert "secret_http_tok_123" not in exc_info.value.message

    # Side-effect order: if applying bearer token to mcp_config.json fails (missing server entry),
    # neither the OAuth store nor pending flow cleanup should happen.
    ok_transport = httpx.MockTransport(lambda _req: httpx.Response(200, json={"access_token": "tok_ok"}))
    manager_missing = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=ok_transport),
    )
    flow_missing = _seed_pending_flow(manager_missing, "missing-server")

    with pytest.raises(GatewayError) as missing_exc:
        await manager_missing.complete_oauth(
            "missing-server",
            flow_id=flow_missing.flow_id,
            code=f"code123&state={flow_missing.state}",
        )
    assert missing_exc.value.status == 404
    assert flow_missing.flow_id in manager_missing._pending
    assert not manager_missing.oauth_state_path.exists()


async def test_mcp_oauth_complete_accepts_201_and_applies_fallbacks(sandbox: SandboxEnv) -> None:
    _write_mcp_server_entry(sandbox, "fallback-complete", "https://mcp.example.test/api/mcp")
    transport = httpx.MockTransport(
        lambda _req: httpx.Response(
            201,
            json={
                "access_token": "  access_tok_201  ",
                "refresh_token": "   ",
                "scope": "   ",
            },
        )
    )
    manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=transport),
    )
    flow = _seed_pending_flow(manager, "fallback-complete", scope="mcp:initial")

    result = await manager.complete_oauth(
        "fallback-complete",
        flow_id=flow.flow_id,
        code=f"code123&state={flow.state}",
    )

    assert result["authenticated"] is True
    assert result["has_refresh_token"] is False
    assert result["scope"] == "mcp:initial"
    assert flow.flow_id not in manager._pending

    on_disk_cfg = json.loads((sandbox.gemini_dir / "config" / "mcp_config.json").read_text(encoding="utf-8"))
    assert on_disk_cfg["mcpServers"]["fallback-complete"]["headers"]["Authorization"] == "Bearer access_tok_201"
    on_disk_state = json.loads((sandbox.config_dir / "mcp_oauth_state.json").read_text(encoding="utf-8"))
    assert on_disk_state["fallback-complete"]["refresh_token"] is None
    assert on_disk_state["fallback-complete"]["scope"] == "mcp:initial"


@pytest.mark.parametrize(
    ("response", "expected_status", "expected_code", "expected_message"),
    [
        (
            httpx.Response(400, json={"error": "invalid_grant", "error_description": "Revoked"}),
            400,
            "bad_request",
            "OAuth token refresh rejected (400). Please re-authenticate.",
        ),
        (
            httpx.Response(503, text="service unavailable"),
            502,
            "bad_request",
            "OAuth token refresh rejected (503). Please re-authenticate.",
        ),
        (
            httpx.Response(200, text="<html>bad</html>"),
            502,
            "acp_upstream_error",
            "Invalid JSON from OAuth token refresh endpoint.",
        ),
        (
            httpx.Response(200, json={"access_token": ""}),
            502,
            "acp_upstream_error",
            "OAuth refresh response missing access_token.",
        ),
        (
            httpx.Response(200, json="not-a-dict"),
            502,
            "acp_upstream_error",
            "OAuth refresh response missing access_token.",
        ),
    ],
)
async def test_mcp_oauth_refresh_token_endpoint_errors(
    sandbox: SandboxEnv,
    response: httpx.Response,
    expected_status: int,
    expected_code: str,
    expected_message: str,
) -> None:
    _write_mcp_server_entry(sandbox, "err-refresh", "https://mcp.example.test/api/mcp")
    _seed_stored_oauth_record(sandbox, "err-refresh")
    transport = httpx.MockTransport(lambda _req: response)
    manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=transport),
    )

    with pytest.raises(GatewayError) as exc_info:
        await manager.refresh_oauth("err-refresh")

    assert exc_info.value.status == expected_status
    assert exc_info.value.code == expected_code
    assert exc_info.value.message == expected_message


async def test_mcp_oauth_refresh_http_error_and_fallbacks(sandbox: SandboxEnv) -> None:
    def _raise_http_error(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("timed out Bearer secret_ref_tok_456", request=request)

    _write_mcp_server_entry(sandbox, "ref-fallback", "https://mcp.example.test/api/mcp")
    _seed_stored_oauth_record(
        sandbox,
        "ref-fallback",
        refresh_token="stored_refresh_tok_abc",
        scope="mcp:read mcp:write",
    )
    err_manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=httpx.MockTransport(_raise_http_error)),
    )
    with pytest.raises(GatewayError) as exc_info:
        await err_manager.refresh_oauth("ref-fallback")
    assert exc_info.value.status == 502
    assert exc_info.value.code == "acp_upstream_error"
    assert exc_info.value.message.startswith("OAuth token refresh failed:")
    assert "secret_ref_tok_456" not in exc_info.value.message

    # When token endpoint omits refresh_token and scope (or returns whitespace) on HTTP 201,
    # stored refresh_token and scope are preserved.
    ok_transport = httpx.MockTransport(
        lambda _req: httpx.Response(
            201,
            json={
                "access_token": "refreshed_access_tok_201",
                "refresh_token": "   ",
            },
        )
    )
    ok_manager = McpOAuthManager(
        GatewayConfig.from_env(),
        http_client_factory=lambda: httpx.AsyncClient(transport=ok_transport),
    )
    result = await ok_manager.refresh_oauth("ref-fallback")

    assert result["authenticated"] is True
    assert result["has_refresh_token"] is True
    assert result["scope"] == "mcp:read mcp:write"

    on_disk_cfg = json.loads((sandbox.gemini_dir / "config" / "mcp_config.json").read_text(encoding="utf-8"))
    assert on_disk_cfg["mcpServers"]["ref-fallback"]["headers"]["Authorization"] == "Bearer refreshed_access_tok_201"
    on_disk_state = json.loads((sandbox.config_dir / "mcp_oauth_state.json").read_text(encoding="utf-8"))
    assert on_disk_state["ref-fallback"]["refresh_token"] == "stored_refresh_tok_abc"
    assert on_disk_state["ref-fallback"]["scope"] == "mcp:read mcp:write"


