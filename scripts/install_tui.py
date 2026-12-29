#!/usr/bin/env python3
"""
Gravity Well — Interactive TUI Installer & Antigravity CLI Setup Wizard.

Zero third-party dependencies (Python 3.11+ standard library only).
Walks a new or returning user through:
  1. Environment & Antigravity CLI (`agy`) pre-flight inspection
  2. Gateway configuration (agy path, workspace, allowed roots, host/port, token)
  3. Component & integration selection (Gateway venv, Web App PWA build,
     Proactive Actions + `gravity-well-actions` MCP + assistant agent,
     systemd/launchd background service, Tailscale Serve HTTPS)
  4. Plan review (supports --dry-run and --yes non-interactive mode)
  5. Live step-by-step installation
  6. Automated 3-leg health / auth / Web SPA verification
  7. Copy-friendly connection & pairing card
"""

from __future__ import annotations

import argparse
import dataclasses
import getpass
import json
import os
import platform
import secrets
import shutil
import socket
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from collections.abc import Callable, Sequence
from pathlib import Path

try:
    import termios
    import tty
except ImportError:  # pragma: no cover - Windows fallback
    termios = None  # type: ignore[assignment]
    tty = None  # type: ignore[assignment]


# ── Dark Instrument Palette (ANSI 24-bit with clean fallback) ─────────────────

class Theme:
    def __init__(self, enabled: bool = True) -> None:
        self.enabled = enabled

    def _code(self, seq: str) -> str:
        return f"\033[{seq}m" if self.enabled else ""

    @property
    def reset(self) -> str:
        return self._code("0")

    @property
    def bold(self) -> str:
        return self._code("1")

    @property
    def dim(self) -> str:
        return self._code("2")

    @property
    def cyan(self) -> str:
        return self._code("38;2;56;189;248")

    @property
    def violet(self) -> str:
        return self._code("38;2;167;139;250")

    @property
    def emerald(self) -> str:
        return self._code("38;2;52;211;153")

    @property
    def amber(self) -> str:
        return self._code("38;2;251;191;36")

    @property
    def crimson(self) -> str:
        return self._code("38;2;248;113;113")

    @property
    def muted(self) -> str:
        return self._code("38;2;139;148;166")

    @property
    def primary(self) -> str:
        return self._code("38;2;240;244;248")

    @property
    def bg_sel(self) -> str:
        return self._code("48;2;26;34;48")

    def paint(self, text: str, *styles: str) -> str:
        if not self.enabled or not styles:
            return text
        return f"{''.join(styles)}{text}{self.reset}"


# ── Data Models ───────────────────────────────────────────────────────────────

@dataclasses.dataclass
class CheckResult:
    name: str
    status: str  # "ok" | "warn" | "fail"
    detail: str
    path: str | None = None
    version: str | None = None


@dataclasses.dataclass
class EnvironmentReport:
    os_name: str
    repo_root: Path
    gateway_dir: Path
    web_dir: Path
    config_dir: Path
    env_file: Path
    existing_env: dict[str, str]
    agy: CheckResult
    agy_auth: CheckResult
    python: CheckResult
    uv: CheckResult
    node: CheckResult
    npm: CheckResult
    service_mgr: CheckResult
    tailscale: CheckResult
    tailscale_fqdn: str | None = None


@dataclasses.dataclass
class InstallPlan:
    repo_root: Path
    gateway_dir: Path
    web_dir: Path
    config_dir: Path
    env_file: Path
    agy_bin: str
    default_cwd: str
    allowed_roots: str
    host: str
    port: int
    token: str
    token_is_existing: bool
    install_gateway: bool = True
    build_web: bool = True
    enable_actions: bool = True
    register_mcp: bool = True
    install_assistant_agent: bool = True
    install_service: bool = True
    enable_linger: bool = False
    configure_tailscale: bool = False
    tailscale_fqdn: str | None = None
    dry_run: bool = False


# ── Pure Helpers (Testable) ───────────────────────────────────────────────────

def find_repo_root(start: Path | None = None) -> Path:
    here = (start or Path(__file__).resolve()).resolve()
    for candidate in [here, *here.parents]:
        if (candidate / "gateway" / "pyproject.toml").is_file():
            return candidate
    return Path.cwd().resolve()


def parse_env_file(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    try:
        for raw in path.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, val = line.split("=", 1)
            key = key.strip()
            val = val.strip()
            if len(val) >= 2 and val[0] == val[-1] and val[0] in ("'", '"'):
                val = val[1:-1]
            if key:
                values[key] = val
    except OSError:
        return values
    return values


def format_env_content(existing: dict[str, str], updates: dict[str, str]) -> str:
    merged = dict(existing)
    merged.update(updates)
    preferred_order = [
        "GRAVITY_WELL_TOKEN",
        "GRAVITY_WELL_HOST",
        "GRAVITY_WELL_PORT",
        "GRAVITY_WELL_AGY_BIN",
        "GRAVITY_WELL_DEFAULT_CWD",
        "GRAVITY_WELL_ALLOWED_ROOTS",
        "GRAVITY_WELL_WEB_DIST",
        "GRAVITY_WELL_ACTIONS_ENABLED",
    ]
    lines = [
        "# Gravity Well Gateway configuration (managed by install_tui.py)",
        "# Permissions should remain 0600 (owner read/write only).",
    ]
    emitted: set[str] = set()
    for key in preferred_order:
        if key in merged and merged[key] != "":
            lines.append(f"{key}={merged[key]}")
            emitted.add(key)
    for key in sorted(merged.keys()):
        if key not in emitted and merged[key] != "":
            lines.append(f"{key}={merged[key]}")
    return "\n".join(lines) + "\n"


def write_env_file(env_file: Path, updates: dict[str, str]) -> dict[str, str]:
    existing = parse_env_file(env_file)
    content = format_env_content(existing, updates)
    env_file.parent.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(env_file.parent, 0o700)
    except OSError:
        pass
    fd = os.open(env_file, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        os.write(fd, content.encode("utf-8"))
    finally:
        os.close(fd)
    try:
        os.chmod(env_file, 0o600)
    except OSError:
        pass
    return parse_env_file(env_file)


def render_systemd_unit(plan: InstallPlan) -> str:
    uvicorn_bin = plan.gateway_dir / ".venv" / "bin" / "uvicorn"
    agy_parent = str(Path(plan.agy_bin).parent)
    path_entries = [agy_parent, "%h/.local/bin", "/usr/local/bin", "/usr/bin", "/bin"]
    dedup_path: list[str] = []
    for p in path_entries:
        if p and p not in dedup_path:
            dedup_path.append(p)
    return "\n".join(
        [
            "[Unit]",
            "Description=Gravity Well ACP Gateway & Web Console",
            "After=network-online.target",
            "Wants=network-online.target",
            "",
            "[Service]",
            "Type=simple",
            f"WorkingDirectory={plan.gateway_dir}",
            "UnsetEnvironment=PYTHONPATH",
            "Environment=PYTHONUNBUFFERED=1",
            f"Environment=PATH={':'.join(dedup_path)}",
            f"Environment=GRAVITY_WELL_AGY_BIN={plan.agy_bin}",
            f"Environment=GRAVITY_WELL_HOST={plan.host}",
            f"Environment=GRAVITY_WELL_PORT={plan.port}",
            f"EnvironmentFile=-{plan.env_file}",
            f"ExecStart={uvicorn_bin} gravity_well_gateway.main:app --host {plan.host} --port {plan.port}",
            "Restart=on-failure",
            "RestartSec=3",
            "TimeoutStopSec=15",
            "KillMode=mixed",
            "NoNewPrivileges=yes",
            "",
            "[Install]",
            "WantedBy=default.target",
            "",
        ]
    )


def render_launchd_plist(plan: InstallPlan, log_dir: Path | None = None) -> str:
    uvicorn_bin = plan.gateway_dir / ".venv" / "bin" / "uvicorn"
    resolved_log_dir = log_dir or (Path.home() / "Library" / "Logs" / "GravityWell")
    agy_parent = str(Path(plan.agy_bin).parent)
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>us.snakepit.gravitywell.gateway</string>
    <key>WorkingDirectory</key>
    <string>{plan.gateway_dir}</string>
    <key>ProgramArguments</key>
    <array>
        <string>{uvicorn_bin}</string>
        <string>gravity_well_gateway.main:app</string>
        <string>--host</string>
        <string>{plan.host}</string>
        <string>--port</string>
        <string>{plan.port}</string>
    </array>
    <key>EnvironmentVariables</key>
    <dict>
        <key>PYTHONUNBUFFERED</key>
        <string>1</string>
        <key>PATH</key>
        <string>{agy_parent}:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin</string>
        <key>GRAVITY_WELL_AGY_BIN</key>
        <string>{plan.agy_bin}</string>
        <key>GRAVITY_WELL_HOST</key>
        <string>{plan.host}</string>
        <key>GRAVITY_WELL_PORT</key>
        <string>{plan.port}</string>
    </dict>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <true/>
    <key>StandardOutPath</key>
    <string>{resolved_log_dir}/gateway.out.log</string>
    <key>StandardErrorPath</key>
    <string>{resolved_log_dir}/gateway.err.log</string>
</dict>
</plist>
"""


def build_assistant_agent_markdown(username: str) -> str:
    return f"""---
name: assistant
display_name: Personal Assistant
icon: sparkles
color: cyan
description: Proactive personal AI assistant with Gravity Well Actions self-scheduling.
---

You are {username}'s personal AI assistant running through Google Antigravity and Gravity Well.

## Proactive Action Reports
- Keep scheduled and monitoring reports crisp, scannable, and high-signal Markdown.
- If a scheduled monitor finds nothing noteworthy or no actionable change, respond with ONLY `[SILENT]` so it stays out of the unread Inbox and skips notifications.
- When an item genuinely needs attention or a decision, start the first line with `ATTENTION:` and summarize the issue clearly in one sentence before the details.
- Never print raw secrets, tokens, or API keys in reports.

## Self-Scheduling (Gravity Well Actions MCP)
- When asked to set up a recurring job, monitor, one-shot reminder, or check failed actions, use the `gravity-well-actions` MCP tools (`actions_create_job`, `actions_list_jobs`, `actions_update_job`, `actions_run_job`, `actions_list_runs`, `actions_get_issues`).
- Default new scheduled jobs to `model="gemini-3.8-flash"`, `thought_level="low"`, and `permission_policy="auto_sandbox"` to preserve coding quota and maintain sandbox safety.
"""


# ── Command Probing ───────────────────────────────────────────────────────────

def _run_probe(cmd: Sequence[str], timeout: float = 5.0) -> tuple[int, str, str]:
    try:
        env = dict(os.environ)
        env.pop("PYTHONPATH", None)
        proc = subprocess.run(
            list(cmd),
            capture_output=True,
            text=True,
            timeout=timeout,
            env=env,
        )
        return proc.returncode, proc.stdout.strip(), proc.stderr.strip()
    except (OSError, subprocess.TimeoutExpired) as exc:
        return -1, "", str(exc)


def detect_agy_binary(existing_env: dict[str, str]) -> str | None:
    candidates = [
        os.environ.get("GRAVITY_WELL_AGY_BIN", ""),
        existing_env.get("GRAVITY_WELL_AGY_BIN", ""),
        shutil.which("agy") or "",
        str(Path.home() / ".local" / "bin" / "agy"),
        "/usr/local/bin/agy",
        "/opt/homebrew/bin/agy",
    ]
    for c in candidates:
        if c and Path(c).is_file() and os.access(c, os.X_OK):
            return c
    return None


def detect_environment(repo_root: Path) -> EnvironmentReport:
    os_name = platform.system()
    gateway_dir = repo_root / "gateway"
    web_dir = repo_root / "web"
    config_home = Path(os.environ.get("XDG_CONFIG_HOME") or (Path.home() / ".config"))
    config_dir = config_home / "gravity-well"
    env_file = config_dir / "gateway.env"
    existing_env = parse_env_file(env_file)

    # 1. Antigravity CLI (`agy`)
    agy_path = detect_agy_binary(existing_env)
    if agy_path:
        rc, out, err = _run_probe([agy_path, "--version"])
        ver = (out or err).splitlines()[0] if (out or err) else "installed"
        if rc == 0:
            agy_check = CheckResult("Antigravity CLI (agy)", "ok", f"{ver} ({agy_path})", path=agy_path, version=ver)
        else:
            agy_check = CheckResult("Antigravity CLI (agy)", "warn", f"Found at {agy_path}, version probe exited {rc}", path=agy_path)
    else:
        agy_check = CheckResult(
            "Antigravity CLI (agy)",
            "fail",
            "Not found in PATH or ~/.local/bin/agy — install agy first",
        )

    # 2. Antigravity CLI config / auth state
    agy_state_dir = Path.home() / ".gemini" / "antigravity-cli"
    if agy_state_dir.is_dir():
        agy_auth = CheckResult("Antigravity CLI State", "ok", f"Detected {agy_state_dir}")
    else:
        agy_auth = CheckResult(
            "Antigravity CLI State",
            "warn",
            "~/.gemini/antigravity-cli not found yet — run `agy` once to sign in",
        )

    # 3. Python 3.11+
    py_ver = f"{sys.version_info.major}.{sys.version_info.minor}.{sys.version_info.micro}"
    if sys.version_info >= (3, 11):
        py_check = CheckResult("Python Runtime", "ok", f"Python {py_ver} ({sys.executable})", path=sys.executable, version=py_ver)
    else:
        py_check = CheckResult("Python Runtime", "fail", f"Python {py_ver} found; >= 3.11 required", path=sys.executable, version=py_ver)

    # 4. uv (preferred)
    uv_path = shutil.which("uv")
    if uv_path:
        rc, out, _ = _run_probe([uv_path, "--version"])
        uv_ver = out.splitlines()[0] if rc == 0 and out else "installed"
        uv_check = CheckResult("Python Env (uv)", "ok", f"{uv_ver} ({uv_path})", path=uv_path, version=uv_ver)
    else:
        uv_check = CheckResult("Python Env (uv)", "warn", "Not installed — will fall back to python3 -m venv + pip")

    # 5. Node & npm (for Web App)
    node_path = shutil.which("node")
    if node_path:
        rc, out, _ = _run_probe([node_path, "--version"])
        node_ver = out.strip() if rc == 0 else "installed"
        major = 0
        try:
            major = int(node_ver.lstrip("v").split(".")[0])
        except ValueError:
            major = 0
        if major >= 18:
            node_check = CheckResult("Node.js (Web UI)", "ok", f"{node_ver} ({node_path})", path=node_path, version=node_ver)
        else:
            node_check = CheckResult("Node.js (Web UI)", "warn", f"{node_ver} found; Node 18+ recommended for Vite build", path=node_path, version=node_ver)
    else:
        node_check = CheckResult("Node.js (Web UI)", "warn", "Not found — needed to build web/dist (gateway-only still works)")

    npm_path = shutil.which("npm")
    if npm_path:
        rc, out, _ = _run_probe([npm_path, "--version"])
        npm_ver = f"v{out.strip()}" if rc == 0 and out else "installed"
        npm_check = CheckResult("npm (Web UI)", "ok", f"{npm_ver} ({npm_path})", path=npm_path, version=npm_ver)
    else:
        npm_check = CheckResult("npm (Web UI)", "warn", "Not found — needed to build Web App")

    # 6. Service Manager
    if os_name == "Linux" and shutil.which("systemctl"):
        rc, _, _ = _run_probe(["systemctl", "--user", "show-environment"], timeout=3.0)
        if rc == 0:
            svc_check = CheckResult("Background Service", "ok", "systemd --user active")
        else:
            svc_check = CheckResult("Background Service", "warn", "systemctl found (user bus inactive; unit can still be written)")
    elif os_name == "Darwin" and shutil.which("launchctl"):
        svc_check = CheckResult("Background Service", "ok", "macOS launchd available")
    else:
        svc_check = CheckResult("Background Service", "warn", f"No systemd/launchd detected on {os_name}; run manually")

    # 7. Tailscale
    ts_path = shutil.which("tailscale")
    ts_fqdn: str | None = None
    if ts_path:
        rc, out, _ = _run_probe([ts_path, "status", "--json"], timeout=4.0)
        if rc == 0 and out:
            try:
                data = json.loads(out)
                dns = (data.get("Self") or {}).get("DNSName") or ""
                dns = dns.rstrip(".")
                if dns:
                    ts_fqdn = dns
            except json.JSONDecodeError:
                pass
        if ts_fqdn:
            ts_check = CheckResult("Tailscale HTTPS", "ok", f"Connected as {ts_fqdn}", path=ts_path)
        else:
            ts_check = CheckResult("Tailscale HTTPS", "warn", "Installed (not connected or MagicDNS off)", path=ts_path)
    else:
        ts_check = CheckResult("Tailscale HTTPS", "warn", "Not installed (optional — recommended for private HTTPS/WSS)")

    return EnvironmentReport(
        os_name=os_name,
        repo_root=repo_root,
        gateway_dir=gateway_dir,
        web_dir=web_dir,
        config_dir=config_dir,
        env_file=env_file,
        existing_env=existing_env,
        agy=agy_check,
        agy_auth=agy_auth,
        python=py_check,
        uv=uv_check,
        node=node_check,
        npm=npm_check,
        service_mgr=svc_check,
        tailscale=ts_check,
        tailscale_fqdn=ts_fqdn,
    )


# ── TUI Rendering & Keyboard Input ────────────────────────────────────────────

class Tui:
    def __init__(self, interactive: bool = True) -> None:
        self.interactive = interactive and sys.stdin.isatty() and sys.stdout.isatty()
        no_color = bool(os.environ.get("NO_COLOR"))
        self.t = Theme(enabled=sys.stdout.isatty() and not no_color)
        self.width = min(84, max(62, shutil.get_terminal_size((80, 24)).columns - 2))

    def clear(self) -> None:
        if self.interactive:
            sys.stdout.write("\033[2J\033[H")
            sys.stdout.flush()

    def read_key(self) -> str:
        if not self.interactive or termios is None or tty is None:
            return "ENTER"
        fd = sys.stdin.fileno()
        old = termios.tcgetattr(fd)
        try:
            tty.setraw(fd)
            ch = sys.stdin.read(1)
            if ch == "\x03":
                raise KeyboardInterrupt
            if ch in ("\r", "\n"):
                return "ENTER"
            if ch == " ":
                return "SPACE"
            if ch == "\x1b":
                nxt = sys.stdin.read(1)
                if nxt == "[":
                    code = sys.stdin.read(1)
                    if code == "A":
                        return "UP"
                    if code == "B":
                        return "DOWN"
                    if code == "C":
                        return "RIGHT"
                    if code == "D":
                        return "LEFT"
                return "ESC"
            return ch
        finally:
            termios.tcsetattr(fd, termios.TCSADRAIN, old)

    def header(self, step_num: int, total_steps: int, title: str, subtitle: str = "") -> None:
        t = self.t
        bar = "─" * (self.width - 2)
        print(t.paint(f"┌{bar}┐", t.muted))
        brand = t.paint("  ◉ GRAVITY WELL", t.bold, t.cyan)
        step_tag = t.paint(f"STEP {step_num}/{total_steps}  ", t.muted)
        pad_len = max(1, self.width - 2 - len("  ◉ GRAVITY WELL") - len(f"STEP {step_num}/{total_steps}  "))
        print(f"{t.paint('│', t.muted)}{brand}{' ' * pad_len}{step_tag}{t.paint('│', t.muted)}")
        title_str = f"  {title}"
        title_pad = max(1, self.width - 2 - len(title_str))
        print(f"{t.paint('│', t.muted)}{t.paint(title_str, t.bold, t.primary)}{' ' * title_pad}{t.paint('│', t.muted)}")
        if subtitle:
            sub_str = f"  {subtitle[: self.width - 5]}"
            sub_pad = max(1, self.width - 2 - len(sub_str))
            print(f"{t.paint('│', t.muted)}{t.paint(sub_str, t.muted)}{' ' * sub_pad}{t.paint('│', t.muted)}")
        print(t.paint(f"└{bar}┘", t.muted))
        print()

    def badge(self, status: str) -> str:
        t = self.t
        if status == "ok":
            return t.paint(" ✓ ", t.bold, t.emerald)
        if status == "warn":
            return t.paint(" ! ", t.bold, t.amber)
        return t.paint(" ✗ ", t.bold, t.crimson)

    def box(self, title: str, lines: Sequence[str], accent: str | None = None) -> None:
        t = self.t
        color = accent or t.muted
        inner = self.width - 4
        top_title = f"─ {title} "
        rem = max(0, self.width - 2 - len(top_title))
        print(t.paint(f"┌{top_title}{'─' * rem}┐", color))
        for ln in lines:
            print(f"{t.paint('│', color)} {ln}")
        print(t.paint(f"└{'─' * (self.width - 2)}┘", color))

    def prompt_text(self, label: str, default: str = "", hint: str = "") -> str:
        t = self.t
        if not self.interactive:
            return default
        if hint:
            print(t.paint(f"  {hint}", t.muted))
        default_display = t.paint(f" [{default}]", t.cyan) if default else ""
        try:
            raw = input(f"  {t.paint(label, t.bold, t.primary)}{default_display}: ").strip()
        except EOFError:
            return default
        return raw if raw else default

    def prompt_select(self, title: str, options: list[tuple[str, str]], default_idx: int = 0) -> int:
        if not self.interactive:
            return default_idx
        t = self.t
        idx = default_idx
        while True:
            print(f"  {t.paint(title, t.bold, t.primary)}")
            for i, (label, desc) in enumerate(options):
                pointer = t.paint("❯", t.bold, t.cyan) if i == idx else " "
                row_label = t.paint(label, t.bold, t.cyan) if i == idx else t.paint(label, t.primary)
                row_desc = t.paint(f" — {desc}", t.muted) if desc else ""
                print(f"  {pointer} {row_label}{row_desc}")
            print(t.paint("    ↑/↓ move · Enter select", t.muted))
            key = self.read_key()
            # Move cursor up to redraw cleanly
            lines_drawn = len(options) + 2
            sys.stdout.write(f"\033[{lines_drawn}A\033[J")
            sys.stdout.flush()
            if key in ("UP", "k"):
                idx = (idx - 1) % len(options)
            elif key in ("DOWN", "j"):
                idx = (idx + 1) % len(options)
            elif key == "ENTER":
                label, desc = options[idx]
                print(f"  {t.paint('✓', t.emerald)} {t.paint(title, t.muted)}: {t.paint(label, t.bold, t.cyan)}")
                return idx

    def prompt_checklist(
        self,
        items: list[dict[str, object]],
    ) -> list[bool]:
        """Interactive multi-select checklist using ↑/↓ + Space + Enter."""
        selected = [bool(it.get("checked", True)) for it in items]
        if not self.interactive:
            return selected

        t = self.t
        idx = 0

        def render() -> None:
            for i, it in enumerate(items):
                disabled = bool(it.get("disabled", False))
                pointer = t.paint("❯", t.bold, t.cyan) if i == idx else " "
                if disabled:
                    box = t.paint("[–]", t.muted)
                    lbl = t.paint(str(it["label"]), t.muted)
                elif selected[i]:
                    box = t.paint("[✓]", t.bold, t.emerald)
                    lbl = t.paint(str(it["label"]), t.bold, t.primary) if i == idx else t.paint(str(it["label"]), t.primary)
                else:
                    box = t.paint("[ ]", t.muted)
                    lbl = t.paint(str(it["label"]), t.primary) if i == idx else t.paint(str(it["label"]), t.muted)
                desc = t.paint(f"      {it.get('desc', '')}", t.muted)
                print(f"  {pointer} {box} {lbl}")
                print(desc)
            print()
            print(t.paint("  ↑/↓ navigate · Space toggle · Enter continue · q quit", t.muted))

        lines_per_draw = len(items) * 2 + 2
        render()
        while True:
            key = self.read_key()
            if key in ("q", "Q"):
                raise KeyboardInterrupt
            if key in ("UP", "k"):
                idx = (idx - 1) % len(items)
            elif key in ("DOWN", "j"):
                idx = (idx + 1) % len(items)
            elif key == "SPACE":
                if not items[idx].get("disabled", False):
                    selected[idx] = not selected[idx]
            elif key == "ENTER":
                return selected
            sys.stdout.write(f"\033[{lines_per_draw}A\033[J")
            sys.stdout.flush()
            render()

    def pause_continue(self, message: str = "Press Enter to continue (or q to quit)...") -> str:
        t = self.t
        if not self.interactive:
            return "ENTER"
        print(t.paint(f"  {message}", t.cyan))
        key = self.read_key()
        if key in ("q", "Q"):
            raise KeyboardInterrupt
        return key


# ── Execution Steps ───────────────────────────────────────────────────────────

def run_step_command(
    cmd: Sequence[str],
    cwd: Path | None = None,
    dry_run: bool = False,
    tui: Tui | None = None,
) -> tuple[bool, str]:
    cmd_str = " ".join(str(c) for c in cmd)
    if dry_run:
        if tui:
            print(tui.t.paint(f"    [dry-run] $ {cmd_str}", tui.t.muted))
        return True, f"[dry-run] {cmd_str}"

    env = dict(os.environ)
    env.pop("PYTHONPATH", None)
    if tui:
        print(tui.t.paint(f"    $ {cmd_str}", tui.t.muted))
    try:
        proc = subprocess.run(
            [str(c) for c in cmd],
            cwd=str(cwd) if cwd else None,
            env=env,
            capture_output=True,
            text=True,
        )
        combined = "\n".join(x for x in (proc.stdout.strip(), proc.stderr.strip()) if x)
        if proc.returncode != 0:
            return False, combined or f"Exited with status {proc.returncode}"
        return True, combined
    except OSError as exc:
        return False, str(exc)


def execute_install_plan(plan: InstallPlan, report: EnvironmentReport, tui: Tui) -> list[tuple[str, bool, str]]:
    t = tui.t
    results: list[tuple[str, bool, str]] = []

    steps: list[tuple[str, Callable[[], tuple[bool, str]]]] = []

    # 1. Write gateway.env
    def step_write_env() -> tuple[bool, str]:
        updates = {
            "GRAVITY_WELL_TOKEN": plan.token,
            "GRAVITY_WELL_HOST": plan.host,
            "GRAVITY_WELL_PORT": str(plan.port),
            "GRAVITY_WELL_AGY_BIN": plan.agy_bin,
            "GRAVITY_WELL_DEFAULT_CWD": plan.default_cwd,
            "GRAVITY_WELL_ALLOWED_ROOTS": plan.allowed_roots,
            "GRAVITY_WELL_ACTIONS_ENABLED": "1" if plan.enable_actions else "0",
        }
        if plan.build_web:
            updates["GRAVITY_WELL_WEB_DIST"] = str(plan.web_dir / "dist")
        if plan.dry_run:
            return True, f"[dry-run] Would write {plan.env_file} (0600) with {len(updates)} keys"
        write_env_file(plan.env_file, updates)
        return True, f"Wrote {plan.env_file} (chmod 0600)"

    steps.append(("Write gateway configuration (~/.config/gravity-well/gateway.env)", step_write_env))

    # 2. Python Gateway venv
    if plan.install_gateway:
        def step_install_gateway() -> tuple[bool, str]:
            if report.uv.path:
                ok, out = run_step_command(
                    [report.uv.path, "sync", "--python", sys.executable],
                    cwd=plan.gateway_dir,
                    dry_run=plan.dry_run,
                    tui=tui,
                )
                return ok, "Synced gateway/.venv via uv" if ok else out
            venv_dir = plan.gateway_dir / ".venv"
            ok, out = run_step_command(
                [sys.executable, "-m", "venv", str(venv_dir)],
                cwd=plan.gateway_dir,
                dry_run=plan.dry_run,
                tui=tui,
            )
            if not ok:
                return False, out
            pip_bin = venv_dir / "bin" / "pip"
            ok, out = run_step_command(
                [str(pip_bin), "install", "-e", "."],
                cwd=plan.gateway_dir,
                dry_run=plan.dry_run,
                tui=tui,
            )
            return ok, "Installed gateway/.venv via pip" if ok else out

        steps.append(("Install Python ACP Gateway environment", step_install_gateway))

    # 3. Web App PWA build
    if plan.build_web:
        def step_build_web() -> tuple[bool, str]:
            npm = report.npm.path or shutil.which("npm")
            if not npm:
                return False, "npm not found on PATH"
            lock_file = plan.web_dir / "package-lock.json"
            install_cmd = [npm, "ci"] if lock_file.is_file() else [npm, "install"]
            ok, out = run_step_command(install_cmd, cwd=plan.web_dir, dry_run=plan.dry_run, tui=tui)
            if not ok:
                return False, out
            ok, out = run_step_command([npm, "run", "build"], cwd=plan.web_dir, dry_run=plan.dry_run, tui=tui)
            return ok, f"Built Web SPA into {plan.web_dir / 'dist'}" if ok else out

        steps.append(("Build Gravity Well Web App (React + Vite PWA)", step_build_web))

    # 4. Antigravity CLI Integration (MCP + Assistant Agent)
    if plan.register_mcp or plan.install_assistant_agent:
        def step_agy_integration() -> tuple[bool, str]:
            notes: list[str] = []
            if plan.install_assistant_agent:
                agents_dir = Path.home() / ".gemini" / "antigravity-cli" / "agents"
                agent_file = agents_dir / "assistant.md"
                if plan.dry_run:
                    notes.append(f"[dry-run] Would ensure {agent_file}")
                elif not agent_file.is_file():
                    agents_dir.mkdir(parents=True, exist_ok=True)
                    username = getpass.getuser()
                    agent_file.write_text(build_assistant_agent_markdown(username), encoding="utf-8")
                    os.chmod(agent_file, 0o600)
                    notes.append(f"Created {agent_file}")
                else:
                    notes.append(f"Kept existing {agent_file}")

            if plan.register_mcp:
                venv_py = plan.gateway_dir / ".venv" / "bin" / "python"
                py_bin = str(venv_py) if (venv_py.is_file() or plan.dry_run) else sys.executable
                if not Path(plan.agy_bin).is_file() and not plan.dry_run:
                    return False, f"agy binary not found at {plan.agy_bin}"
                run_step_command(
                    [plan.agy_bin, "mcp", "remove", "gravity-well-actions"],
                    dry_run=plan.dry_run,
                    tui=tui,
                )
                ok, out = run_step_command(
                    [
                        plan.agy_bin,
                        "mcp",
                        "add",
                        "--type",
                        "stdio",
                        "gravity-well-actions",
                        py_bin,
                        "-m",
                        "gravity_well_gateway.actions_mcp",
                    ],
                    dry_run=plan.dry_run,
                    tui=tui,
                )
                if not ok:
                    return False, f"agy mcp add failed: {out}"
                notes.append("Registered MCP server `gravity-well-actions` in agy")

            return True, "; ".join(notes)

        steps.append(("Integrate with Antigravity CLI (MCP & Assistant Agent)", step_agy_integration))

    # 5. Background Service
    if plan.install_service:
        def step_service() -> tuple[bool, str]:
            if report.os_name == "Linux":
                unit_dir = Path(os.environ.get("XDG_CONFIG_HOME") or (Path.home() / ".config")) / "systemd" / "user"
                unit_dest = unit_dir / "gravity-well-gateway.service"
                unit_body = render_systemd_unit(plan)
                if plan.dry_run:
                    return True, f"[dry-run] Would write {unit_dest} and enable/restart service"
                unit_dir.mkdir(parents=True, exist_ok=True)
                unit_dest.write_text(unit_body, encoding="utf-8")
                os.chmod(unit_dest, 0o644)
                ok, out = run_step_command(["systemctl", "--user", "daemon-reload"], tui=tui)
                if not ok:
                    return False, f"Unit written to {unit_dest}, but daemon-reload failed: {out}"
                ok, out = run_step_command(
                    ["systemctl", "--user", "enable", "--now", "gravity-well-gateway.service"],
                    tui=tui,
                )
                if not ok:
                    return False, f"Failed to start service: {out}"
                run_step_command(
                    ["systemctl", "--user", "restart", "gravity-well-gateway.service"],
                    tui=tui,
                )
                linger_note = ""
                if plan.enable_linger and shutil.which("loginctl"):
                    l_ok, _ = run_step_command(["loginctl", "enable-linger", getpass.getuser()], tui=tui)
                    linger_note = " + linger enabled" if l_ok else " (linger skipped)"
                return True, f"Installed & started systemd user service{linger_note}"

            if report.os_name == "Darwin":
                plist_dir = Path.home() / "Library" / "LaunchAgents"
                plist_dest = plist_dir / "us.snakepit.gravitywell.gateway.plist"
                log_dir = Path.home() / "Library" / "Logs" / "GravityWell"
                if plan.dry_run:
                    return True, f"[dry-run] Would write {plist_dest} and load via launchctl"
                plist_dir.mkdir(parents=True, exist_ok=True)
                log_dir.mkdir(parents=True, exist_ok=True)
                plist_dest.write_text(render_launchd_plist(plan), encoding="utf-8")
                run_step_command(["launchctl", "unload", str(plist_dest)], tui=tui)
                ok, out = run_step_command(["launchctl", "load", "-w", str(plist_dest)], tui=tui)
                return ok, f"Loaded LaunchAgent {plist_dest}" if ok else out

            return False, f"Unsupported OS for background service: {report.os_name}"

        steps.append(("Install & start background gateway service", step_service))

    # 6. Tailscale Serve HTTPS
    if plan.configure_tailscale:
        def step_tailscale() -> tuple[bool, str]:
            ts = report.tailscale.path or shutil.which("tailscale")
            if not ts:
                return False, "tailscale CLI not found"
            ok, out = run_step_command(
                [
                    ts,
                    "serve",
                    "--bg",
                    f"--https={plan.port}",
                    f"http://127.0.0.1:{plan.port}",
                ],
                dry_run=plan.dry_run,
                tui=tui,
            )
            if not ok:
                return False, out
            url = (
                f"https://{plan.tailscale_fqdn}:{plan.port}"
                if plan.tailscale_fqdn
                else f"https://<machine>.<tailnet>.ts.net:{plan.port}"
            )
            return True, f"Configured Tailscale Serve → {url}"

        steps.append(("Expose privately over HTTPS via Tailscale Serve", step_tailscale))

    total = len(steps)
    for idx, (label, fn) in enumerate(steps, 1):
        print(f"  {t.paint(f'[{idx}/{total}]', t.bold, t.cyan)} {t.paint(label, t.primary)}")
        t0 = time.monotonic()
        ok, detail = fn()
        elapsed = time.monotonic() - t0
        status = "ok" if ok else "fail"
        print(f"    {tui.badge(status)} {t.paint(detail, t.emerald if ok else t.crimson)} {t.paint(f'({elapsed:.1f}s)', t.muted)}")
        print()
        results.append((label, ok, detail))

    return results


# ── Post-Install Live Verification ────────────────────────────────────────────

def verify_live_gateway(plan: InstallPlan) -> list[CheckResult]:
    if plan.dry_run:
        return [
            CheckResult("Leg 1 · /api/health", "ok", "[dry-run] Skipped live probe"),
            CheckResult("Leg 2 · /api/info", "ok", "[dry-run] Skipped live probe"),
            CheckResult("Leg 3 · Web App SPA /", "ok", "[dry-run] Skipped live probe"),
        ]

    base = f"http://127.0.0.1:{plan.port}"
    checks: list[CheckResult] = []

    # Wait briefly for uvicorn startup
    health_data: dict[str, object] | None = None
    last_err = ""
    for _ in range(12):
        try:
            with urllib.request.urlopen(f"{base}/api/health", timeout=2.0) as resp:
                health_data = json.loads(resp.read().decode("utf-8"))
                break
        except Exception as exc:
            last_err = str(exc)
            time.sleep(0.5)

    if health_data and health_data.get("status") == "ok":
        checks.append(
            CheckResult(
                "Leg 1 · /api/health",
                "ok",
                f"status=ok · proto v{health_data.get('protocol_version')} · agy {health_data.get('agy_version')}",
            )
        )
    else:
        checks.append(
            CheckResult(
                "Leg 1 · /api/health",
                "fail",
                f"Gateway not responding on {base} ({last_err})",
            )
        )
        return checks

    # Leg 2: Authenticated /api/info
    try:
        req = urllib.request.Request(
            f"{base}/api/info",
            headers={"Authorization": f"Bearer {plan.token}"},
        )
        with urllib.request.urlopen(req, timeout=3.0) as resp:
            info_data = json.loads(resp.read().decode("utf-8"))
        checks.append(
            CheckResult(
                "Leg 2 · /api/info (auth)",
                "ok",
                f"Authenticated · host={info_data.get('hostname')} · actions={'on' if (info_data.get('capabilities') or {}).get('actions') else 'off'}",
            )
        )
    except Exception as exc:
        checks.append(CheckResult("Leg 2 · /api/info (auth)", "fail", f"Auth check failed: {exc}"))

    # Leg 3: Web SPA root
    if plan.build_web:
        try:
            with urllib.request.urlopen(f"{base}/", timeout=3.0) as resp:
                body = resp.read(2048).decode("utf-8", errors="ignore")
                if resp.status == 200 and "<html" in body.lower():
                    checks.append(CheckResult("Leg 3 · Web App SPA /", "ok", f"Serving Web PWA at {base}/"))
                else:
                    checks.append(CheckResult("Leg 3 · Web App SPA /", "warn", f"HTTP {resp.status} returned"))
        except Exception as exc:
            checks.append(CheckResult("Leg 3 · Web App SPA /", "fail", f"Web SPA probe failed: {exc}"))

    return checks


# ── Wizard Entrypoint ─────────────────────────────────────────────────────────

def run_wizard(args: argparse.Namespace) -> int:
    repo_root = find_repo_root()
    interactive = not args.yes
    tui = Tui(interactive=interactive)
    t = tui.t
    total_steps = 6

    try:
        # ── Step 1: Pre-Flight Environment Scan ───────────────────────────────
        tui.clear()
        tui.header(
            1,
            total_steps,
            "Pre-Flight Environment & Antigravity CLI Check",
            f"Repo: {repo_root}",
        )
        report = detect_environment(repo_root)

        env_checks = [
            report.agy,
            report.agy_auth,
            report.python,
            report.uv,
            report.node,
            report.npm,
            report.service_mgr,
            report.tailscale,
        ]
        for chk in env_checks:
            name_col = f"{chk.name:<24}"
            print(f"  {tui.badge(chk.status)} {t.paint(name_col, t.bold, t.primary)} {t.paint(chk.detail, t.muted)}")
        print()

        if report.python.status == "fail":
            tui.box(
                "Python 3.11+ Required",
                [t.paint("Install Python 3.11 or newer and re-run ./install.sh.", t.crimson)],
                accent=t.crimson,
            )
            return 1

        if report.agy.status == "fail":
            tui.box(
                "Antigravity CLI (agy) Not Detected",
                [
                    "Gravity Well supervises your local `agy` CLI via `agy acp --stdio`.",
                    "If `agy` is installed in a non-standard directory, you can enter its path in Step 2.",
                    "Otherwise install Google Antigravity CLI, sign in with `agy`, and re-run ./install.sh.",
                ],
                accent=t.amber,
            )
            print()

        if report.existing_env:
            print(
                f"  {t.paint('ℹ', t.cyan)} Found existing config at "
                f"{t.paint(str(report.env_file), t.primary)} — existing values will be pre-filled."
            )
            print()

        tui.pause_continue("Press Enter to configure Gravity Well (or q to quit)...")

        # ── Step 2: Configuration ─────────────────────────────────────────────
        tui.clear()
        tui.header(
            2,
            total_steps,
            "Gateway & Antigravity CLI Configuration",
            "Press Enter to accept defaults shown in [brackets].",
        )

        default_agy = report.agy.path or report.existing_env.get("GRAVITY_WELL_AGY_BIN") or str(Path.home() / ".local" / "bin" / "agy")
        agy_bin = args.agy_bin or tui.prompt_text(
            "Antigravity CLI binary (agy)",
            default=default_agy,
            hint="Absolute path to the official `agy` CLI executable.",
        )

        default_projects = Path.home() / "projects"
        fallback_cwd = str(default_projects if default_projects.is_dir() else Path.home())
        default_cwd = tui.prompt_text(
            "Default workspace directory",
            default=report.existing_env.get("GRAVITY_WELL_DEFAULT_CWD") or fallback_cwd,
            hint="Starting folder for new chat sessions and Agent Studio.",
        )

        allowed_roots = tui.prompt_text(
            "Allowed workspace roots",
            default=report.existing_env.get("GRAVITY_WELL_ALLOWED_ROOTS") or str(Path.home()),
            hint="Colon-separated paths that Gravity Well is allowed to browse/open.",
        )

        default_host = report.existing_env.get("GRAVITY_WELL_HOST") or (
            "127.0.0.1" if report.tailscale_fqdn else "0.0.0.0"
        )
        host = args.host or tui.prompt_text(
            "Gateway bind address",
            default=default_host,
            hint="Use 127.0.0.1 with Tailscale Serve (recommended), or 0.0.0.0 for LAN access.",
        )

        default_port_str = str(args.port or report.existing_env.get("GRAVITY_WELL_PORT") or "9340")
        port_raw = tui.prompt_text("Gateway port", default=default_port_str)
        try:
            port = int(port_raw)
            if not (1 <= port <= 65535):
                raise ValueError
        except ValueError:
            port = 9340

        existing_token = report.existing_env.get("GRAVITY_WELL_TOKEN", "")
        if existing_token and interactive:
            print()
            tok_choice = tui.prompt_select(
                "Gateway Access Token",
                [
                    ("Keep existing token", "Preserve current browser & Android pairings"),
                    ("Rotate token", "Generate a fresh 256-bit bearer token (requires re-pairing)"),
                ],
                default_idx=0,
            )
            if tok_choice == 0:
                token = existing_token
                token_is_existing = True
            else:
                token = secrets.token_urlsafe(32)
                token_is_existing = False
        elif existing_token:
            token = existing_token
            token_is_existing = True
        else:
            token = secrets.token_urlsafe(32)
            token_is_existing = False

        # ── Step 3: Component & Integration Selection ─────────────────────────
        tui.clear()
        tui.header(
            3,
            total_steps,
            "Select Components & Antigravity Integrations",
            "Toggle optional features with Space, then press Enter.",
        )

        can_build_web = bool(report.node.path and report.npm.path and (report.web_dir / "package.json").is_file())
        can_service = report.os_name in ("Linux", "Darwin") and report.service_mgr.status in ("ok", "warn")
        can_tailscale = bool(report.tailscale.path)

        checklist_items: list[dict[str, object]] = [
            {
                "key": "gateway",
                "label": "Install Python ACP Gateway (gateway/.venv)",
                "desc": "FastAPI + WebSocket supervisor for `agy acp --stdio`.",
                "checked": True,
                "disabled": False,
            },
            {
                "key": "web",
                "label": "Build Gravity Well Web App & PWA (web/dist/)",
                "desc": (
                    "React 19 + Vite dark-mode console served directly at / by the gateway."
                    if can_build_web
                    else "Requires Node.js 18+ and npm (not detected on PATH)."
                ),
                "checked": can_build_web and not args.skip_web,
                "disabled": not can_build_web,
            },
            {
                "key": "actions",
                "label": "Enable Proactive Actions & register `gravity-well-actions` MCP in agy",
                "desc": "Sets GRAVITY_WELL_ACTIONS_ENABLED=1, wires MCP tools into `agy`, and adds starter assistant agent.",
                "checked": report.existing_env.get("GRAVITY_WELL_ACTIONS_ENABLED", "1") != "0",
                "disabled": False,
            },
            {
                "key": "service",
                "label": f"Install & start background service ({'systemd --user' if report.os_name == 'Linux' else 'launchd'})",
                "desc": "Runs Gravity Well automatically in the background with auto-restart.",
                "checked": can_service and not args.no_service,
                "disabled": not can_service,
            },
            {
                "key": "tailscale",
                "label": "Configure private HTTPS via Tailscale Serve",
                "desc": (
                    f"Proxies https://{report.tailscale_fqdn or '<host>.ts.net'}:{port} → http://127.0.0.1:{port} (required for Android release APK)."
                    if can_tailscale
                    else "Tailscale CLI not installed on this host."
                ),
                "checked": bool(report.tailscale_fqdn) and args.tailscale,
                "disabled": not can_tailscale,
            },
        ]

        choices = tui.prompt_checklist(checklist_items)
        choice_map = {str(item["key"]): choices[i] for i, item in enumerate(checklist_items)}

        enable_linger = False
        if choice_map["service"] and report.os_name == "Linux" and shutil.which("loginctl") and interactive:
            print()
            linger_idx = tui.prompt_select(
                "Keep gateway running when logged out? (loginctl enable-linger)",
                [
                    ("Yes (Recommended)", "Keeps Web App & scheduled Actions reachable after SSH/desktop logout"),
                    ("No", "Only run while an interactive user session is logged in"),
                ],
                default_idx=0,
            )
            enable_linger = linger_idx == 0

        plan = InstallPlan(
            repo_root=repo_root,
            gateway_dir=report.gateway_dir,
            web_dir=report.web_dir,
            config_dir=report.config_dir,
            env_file=report.env_file,
            agy_bin=agy_bin,
            default_cwd=default_cwd,
            allowed_roots=allowed_roots,
            host=host,
            port=port,
            token=token,
            token_is_existing=token_is_existing,
            install_gateway=choice_map["gateway"],
            build_web=choice_map["web"],
            enable_actions=choice_map["actions"],
            register_mcp=choice_map["actions"],
            install_assistant_agent=choice_map["actions"],
            install_service=choice_map["service"],
            enable_linger=enable_linger,
            configure_tailscale=choice_map["tailscale"],
            tailscale_fqdn=report.tailscale_fqdn,
            dry_run=args.dry_run,
        )

        # ── Step 4: Plan Review ───────────────────────────────────────────────
        tui.clear()
        tui.header(
            4,
            total_steps,
            "Review Installation Plan",
            "DRY-RUN MODE — no files or services will be modified." if plan.dry_run else "Confirm settings before installing.",
        )

        def kv(label: str, value: str) -> str:
            return f"{t.paint(f'{label:<22}', t.muted)} {value}"

        summary_lines = [
            kv("Antigravity CLI:", t.paint(plan.agy_bin, t.primary)),
            kv("Config file:", f"{t.paint(str(plan.env_file), t.primary)} (chmod 0600)"),
            kv("Default workspace:", t.paint(plan.default_cwd, t.primary)),
            kv("Bind endpoint:", t.paint(f"http://{plan.host}:{plan.port}", t.cyan)),
            kv(
                "Access token:",
                t.paint(
                    "Keeping existing token" if plan.token_is_existing else "Minting new 256-bit token",
                    t.emerald,
                ),
            ),
            kv("Gateway venv:", "Yes" if plan.install_gateway else "Skip"),
            kv("Web App (PWA):", "Build web/dist/" if plan.build_web else "Skip"),
            kv(
                "Actions + agy MCP:",
                "Enable + register gravity-well-actions" if plan.enable_actions else "Disabled",
            ),
            kv(
                "Background service:",
                ("Install & start" + (" (+ linger)" if plan.enable_linger else ""))
                if plan.install_service
                else "Skip",
            ),
            kv(
                "Tailscale HTTPS:",
                f"https://{plan.tailscale_fqdn}:{plan.port}"
                if (plan.configure_tailscale and plan.tailscale_fqdn)
                else ("Configure" if plan.configure_tailscale else "Skip"),
            ),
        ]
        tui.box("Summary", summary_lines, accent=t.cyan)
        print()

        if interactive:
            confirm_idx = tui.prompt_select(
                "Proceed with installation?",
                [
                    ("Install now", "Run all selected steps above"),
                    ("Cancel", "Exit without making changes"),
                ],
                default_idx=0,
            )
            if confirm_idx != 0:
                print(t.paint("  Cancelled — no changes were made.", t.amber))
                return 0

        # ── Step 5: Execute Installation ──────────────────────────────────────
        tui.clear()
        tui.header(
            5,
            total_steps,
            "Installing Gravity Well",
            "Running selected setup tasks...",
        )
        results = execute_install_plan(plan, report, tui)
        failures = [r for r in results if not r[1]]

        # ── Step 6: Verification & Pairing Card ───────────────────────────────
        tui.header(
            6,
            total_steps,
            "Verification & Ready to Connect",
            f"Host: {socket.gethostname()}",
        )

        if plan.install_service or not plan.dry_run:
            if plan.install_service or plan.dry_run:
                checks = verify_live_gateway(plan)
                for chk in checks:
                    print(f"  {tui.badge(chk.status)} {t.paint(f'{chk.name:<24}', t.bold, t.primary)} {t.paint(chk.detail, t.muted)}")
                print()

        local_url = f"http://127.0.0.1:{plan.port}"
        ts_url = (
            f"https://{plan.tailscale_fqdn}:{plan.port}"
            if plan.tailscale_fqdn and (plan.configure_tailscale or report.tailscale.status == "ok")
            else None
        )

        masked_token = f"{plan.token[:6]}...{plan.token[-4:]}" if len(plan.token) > 12 else "********"
        shown_token = (
            "(dry-run preview — no token written)"
            if plan.dry_run
            else (plan.token if (args.show_token or not plan.token_is_existing) else masked_token)
        )

        card_lines = [
            f"{t.paint('Local Web App:', t.muted)}      {t.paint(local_url, t.bold, t.cyan)}",
        ]
        if ts_url:
            card_lines.append(
                f"{t.paint('Tailscale HTTPS:', t.muted)}    {t.paint(ts_url, t.bold, t.emerald)}"
            )
        card_lines.extend(
            [
                f"{t.paint('Access Token:', t.muted)}       {t.paint(shown_token, t.bold, t.amber)}",
                f"{t.paint('Token file:', t.muted)}         {plan.env_file}",
                "",
                t.paint("How to connect:", t.bold, t.primary),
                "  1. Open the Web App URL in any browser (or install it as a PWA).",
                "  2. Paste your Access Token above and click 'Run Pre-Flight Check'.",
                "  3. Click 'Save & Connect' — your Antigravity CLI chats are live!",
            ]
        )

        if not plan.install_service:
            card_lines.extend(
                [
                    "",
                    t.paint("Start the gateway manually:", t.bold, t.primary),
                    f"  cd {plan.gateway_dir}",
                    f"  .venv/bin/uvicorn gravity_well_gateway.main:app --host {plan.host} --port {plan.port}",
                ]
            )
        elif report.os_name == "Linux":
            card_lines.extend(
                [
                    "",
                    t.paint("Useful service commands:", t.bold, t.primary),
                    "  systemctl --user status gravity-well-gateway.service",
                    "  systemctl --user restart gravity-well-gateway.service",
                    "  journalctl --user -u gravity-well-gateway.service -f",
                ]
            )

        tui.box(
            "Gravity Well Setup Complete" if not failures else "Setup Finished With Warnings",
            card_lines,
            accent=t.emerald if not failures else t.amber,
        )
        print()

        if interactive and shown_token == masked_token:
            print(t.paint("  Press [s] to reveal full token, or Enter to exit.", t.muted))
            key = tui.read_key()
            if key in ("s", "S"):
                print(f"\n  {t.paint('GRAVITY_WELL_TOKEN:', t.bold, t.amber)} {t.paint(plan.token, t.primary)}\n")

        return 1 if failures else 0

    except KeyboardInterrupt:
        print(f"\n  {t.paint('Installer exited by user.', t.amber)}\n")
        return 130


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="install_tui.py",
        description="Interactive TUI installer for Gravity Well ACP Gateway & Web App.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Preview the full installation plan without modifying files or services.",
    )
    parser.add_argument(
        "-y",
        "--yes",
        action="store_true",
        help="Run non-interactively using detected defaults.",
    )
    parser.add_argument("--agy-bin", default=None, help="Explicit path to Antigravity CLI (agy).")
    parser.add_argument("--host", default=None, help="Gateway bind address (e.g. 127.0.0.1 or 0.0.0.0).")
    parser.add_argument("--port", type=int, default=None, help="Gateway port (default: 9340).")
    parser.add_argument("--skip-web", action="store_true", help="Skip building the Web App (gateway-only).")
    parser.add_argument("--no-service", action="store_true", help="Skip systemd/launchd service installation.")
    parser.add_argument("--tailscale", action="store_true", help="Configure Tailscale Serve HTTPS proxy.")
    parser.add_argument("--show-token", action="store_true", help="Print the full access token in the summary card.")
    parser.add_argument(
        "--pair",
        action="store_true",
        help="Mint and print a 5-minute single-use pairing QR code for an already-running gateway.",
    )
    parser.add_argument(
        "--pair-url",
        default=None,
        help="Public HTTPS URL to encode in the pairing QR code (used with --pair).",
    )
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)
    if args.pair:
        repo_root = Path(__file__).resolve().parents[1]
        venv_python = repo_root / "gateway" / ".venv" / "bin" / "python"
        py_bin = str(venv_python) if venv_python.is_file() else sys.executable
        cmd = [py_bin, "-m", "gravity_well_gateway.pairing"]
        if args.port:
            cmd += ["--local-url", f"http://127.0.0.1:{args.port}"]
        if args.pair_url:
            cmd += ["--public-url", args.pair_url]
        env = dict(os.environ)
        gw_dir = str(repo_root / "gateway")
        env["PYTHONPATH"] = f"{gw_dir}{os.pathsep}{env['PYTHONPATH']}" if env.get("PYTHONPATH") else gw_dir
        return subprocess.run(cmd, env=env, check=False).returncode
    return run_wizard(args)


if __name__ == "__main__":
    raise SystemExit(main())
