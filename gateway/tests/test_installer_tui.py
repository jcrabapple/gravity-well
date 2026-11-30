"""Tests for the Gravity Well interactive TUI installer (scripts/install_tui.py)."""

from __future__ import annotations

import importlib.util
import os
import stat
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
INSTALLER_PATH = REPO_ROOT / "scripts" / "install_tui.py"


def _load_installer():
    spec = importlib.util.spec_from_file_location("install_tui", INSTALLER_PATH)
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    sys.modules["install_tui"] = mod
    spec.loader.exec_module(mod)
    return mod


def test_parse_and_write_env_file_preserves_keys_and_0600_mode(tmp_path: Path):
    mod = _load_installer()
    env_file = tmp_path / "gravity-well" / "gateway.env"

    # Initial write
    written = mod.write_env_file(
        env_file,
        {
            "GRAVITY_WELL_TOKEN": "tok_abc123",
            "GRAVITY_WELL_PORT": "9340",
            "CUSTOM_USER_KEY": "keep_me",
        },
    )
    assert written["GRAVITY_WELL_TOKEN"] == "tok_abc123"
    assert written["CUSTOM_USER_KEY"] == "keep_me"
    assert stat.S_IMODE(os.stat(env_file).st_mode) == 0o600
    assert stat.S_IMODE(os.stat(env_file.parent).st_mode) == 0o700

    # Update merges while preserving CUSTOM_USER_KEY
    merged = mod.write_env_file(
        env_file,
        {
            "GRAVITY_WELL_PORT": "9400",
            "GRAVITY_WELL_ACTIONS_ENABLED": "1",
        },
    )
    assert merged["GRAVITY_WELL_TOKEN"] == "tok_abc123"
    assert merged["GRAVITY_WELL_PORT"] == "9400"
    assert merged["GRAVITY_WELL_ACTIONS_ENABLED"] == "1"
    assert merged["CUSTOM_USER_KEY"] == "keep_me"


def test_render_systemd_unit_and_launchd_plist_no_hardcoded_user_paths(tmp_path: Path):
    mod = _load_installer()
    plan = mod.InstallPlan(
        repo_root=tmp_path / "gw",
        gateway_dir=tmp_path / "gw" / "gateway",
        web_dir=tmp_path / "gw" / "web",
        config_dir=tmp_path / "cfg",
        env_file=tmp_path / "cfg" / "gateway.env",
        agy_bin="/opt/custom/bin/agy",
        default_cwd="/workspace/demo",
        allowed_roots="/workspace",
        host="127.0.0.1",
        port=9455,
        token="secret_tok",
        token_is_existing=False,
    )

    unit = mod.render_systemd_unit(plan)
    assert f"WorkingDirectory={plan.gateway_dir}" in unit
    assert "GRAVITY_WELL_AGY_BIN=/opt/custom/bin/agy" in unit
    assert "--host 127.0.0.1 --port 9455" in unit
    assert "/home/jason" not in unit

    plist = mod.render_launchd_plist(plan, log_dir=tmp_path / "logs")
    assert "<string>us.snakepit.gravitywell.gateway</string>" in plist
    assert "<string>9455</string>" in plist
    assert "<string>/opt/custom/bin/agy</string>" in plist
    assert f"{tmp_path / 'logs'}/gateway.out.log" in plist
    assert "/home/jason" not in plist


def test_installer_cli_dry_run_non_interactive_leaves_disk_untouched(tmp_path: Path):
    env = dict(os.environ)
    env.pop("PYTHONPATH", None)
    env["XDG_CONFIG_HOME"] = str(tmp_path / "xdg")
    env["NO_COLOR"] = "1"

    proc = subprocess.run(
        [str(REPO_ROOT / "install.sh"), "--dry-run", "--yes", "--port", "9399"],
        cwd=str(REPO_ROOT),
        env=env,
        capture_output=True,
        text=True,
        timeout=20,
    )

    assert proc.returncode == 0, proc.stderr or proc.stdout
    assert "GRAVITY WELL" in proc.stdout
    assert "DRY-RUN MODE" in proc.stdout
    assert "9399" in proc.stdout
    assert "Setup Complete" in proc.stdout
    # Dry-run must NOT create gateway.env
    assert not (tmp_path / "xdg" / "gravity-well" / "gateway.env").exists()
