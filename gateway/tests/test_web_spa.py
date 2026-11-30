"""Tests for built-in Web SPA static serving, fallback, and /api/* isolation."""

from __future__ import annotations

from pathlib import Path

from starlette.testclient import TestClient

from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.main import create_app


def _make_client(sandbox, web_dist: Path | None) -> TestClient:
    env = {
        "HOME": str(sandbox.home),
        "GRAVITY_WELL_CONFIG_DIR": str(sandbox.config_dir),
        "GRAVITY_WELL_GEMINI_DIR": str(sandbox.gemini_dir),
        "GRAVITY_WELL_AGY_CLI_DIR": str(sandbox.agy_cli_dir),
        "GRAVITY_WELL_AGY_BIN": str(sandbox.fake_agy_bin),
        "GRAVITY_WELL_DEFAULT_CWD": str(sandbox.workspace),
        "GRAVITY_WELL_WEB_DIST": str(web_dist) if web_dist is not None else "",
    }
    cfg = GatewayConfig.from_env(env)
    return TestClient(create_app(config=cfg))


def test_spa_serves_index_assets_and_fallback(sandbox, tmp_path: Path) -> None:
    dist = tmp_path / "web_dist"
    assets = dist / "assets"
    assets.mkdir(parents=True)
    (dist / "index.html").write_text("<!doctype html><html><body>GW-WEB</body></html>", encoding="utf-8")
    (assets / "app-abc123.js").write_text("console.log('gw');", encoding="utf-8")

    with _make_client(sandbox, dist) as client:
        # Root serves index.html unauthenticated with security headers
        r = client.get("/")
        assert r.status_code == 200
        assert "GW-WEB" in r.text
        assert r.headers["x-content-type-options"] == "nosniff"
        assert r.headers["x-frame-options"] == "DENY"
        assert "script-src 'self'" in r.headers["content-security-policy"]
        assert "frame-ancestors 'none'" in r.headers["content-security-policy"]
        assert r.headers["cache-control"] == "no-cache"

        # Asset serves with immutable cache
        r_js = client.get("/assets/app-abc123.js")
        assert r_js.status_code == 200
        assert "console.log('gw');" in r_js.text
        assert "immutable" in r_js.headers["cache-control"]

        # Missing asset returns 404 JSON (never index.html)
        r_miss = client.get("/assets/missing.js")
        assert r_miss.status_code == 404
        assert r_miss.json()["error"]["code"] == "not_found"

        # Client-side route falls back to index.html
        r_spa = client.get("/sessions/5b1f0b18-test")
        assert r_spa.status_code == 200
        assert "GW-WEB" in r_spa.text

        # Unknown /api/* route ALWAYS returns JSON 404, never index.html
        r_api = client.get("/api/does-not-exist")
        assert r_api.status_code == 404
        assert r_api.json()["error"]["code"] == "not_found"

        # Query token prohibition still applies on root
        r_tok = client.get("/?token=secret-value")
        assert r_tok.status_code == 401
        assert r_tok.json()["error"]["code"] == "unauthorized"


def test_spa_blocks_symlink_escape_and_handles_missing_bundle(
    sandbox, tmp_path: Path
) -> None:
    secret = tmp_path / "secret.txt"
    secret.write_text("TOP_SECRET", encoding="utf-8")

    dist = tmp_path / "web_dist"
    dist.mkdir(parents=True)
    (dist / "index.html").write_text("<!doctype html><html><body>OK</body></html>", encoding="utf-8")
    (dist / "leak.txt").symlink_to(secret)

    with _make_client(sandbox, dist) as client:
        r_leak = client.get("/leak.txt")
        assert r_leak.status_code == 403
        assert r_leak.json()["error"]["code"] == "forbidden"

    with _make_client(sandbox, tmp_path / "nonexistent") as client_missing:
        r_none = client_missing.get("/")
        assert r_none.status_code == 404
        assert r_none.json()["error"]["code"] == "not_found"
