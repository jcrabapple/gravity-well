"""Tests for one-time QR pairing endpoints (/api/pair/issue, /api/pair/redeem) and terminal QR rendering."""

from __future__ import annotations

from urllib.parse import parse_qs, urlparse

import pytest
from starlette.testclient import TestClient

from conftest import SandboxEnv
from gravity_well_gateway.auth import AUTH_FAIL_MAX_ATTEMPTS, AuthManager, PAIRING_CODE_TTL_SECONDS
from gravity_well_gateway.config import GATEWAY_VERSION, GatewayConfig
from gravity_well_gateway.pairing import (
    build_pairing_uri,
    build_web_pairing_url,
    render_terminal_qr,
)


def test_pair_issue_requires_auth_and_never_leaks_bearer_token(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    unauth = client.post("/api/pair/issue", json={})
    assert unauth.status_code == 401

    resp = client.post(
        "/api/pair/issue",
        headers=auth_headers,
        json={"base_url": "https://aurora.tailnet.ts.net", "host_name": "aurora"},
    )
    assert resp.status_code == 201
    data = resp.json()
    assert data["code"].startswith("gwp_")
    assert data["ttl_seconds"] == PAIRING_CODE_TTL_SECONDS
    assert data["expires_at"]
    assert data["hostname"]
    assert sandbox.token not in resp.text

    parsed = urlparse(data["pairing_uri"])
    assert parsed.scheme == "gravitywell"
    assert parsed.netloc == "pair"
    qs = parse_qs(parsed.query)
    assert qs["url"] == ["https://aurora.tailnet.ts.net"]
    assert qs["code"] == [data["code"]]
    assert qs["name"] == ["aurora"]
    assert data["web_url"] == f"https://aurora.tailnet.ts.net/?pair={data['code']}"


def test_pair_redeem_is_single_use_and_returns_gateway_token(
    client: TestClient,
    auth_headers: dict[str, str],
    sandbox: SandboxEnv,
) -> None:
    issued = client.post("/api/pair/issue", headers=auth_headers, json={})
    assert issued.status_code == 201
    code = issued.json()["code"]

    # Redeem without Authorization header (unauthenticated bootstrap exchange).
    redeem = client.post("/api/pair/redeem", json={"code": code})
    assert redeem.status_code == 200
    body = redeem.json()
    assert body["token"] == sandbox.token
    assert body["gateway_version"] == GATEWAY_VERSION
    assert body["default_cwd"] == str(sandbox.workspace.resolve())
    assert body["hostname"]

    # Replay must fail immediately.
    replay = client.post("/api/pair/redeem", json={"code": code})
    assert replay.status_code == 401
    assert replay.json()["error"]["code"] == "unauthorized"


def test_pair_redeem_rejects_expired_and_rate_limits_failures(
    sandbox: SandboxEnv,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    now = 1000.0
    monkeypatch.setattr("gravity_well_gateway.auth.time.monotonic", lambda: now)
    cfg = GatewayConfig.from_env()
    auth = AuthManager(cfg, env={"GRAVITY_WELL_TOKEN": sandbox.token})

    issued = auth.mint_pairing_code(ttl_seconds=60)
    now += 61.0
    try:
        auth.redeem_pairing_code(issued["code"], client_key="10.0.0.42")
        raise AssertionError("Expected expired pairing code to raise")
    except Exception as exc:
        assert getattr(exc, "status", None) == 401

    # Exceed IP failure threshold -> 429 Too Many Requests
    last_status = None
    for _ in range(AUTH_FAIL_MAX_ATTEMPTS + 1):
        try:
            auth.redeem_pairing_code("gwp_wrong_code", client_key="10.0.0.99")
        except Exception as exc:
            last_status = getattr(exc, "status", None)
    assert last_status == 429


def test_pairing_uri_and_terminal_qr_rendering() -> None:
    uri = build_pairing_uri(
        base_url="https://aurora.tailnet.ts.net/",
        code="gwp_test123",
        host_name="aurora",
    )
    assert uri.startswith("gravitywell://pair?")
    assert "url=https%3A%2F%2Faurora.tailnet.ts.net" in uri
    assert "code=gwp_test123" in uri
    assert "name=aurora" in uri

    qr = render_terminal_qr(uri)
    lines = [line for line in qr.splitlines() if line.strip()]
    assert len(lines) >= 10
    assert any(ch in qr for ch in ("\u2580", "\u2584", "\u2588"))


def test_pairing_cli_refuses_loopback_without_override(
    sandbox: SandboxEnv,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    from gravity_well_gateway import pairing

    assert pairing._is_loopback_url("http://127.0.0.1:9340") is True
    assert pairing._is_loopback_url("http://localhost:9340") is True
    assert pairing._is_loopback_url("https://aurora.tailnet.ts.net") is False

    monkeypatch.setattr(pairing, "_detect_tailscale_serve_url", lambda: None)
    rc = pairing.main([])
    assert rc == 1
    assert "Tailscale Serve" in capsys.readouterr().err

    rc2 = pairing.main(["--public-url", "http://127.0.0.1:9340"])
    assert rc2 == 1
    assert "loopback" in capsys.readouterr().err.lower()


def test_build_web_pairing_url_and_cli_prints_browser_link(
    sandbox: SandboxEnv,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    import io
    import json
    from gravity_well_gateway import pairing

    assert (
        build_web_pairing_url("https://aurora.tailnet.ts.net/", "gwp_test123")
        == "https://aurora.tailnet.ts.net/?pair=gwp_test123"
    )

    fake_payload = {
        "code": "gwp_cli_demo_123",
        "expires_at": "2026-12-31T00:05:00Z",
        "ttl_seconds": 300,
        "uri": "gravitywell://pair?url=https%3A%2F%2Faurora.tailnet.ts.net&code=gwp_cli_demo_123&name=aurora",
        "web_url": "https://aurora.tailnet.ts.net/?pair=gwp_cli_demo_123",
    }

    class _FakeResp(io.BytesIO):
        def __enter__(self) -> "_FakeResp":
            return self

        def __exit__(self, *args: object) -> None:
            self.close()

    monkeypatch.setenv("GRAVITY_WELL_TOKEN", sandbox.token)
    monkeypatch.setattr(
        pairing,
        "urlopen",
        lambda req, timeout=10.0: _FakeResp(json.dumps(fake_payload).encode("utf-8")),
    )

    rc = pairing.main(["--public-url", "https://aurora.tailnet.ts.net", "--name", "aurora"])
    assert rc == 0
    out = capsys.readouterr().out
    assert "Web Pairing URL: https://aurora.tailnet.ts.net/?pair=gwp_cli_demo_123" in out
    assert "Pairing URI: gravitywell://pair?" in out
    assert any(ch in out for ch in ("\u2580", "\u2584", "\u2588"))
