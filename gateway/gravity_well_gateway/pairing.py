"""One-time QR code pairing URI builder and compact UTF-8 terminal QR renderer."""

from __future__ import annotations

import argparse
import io
import json
import os
import shutil
import socket
import subprocess
import sys
from typing import Sequence
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from .auth import _parse_env_token
from .config import GatewayConfig, TOKEN_VAR_NAME


def build_pairing_uri(
    base_url: str,
    code: str,
    host_name: str | None = None,
) -> str:
    """Build a `gravitywell://pair?...` URI carrying a single-use pairing code."""
    clean_url = base_url.strip().rstrip("/")
    params: list[tuple[str, str]] = [
        ("url", clean_url),
        ("code", code.strip()),
    ]
    clean_name = (host_name or "").strip()
    if clean_name:
        params.append(("name", clean_name))
    return f"gravitywell://pair?{urlencode(params)}"


def render_terminal_qr(uri: str) -> str:
    """Render a compact UTF-8 half-block QR code for terminal display."""
    try:
        import segno  # type: ignore[import-untyped]

        qr = segno.make(uri, error="m")
        buf = io.StringIO()
        qr.terminal(out=buf, border=2, compact=True)
        return buf.getvalue().rstrip("\n")
    except Exception:
        pass

    qrencode = shutil.which("qrencode")
    if qrencode:
        try:
            proc = subprocess.run(
                [qrencode, "-t", "ANSIUTF8", "-m", "2", uri],
                capture_output=True,
                text=True,
                timeout=5.0,
                check=False,
            )
            if proc.returncode == 0 and proc.stdout.strip():
                return proc.stdout.rstrip("\n")
        except OSError:
            pass
    return ""


def _detect_tailscale_serve_url() -> str | None:
    ts = shutil.which("tailscale")
    if not ts:
        return None
    try:
        proc = subprocess.run(
            [ts, "serve", "status"],
            capture_output=True,
            text=True,
            timeout=5.0,
            check=False,
        )
        if proc.returncode != 0:
            return None
        for line in proc.stdout.splitlines():
            stripped = line.strip()
            if stripped.startswith("https://") and ".ts.net" in stripped:
                return stripped.split()[0].rstrip("/")
    except OSError:
        pass
    return None


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="python -m gravity_well_gateway.pairing",
        description="Mint a 5-minute single-use Gravity Well pairing QR code.",
    )
    parser.add_argument(
        "--local-url",
        default="http://127.0.0.1:9340",
        help="Local gateway URL used to issue the one-time pairing code.",
    )
    parser.add_argument(
        "--public-url",
        default=None,
        help="Reachable HTTPS gateway URL encoded in the QR code (defaults to Tailscale Serve URL).",
    )
    parser.add_argument(
        "--name",
        default=None,
        help="Display name for this host (defaults to system hostname).",
    )
    parser.add_argument(
        "--ttl",
        type=int,
        default=300,
        help="Pairing code TTL in seconds (30-600, default 300).",
    )
    args = parser.parse_args(argv)

    cfg = GatewayConfig.from_env()
    token = (os.environ.get(TOKEN_VAR_NAME) or "").strip() or _parse_env_token(cfg.env_file)
    if not token:
        print(f"Error: {TOKEN_VAR_NAME} not found in environment or {cfg.env_file}", file=sys.stderr)
        return 1

    public_url = (args.public_url or _detect_tailscale_serve_url() or args.local_url).strip().rstrip("/")
    host_name = (args.name or socket.gethostname()).strip()
    issue_endpoint = f"{args.local_url.rstrip('/')}/api/pair/issue"

    body = json.dumps(
        {
            "base_url": public_url,
            "host_name": host_name,
            "ttl_seconds": args.ttl,
        }
    ).encode("utf-8")
    req = Request(
        issue_endpoint,
        data=body,
        method="POST",
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json",
        },
    )
    try:
        with urlopen(req, timeout=10.0) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except Exception as exc:
        print(f"Error: failed to contact gateway at {issue_endpoint}: {exc}", file=sys.stderr)
        return 1

    uri = str(payload.get("uri") or build_pairing_uri(public_url, str(payload["code"]), host_name))
    expires_at = str(payload.get("expires_at") or "")
    ttl_s = int(payload.get("ttl_seconds") or args.ttl)

    print(f"\nGravity Well One-Time Pairing ({host_name} · expires in {ttl_s}s at {expires_at})\n")
    qr_text = render_terminal_qr(uri)
    if qr_text:
        print(qr_text)
        print()
    print(f"Pairing URI: {uri}")
    print("Scan with Gravity Well ('Scan QR Code') or your phone camera. Single-use only.\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
