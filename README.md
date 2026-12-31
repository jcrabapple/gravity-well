# Gravity Well

Native Android chat client and self-hosted ACP gateway for **Google Antigravity (`agy`)**.

**Website:** [jcrabapple.com/gravity-well](https://jcrabapple.com/gravity-well/) · **Latest Release:** [v4.2.0](https://github.com/jcrabapple/gravity-well/releases/tag/v4.2.0)

Gravity Well pairs a clean, dark-mode Jetpack Compose Android app (`android/`) with a lightweight Python FastAPI/WebSocket gateway (`gateway/`) that supervises `agy acp --stdio` sessions on your Linux workstation—so you can chat with Antigravity, design custom agents in **Agent Studio**, install or export one-tap **Workflow Bundles**, run proactive scheduled Actions, approve tool executions, review diffs, attach files, monitor quotas, and manage MCP servers, skills, rules, and plugins from your phone or tablet.

## Highlights

- **Material 3 Expressive (`Obsidian`) UI:** Default **Obsidian** OLED palette (`#050608` canvas, borderless tonal surfaces, sky-blue accents) alongside **Classic Slate**, **Antigravity Dark**, and **Antigravity Light** across Android, all 6 home-screen widgets, and the Web PWA — featuring a detached floating pill navigation bar on phones, adaptive tablet two-pane layout (`>=600dp`), full-screen **New Chat** welcome canvas, unified bottom dock (Steps + Queue + Composer), inline `Files Changed` cards, right-aligned user bubbles, streaming Markdown with code copy, collapsible Thinking/Tool cards with Unified/Word diffs, and **Comfortable/Compact** Chats density.
- **Agent Studio (Visual Agent Builder & AI Drafting):** Guided 4-step studio for creating **For Me** (personal) or **For My Team** (repository `.agents/agents/`) custom agents with 12 icons, 5 accent colors, live card preview, 1-tap starter templates, **Draft instructions with AI** (read-only sandboxed Gemini Helium drafting), attached folders/Skills/Rules/MCP tools, launch defaults, tap-to-open `?` tooltips, and a first-class **Agent** picker in New Chat.
- **Workflow Bundles (`Actions → Bundles`):** One-tap curated role packs (*Personal Assistant*, *Release & DevOps Helper*, *Code Reviewer & Auditor*, *Android & Kotlin Dev*, *Research & Docs Writer*) combining agents, skills, rules, plugins, and optional paused starter Action jobs, plus **Pack My Setup** custom bundles and 1-tap **Export as `agy` plugin** (`plugin.json`).
- **Opt-In Proactive Actions (Personal Assistant):** Optional gateway scheduler (`GRAVITY_WELL_ACTIONS_ENABLED=1`) with **Inbox / Jobs / Bundles / Issues** views, cron & one-shot timers, zero-token pre-flight gates, quota-floor guardrails, `auto_sandbox` default ACP execution, `[SILENT]` noise suppression, unified diff vs previous run, one-tap **Continue in Chat**, native Gravity Well Android notifications (live WebSocket + periodic background sync), and conversational self-scheduling via `gravity-well-actions` MCP + OpenKnowledge memory.
- **Quick Notes & Reminders:** Capture thoughts from the Chats hub with 1h–24h scheduled local reminders (`AlarmManager`), snooze/copy controls, and one-tap **Start Chat** from any note.
- **Antigravity CLI Parity Tools:** In-chat Git working-tree diff review & actions, ripgrep workspace full-text code search, non-blocking `/btw` side questions, subagent/Swarm board inspection, host folder picker, and Settings management for Skills, Rules, Hooks, Projects, and Plugin discovery.
- **Voice Mode & Redesigned Composer:** Hands-free two-way Voice Mode with tap-to-interrupt barge-in, speech-to-text dictation, `@file` autocomplete, `/` slash commands, magic-byte file attachments (`<=10 MiB`), and follow-up queue with reorder/edit/`Send now`.
- **Non-blocking Approval & Question Cards:** Tool permissions (`Allow once`, `Always allow in project`, `Deny`) and `elicitation/create` questions dock directly above the composer so you can keep scrolling and reading diffs.
- **Status, Widgets & Ecosystem Controls:** Live usage quota gauges with reset countdowns, 6 Android home-screen widgets (**Quick Launch**, **Live Sessions**, **Actions Inbox**, **Host Vitals**, **Gemini Quota**, and **Claude & GPT Quota**), host vitals, active host session radar (`FLOCK`-verified), confirm-gated `agy update`, redacted log/crash viewer, MCP servers (with OAuth 2.0 + PKCE), plugins, custom agents, and revocable project permission rules.

## Screenshots

| Chats | Live Chat & Approvals | Agent Studio |
| :---: | :---: | :---: |
| <img src="docs/screenshots/chats.png" alt="Gravity Well Chats list with 4-tab navigation, Quick Notes, and host radar" width="240" /> | <img src="docs/screenshots/chat.png" alt="Gravity Well live chat with Kotlin code block, docked approval card, and Voice composer" width="240" /> | <img src="docs/screenshots/agent-studio.png" alt="Gravity Well Agent Studio visual builder with live preview, icons, colors, and For Me / For My Team scope" width="240" /> |

| Workflow Bundles | Proactive Actions | Status & Quotas |
| :---: | :---: | :---: |
| <img src="docs/screenshots/bundles.png" alt="Gravity Well Workflow Bundles catalog with curated role packs and Pack setup" width="240" /> | <img src="docs/screenshots/actions.png" alt="Gravity Well Proactive Actions Inbox with diff badges and scheduled digests" width="240" /> | <img src="docs/screenshots/status.png" alt="Gravity Well Status with 5-hour and weekly quota gauges and AI Credits" width="240" /> |

| Settings & MCP | Gemini Quota Widget | Claude & GPT Widget |
| :---: | :---: | :---: |
| <img src="docs/screenshots/settings.png" alt="Gravity Well Settings and MCP servers with OAuth status and redacted credentials" width="240" /> | <img src="docs/screenshots/widget-gemini.png" alt="Gemini Models home-screen quota widget" width="240" /> | <img src="docs/screenshots/widget-third-party.png" alt="Claude and GPT home-screen quota widget" width="240" /> |

---

## Repository Structure

```text
gravity-well/
├── install.sh    # Interactive TUI installer (Gateway + Web App + Antigravity CLI setup)
├── scripts/      # TUI installer implementation (install_tui.py)
├── web/          # Cross-platform React 19 + Vite Web App / PWA (served by gateway at /)
├── android/      # Native Kotlin + Jetpack Compose Android client (us.snakepit.gravitywell)
├── gateway/      # Self-hosted Python FastAPI/Uvicorn ACP gateway (port 9340)
└── docs/         # Wire contract (API.md), engineering spec (SPEC.md), ops runbook (RUNBOOK.md)
```

---

## Quick Start: Interactive TUI Installer (Gateway + Web App + `agy` Integration)

### Prerequisites

- Linux or macOS host with **Google Antigravity CLI (`agy`)** installed and authenticated (e.g., `~/.local/bin/agy`).
- **Python 3.11+** and [`uv`](https://docs.astral.sh/uv/) (or standard `venv` + `pip`).
- **Node.js 18+ & npm** to build the cross-platform Web App / PWA (`web/dist/`).
- An HTTPS reverse proxy such as **Tailscale Serve** (recommended) for private HTTPS/WSS access from browsers and the Android release APK (`usesCleartextTraffic="false"`).

### Option A: Interactive TUI Installer (Recommended)

```bash
git clone https://github.com/jcrabapple/gravity-well.git
cd gravity-well

# Launch the guided TUI wizard (checks agy/Python/Node/Tailscale, configures gateway.env,
# builds web/dist/, registers gravity-well-actions MCP in agy, installs systemd/launchd,
# configures Tailscale Serve HTTPS, and runs a 3-leg live verification check)
./install.sh

# Preview everything without changing files or services:
./install.sh --dry-run

# Non-interactive install using detected defaults:
./install.sh --yes
```

### Option B: Headless `systemd --user` Script (Gateway Only)

```bash
git clone https://github.com/jcrabapple/gravity-well.git
cd gravity-well

# Preview what the installer will configure
./gateway/scripts/install_service.sh --dry-run

# Create venv, mint ~/.config/gravity-well/gateway.env (0600) with a random token,
# install ~/.config/systemd/user/gravity-well-gateway.service, and start it
./gateway/scripts/install_service.sh
```

Useful service commands:
```bash
systemctl --user status gravity-well-gateway.service
journalctl --user -u gravity-well-gateway.service -f
systemctl --user restart gravity-well-gateway.service

# Optional: keep running when logged out
loginctl enable-linger "$USER"
```

### Option C: Run Manually

```bash
cd gravity-well/gateway
env -u PYTHONPATH uv sync
env -u PYTHONPATH uv run uvicorn gravity_well_gateway.main:app --host 127.0.0.1 --port 9340
```

On first launch, if `~/.config/gravity-well/gateway.env` does not exist, the gateway automatically creates it (`chmod 0600`) with a fresh 256-bit `GRAVITY_WELL_TOKEN`. See [`gateway/gateway.env.example`](gateway/gateway.env.example) for optional environment variables (`GRAVITY_WELL_AGY_BIN`, `GRAVITY_WELL_DEFAULT_CWD`, `GRAVITY_WELL_ALLOWED_ROOTS`, `GRAVITY_WELL_HOST`, `GRAVITY_WELL_PORT`).

### Verify the Gateway Locally

```bash
# Unauthenticated health probe
curl -fsS http://127.0.0.1:9340/api/health

# Authenticated info probe
(
  set -a
  . ~/.config/gravity-well/gateway.env
  set +a
  curl -fsS -H "Authorization: Bearer ${GRAVITY_WELL_TOKEN}" http://127.0.0.1:9340/api/info
)
```

### Expose Over HTTPS/WSS with Tailscale Serve (Recommended)

Release builds of the Android app require TLS (`https://` / `wss://`). Tailscale Serve gives your gateway a valid HTTPS endpoint privately inside your tailnet without opening public firewall ports:

```bash
tailscale serve --bg http://127.0.0.1:9340
tailscale serve status
```

Your gateway URL will be `https://<machine>.<tailnet>.ts.net`.

---

## Installing & Pairing the Android App (`android/`)

### Install the APK

1. Download the latest `gravity-well-v*.apk` from [GitHub Releases](https://github.com/jcrabapple/gravity-well/releases), or build it from source:
   ```bash
   cd android
   ./gradlew :app:testDebugUnitTest :app:assembleRelease
   # Output: android/app/build/outputs/apk/release/app-release.apk
   ```
2. Install on your Android device (Android 8.0 / API 26+):
   - Sideload the APK directly on-device, **or**
   - Install via ADB: `adb install -r gravity-well-v4.2.0.apk`

### Pair With Your Gateway

1. Copy `GRAVITY_WELL_TOKEN` from `~/.config/gravity-well/gateway.env` on your host.
2. Open **Gravity Well** on Android and enter:
   - **Host name:** e.g. `workstation` (optional — defaults to host's hostname)
   - **Gateway URL:** `https://<machine>.<tailnet>.ts.net`
   - **Access token:** your `GRAVITY_WELL_TOKEN`
3. Tap **Test connection** to run the 3-step verification (`Server & TLS`, `Authentication & capabilities`, `Live chat stream`), then tap **Save & connect**.

Tokens are encrypted at rest in `AndroidKeyStore` (`AES/GCM/NoPadding`, random 12-byte IV) and are never stored in SQLite.

---

## Running Tests

### Gateway (Unit + Live Loopback E2E)

```bash
cd gateway
env -u PYTHONPATH uv run pytest -v
```

### Android Unit Tests

```bash
cd android
./gradlew :app:testDebugUnitTest
```

---

## Sanctioned Antigravity Integration Posture

Gravity Well interacts exclusively with the official unmodified `agy` CLI binary via `agy acp --stdio` (Agent Client Protocol JSON-RPC 2.0) and documented CLI subcommands (`models`, `agents`, `mcp`, `plugin`, `remote-control`, `update`, `-p /usage --output-format json`), plus read-only (`?mode=ro`) inspection of `~/.gemini/antigravity-cli/` conversation summaries, brain artifacts, logs, and presence markers. Child processes run with `shell=False` and a scrubbed allowlisted environment (`ANTIGRAVITY_ENV_STRICT=1`). It never reads, extracts, or proxies Google OAuth credentials or calls private backend APIs directly.

### Intended Use (Personal Single-User Thin Client & Opt-In Personal Assistant)

Gravity Well is intended strictly as a **single-user personal thin client** for driving your own local `agy acp` sessions (for example, from your phone over a private Tailscale tailnet). Do not expose or host the gateway as a multi-user web service or share/pool personal Antigravity accounts across users.

Proactive scheduled **Actions** are **disabled by default** (`GRAVITY_WELL_ACTIONS_ENABLED=0`) and are designed for low-frequency personal workflows protected by zero-token pre-flight gates, `auto_sandbox` limits, and quota-floor guardrails—not unattended high-frequency loops. Always review and follow Google Antigravity's Terms of Service and quota policies for your account tier (consider API key or Vertex billing for heavy automation).

To opt in on your personal host and register the optional OpenKnowledge-backed `assistant` agent + `gravity-well-actions` MCP server:

```bash
./gateway/scripts/init_assistant.sh --dry-run
./gateway/scripts/init_assistant.sh
```

## Documentation

- Operations, signing & deployment runbook: [`docs/RUNBOOK.md`](docs/RUNBOOK.md)
- Canonical wire contract: [`docs/API.md`](docs/API.md)
- Engineering specification: [`docs/SPEC.md`](docs/SPEC.md)
- UI/UX creative direction: [`docs/creative/DIRECTION-gravity-well.md`](docs/creative/DIRECTION-gravity-well.md)

## License

MIT License. See [`LICENSE`](LICENSE) for details.
