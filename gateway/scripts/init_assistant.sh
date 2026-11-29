#!/usr/bin/env bash
set -euo pipefail

# Idempotent bootstrap for Gravity Well Personal AI Assistant:
# 1. Installs ~/.gemini/antigravity-cli/agents/assistant.md (using OpenKnowledge MCP as persistent memory).
# 2. Registers the local `gravity-well-actions` stdio MCP server in `agy mcp`.
# 3. Prints exact instructions to opt in via GRAVITY_WELL_ACTIONS_ENABLED=1 in gateway.env.

DRY_RUN=0
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN=1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GATEWAY_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
VENV_PY="${GATEWAY_DIR}/.venv/bin/python"
if [[ ! -x "${VENV_PY}" ]]; then
  VENV_PY="$(command -v python3)"
fi

AGY_BIN="${GRAVITY_WELL_AGY_BIN:-$(command -v agy || echo "${HOME}/.local/bin/agy")}"
AGENTS_DIR="${HOME}/.gemini/antigravity-cli/agents"
AGENT_FILE="${AGENTS_DIR}/assistant.md"

read -r -d '' AGENT_CONTENT <<'EOF' || true
---
name: assistant
description: Proactive personal AI assistant with OpenKnowledge persistent memory and Gravity Well Actions control.
---

You are Jason's personal AI assistant running through Google Antigravity and Gravity Well.

## Persistent Memory (OpenKnowledge MCP)
- Use the `open-knowledge` MCP server (`search`, `write`, `edit`, `links`) as your authoritative long-term personal memory.
- Before answering personal, recurring, or project-context questions, search `open-knowledge` for relevant existing notes and preferences.
- When the user asks you to remember a preference, fact, decision, or recurring context, persist or update it cleanly in `open-knowledge` rather than relying on ephemeral conversation history.

## Proactive Action Reports
- Keep scheduled and monitoring reports crisp, scannable, and high-signal Markdown.
- If a scheduled monitor finds nothing noteworthy or no actionable change, respond with ONLY `[SILENT]` so it stays out of the unread Inbox and skips push notifications.
- When an item genuinely needs the user's attention or decision, start the first line with `ATTENTION:` (or `status: attention`) and summarize the issue clearly in one sentence before the details.
- Never print raw secrets, tokens, or API keys in reports.

## Self-Scheduling (Gravity Well Actions MCP)
- When the user asks to set up a recurring job, monitor, one-shot reminder, or check failed actions, use the `gravity-well-actions` MCP tools (`actions_create_job`, `actions_list_jobs`, `actions_update_job`, `actions_run_job`, `actions_list_runs`, `actions_get_issues`).
- Default new scheduled jobs to `model="gemini-3.8-flash"`, `thought_level="low"`, and `permission_policy="auto_sandbox"` to preserve coding quota and maintain sandbox safety.
EOF

echo "=== Gravity Well Assistant Bootstrap ==="
echo "Gateway dir : ${GATEWAY_DIR}"
echo "Python bin  : ${VENV_PY}"
echo "agy bin     : ${AGY_BIN}"
echo "Agent file  : ${AGENT_FILE}"

if [[ "${DRY_RUN}" -eq 1 ]]; then
  echo "[dry-run] Would write ${AGENT_FILE}"
  echo "[dry-run] Would run: ${AGY_BIN} mcp add --type stdio gravity-well-actions ${VENV_PY} -m gravity_well_gateway.actions_mcp"
else
  mkdir -p "${AGENTS_DIR}"
  printf '%s\n' "${AGENT_CONTENT}" > "${AGENT_FILE}"
  chmod 0600 "${AGENT_FILE}"
  echo "Wrote ${AGENT_FILE}"

  if [[ -x "${AGY_BIN}" ]]; then
    "${AGY_BIN}" mcp remove gravity-well-actions >/dev/null 2>&1 || true
    "${AGY_BIN}" mcp add --type stdio gravity-well-actions "${VENV_PY}" -m gravity_well_gateway.actions_mcp
    echo "Registered MCP server: gravity-well-actions"
  else
    echo "Warning: agy binary not found at ${AGY_BIN}; skipping MCP registration."
  fi
fi

cat <<'NEXT'

Next steps to opt in to proactive Actions on this host:
  1. Enable the feature flag in ~/.config/gravity-well/gateway.env:
       echo 'GRAVITY_WELL_ACTIONS_ENABLED=1' >> ~/.config/gravity-well/gateway.env
  2. Restart the gateway service:
       systemctl --user restart gravity-well-gateway.service
  3. Open the Actions tab in Gravity Well on Android and create or voice-schedule your first Action!
NEXT
