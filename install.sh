#!/usr/bin/env bash
set -euo pipefail

# Gravity Well — Interactive TUI Installer Launcher
# Runs the zero-dependency Python 3.11+ TUI setup wizard for the ACP Gateway,
# Web App (PWA), Antigravity CLI (`agy`) MCP integration, background service,
# and optional Tailscale Serve HTTPS proxy.

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PYTHON_BIN="${GRAVITY_WELL_PYTHON_BIN:-}"

if [[ -z "${PYTHON_BIN}" ]]; then
  for cand in python3.13 python3.12 python3.11 python3 /usr/bin/python3; do
    if command -v "${cand}" >/dev/null 2>&1; then
      if "${cand}" -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 11) else 1)' >/dev/null 2>&1; then
        PYTHON_BIN="$(command -v "${cand}")"
        break
      fi
    fi
  done
fi

if [[ -z "${PYTHON_BIN}" ]]; then
  echo "Error: Python 3.11 or newer is required to run the Gravity Well installer." >&2
  echo "Install Python 3.11+ and re-run ./install.sh." >&2
  exit 1
fi

exec env -u PYTHONPATH "${PYTHON_BIN}" "${SCRIPT_DIR}/scripts/install_tui.py" "$@"
