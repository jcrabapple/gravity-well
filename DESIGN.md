# Gravity Well — Material 3 Expressive Design Specification (`DESIGN.md`)

> **Status:** Implemented (Phases 0–7 Complete — Material 3 Expressive Obsidian)  
> **Stitch Canvas Project:** `Gravity Well — Material 3 Expressive`  
> **Stitch Project ID:** `9437969039374925891`  
> **Canonical Canvas URL:** https://stitch.google.com/projects/9437969039374925891  
> **Legacy Reference:** [`docs/creative/DIRECTION-gravity-well.md`](docs/creative/DIRECTION-gravity-well.md)

*(Note: Stitch Canvas legacy `design-system` resources are disabled while the `canvas` experiment is active; this `DESIGN.md` serves as the canonical design token specification alongside the embedded prompt tokens used across all 7 generated Stitch screens.)*

---

## 1. Stitch Canvas Screens

| # | Screen Title | Stitch Screen ID | Size (px) | Device | Canonical Stitch Canvas URL | Mapped Android Compose Files |
|---|---|---|---|---|---|---|
| 1 | **Chats Hub** | `e02f9573fd8444e9b131f76ba9224611` | 780×2072 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=e02f9573fd8444e9b131f76ba9224611 | `ui/sessions/SessionBrowserScreen.kt`, `ui/sessions/ChatListPreferences.kt`, `ui/shell/AdaptiveShellScreen.kt` |
| 2 | **New Chat Welcome Canvas** | `036e4daafc8d4b278d7b16a1aeb3e460` | 780×1768 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=036e4daafc8d4b278d7b16a1aeb3e460 | `ui/sessions/NewChatWelcomeCanvas.kt` (backed by `NewSessionFormState`) |
| 3 | **Live Chat Console & Unified Dock** | `7c5d2433f6be423fa9fda94c5baeeb54` | 780×1768 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=7c5d2433f6be423fa9fda94c5baeeb54 | `ui/console/SessionConsoleScreen.kt`, `ui/console/ConsoleSubcomponents.kt`, `ui/console/ConsoleMarkdown.kt` |
| 4 | **Approval Gate & Tool Diff** | `861f664d47124de982cc2893a1646507` | 780×1768 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=861f664d47124de982cc2893a1646507 | `ui/console/ConsoleSubcomponents.kt` (`DockedPermissionGateBar`, `ToolGutterStratum`, `DiffPanel`) |
| 5 | **Actions & Workflow Bundles** | `0eab1182eae8412b9c6d58d5f4a0a411` | 780×1768 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=0eab1182eae8412b9c6d58d5f4a0a411 | `ui/actions/ActionsScreen.kt`, `ui/actions/WorkflowBundlesUi.kt`, `ui/actions/ActionEditorSheets.kt` |
| 6 | **Status & Observatory** | `c407867c0a12457eb48398ba8b3f6512` | 780×2256 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=c407867c0a12457eb48398ba8b3f6512 | `ui/observatory/ObservatoryScreen.kt` |
| 7 | **Settings & Agent Studio** | `6d7a930358d648c086e937a3a6518c57` | 780×1768 | `MOBILE` | https://stitch.google.com/projects/9437969039374925891?node-id=6d7a930358d648c086e937a3a6518c57 | `ui/deck/ControlDeckScreen.kt`, `ui/deck/AgentStudioSheet.kt`, `ui/deck/ControlDeckSheets.kt`, `ui/deck/ControlDeckCustomizationsUi.kt` |

Additional Compose surfaces inheriting this same token system during implementation: `ui/components/ExpressiveChrome.kt`, `ui/hosts/HostOnboardingScreen.kt`, `ui/sessions/QuickNoteOverlay.kt`, `ui/sessions/FolderPickerSheet.kt`, `ui/console/VoiceModePanel.kt`, `ui/console/ConsoleSheets.kt`, `ui/console/ConsoleFeatureSheets.kt`, Android home-screen widgets (`res/values/colors.xml`, `res/drawable/widget_*.xml`), and Web PWA CSS variables (`web/src/index.css`).

---

## 2. Core Design Principles

1. **True OLED Obsidian & Tonal Layering:** Replace blue-slate box-in-box borders with a serene `#050608` canvas and borderless tonal surface steps (`#111217` → `#1C1E26` → `#262833`). Reserve whisper-thin `#232631` hairlines strictly for floating chrome, docks, popovers, and inline summary cards.
2. **Monochrome Chrome, Earned Color:** Keep navigation icons, overflow menus, chevrons, tool icons, and timestamps crisp white/slate (`#F3F4F8`, `#A6ADBE`, `#8890A4`). Color is earned strictly by live status, approvals, diff `+/-`, selected states, and destructive actions.
3. **Calm Header & Unified Bottom Dock:**
   - Chat header simplifies to circular tonal `<` and `⋮` buttons flanking a 2-line title + `project · host` subtitle (contextual `Stop` pill appears only while streaming).
   - Steps checklist, queued follow-ups tray, and composer fuse into one `28.dp` expressive bottom capsule (`+` popover menu consolidates attachments, slash commands, mentions, code search, fullscreen editor, and voice call).
4. **Expressive Geometry & Spring Motion:** Generous pill/rounded-card radii (`28.dp` docks & floating pill nav, `24.dp` hero/gate/summary cards, `20.dp` comfortable rows, `14.dp` compact rows, `12.dp` icon boxes), connected `ButtonGroup` segments, morphing `LoadingIndicator`, and `MotionScheme.expressive()` spring physics.
5. **100% Feature Parity:** Zero functionality removed—Quick Notes, External Host Radar (`FLOCK`), Comfortable/Compact density, Agent Studio (4-step builder + AI drafting + For Me / For My Team), Workflow Bundles, Proactive Actions, Voice Mode barge-in, `/btw` side questions, Prompt Jump Stepper, Context Rescue `/compact`, KaTeX + Mermaid, Unified/Word diffs, Swarm board, Brain Artifacts, Permission Rules, MCP OAuth 2.0 PKCE, 3-leg onboarding + QR pairing, 6 home-screen widgets, and tablet two-pane layout (`>=600.dp`) all remain intact.

---

## 3. Hard Theme Invariants

- **`dynamicColor = false` strictly enforced.** Never call `dynamicDarkColorScheme` or `dynamicLightColorScheme`; wallpaper tinting must never leak into curated themes.
- **Zero literal `Color(0x...)` outside `theme/Color.kt`.** All Compose surfaces, gradients, inline code tints, and glow fills read from `GravityWellTheme.colors` or `MaterialTheme.colorScheme`.
- **WCAG 2.2 AA Contrast (`>= 4.5:1` for text).** Every text token clears `4.5:1` across its target surfaces (verified ratios below).
- **Minimum Touch Target (`>= 48.dp`).** All interactive buttons, circular icon buttons, chips, popover rows, and floating nav tabs meet the `48.dp` touch floor.

---

## 4. Theme Presets & Color Tokens

### 4.1 Primary Default: `Obsidian Expressive` (`AppTheme.OBSIDIAN`)

| Token | Hex | Role & M3 Container Slot |
|---|---|---|
| `chassisVoid` | `#050608` | OLED canvas, `background`, `surfaceContainerLowest` |
| `stratumWell` | `#0B0D12` | Recessed code blocks, diff viewports, command wells, logs |
| `stratumBase` | `#111217` | Cards, docks, floating nav bar, `surface`, `surfaceContainerLow` |
| `stratumRaised` | `#1C1E26` | Circular chrome buttons, selector pills, menus, `surfaceContainerHigh` |
| `stratumElevated` | `#262833` | Active elevated surfaces, pressed states, `surfaceContainerHighest` |
| `stratumUser` | `#1C1E26` | Right-aligned borderless user message bubble |
| `inlineCodeBg` | `#141925` | Borderless inline code span background |
| `inlineCodeInk` | `#93B4E8` | Borderless inline code span text (`8.31:1` on `#141925`) |
| `hairline` | `#232631` | Whisper border on floating chrome/docks/summary cards, `outlineVariant` |
| `hairlineStrong` | `#343846` | Focused inputs, active subtle strokes, `outline` |
| `inkPrimary` | `#F3F4F8` | Primary headings, prose, numeric values (`18.44:1` on `#050608`) |
| `inkSecondary` | `#A6ADBE` | Subtitles, metadata, secondary icons (`9.02:1` on `#050608`, `7.40:1` on `#1C1E26`) |
| `inkMuted` | `#8890A4` | Timestamps, placeholders, line numbers (`6.34:1` on `#050608`, `5.85:1` on `#111217`, `5.20:1` on `#1C1E26`, `4.58:1` on `#262833`) |
| `inkInverse` | `#050608` | Ink atop filled primary/amber CTAs (`9.62:1` on `#8AB4F8`, `12.42:1` on `#F6C358`) |
| `signalCyan` (`primary`) | `#8AB4F8` | Calm sky-blue primary accent (`9.62:1` on `#050608`) |
| `signalCyanDim` (`primaryContainer`) | `#192840` | Active nav pill, selected chips/segments (`#8AB4F8` is `7.02:1` on `#192840`) |
| `signalEmerald` | `#6DD58C` | Healthy quota, live dot, diff `+`, completed tool (`11.15:1` on `#050608`) |
| `signalEmeraldDim` | `#0F261A` | Diff `+` row fill, subtle healthy pill (`#6DD58C` is `8.80:1` on `#0F261A`) |
| `signalAmber` | `#F6C358` | Approval gates, warnings, 10–29.9% quota, Quick Notes (`12.42:1` on `#050608`) |
| `signalAmberDim` | `#2B2416` | Approval tag fill, subtle warning tint |
| `signalCrimson` (`error`) | `#F28B82` | Destructive actions, errors, diff `-`, `<10%` quota (`8.49:1` on `#050608`) |
| `signalCrimsonDim` (`errorContainer`) | `#2A1617` | Diff `-` row fill, soft Deny pill (`#F28B82` is `7.17:1` on `#2A1617`) |
| `signalViolet` (`tertiary`) | `#C58AF9` | Thinking reasoning accent, plan mode (`8.09:1` on `#050608`) |
| `signalVioletDim` (`tertiaryContainer`) | `#261B38` | Subtle thinking/redacted tint |

### 4.2 Secondary Presets (Retained)

- **`Antigravity Light` (`AppTheme.ANTIGRAVITY_LIGHT`):** Crisp `#FFFFFF` canvas, `#F8F9FA` low containers, `#F0F4F9` high containers, `#0B57D0` Google Blue primary, `#1F1F1F` / `#444746` / `#5F6368` inks, adopting the same borderless tonal hierarchy and expressive radii.
- **`Classic Slate` (`AppTheme.GRAVITY_WELL`):** Preserves the legacy blue-slate `#0E1117` / `#151A23` / `#1E2533` canvas with electric cyan `#38BDF8` accent for users who prefer the original palette.

---

## 5. Typography Scale

Primary UI font: **Sans-Serif** (`Inter` / system sans). Code, paths, diffs, token counters, quota percentages, and reset countdowns: **Monospace** (`JetBrains Mono` / system monospace) with `fontFeatureSettings = "tnum"`.

| Token | Family | Size / Line Height | Weight | Tracking | Notes |
|---|---|---|---|---|---|
| `displayGreeting` | Sans | `32.sp / 38.sp` | `SemiBold` | `-0.6.sp` | New Chat welcome hero greeting |
| `headlineScreen` | Sans | `26.sp / 32.sp` | `SemiBold` | `-0.4.sp` | Top-level tab headers (`Chats`, `Actions`, `Status`, `Settings`) |
| `displayMetric` | Mono (`tnum`) | `24.sp / 28.sp` | `SemiBold` | `-0.5.sp` | Quota percentages, vitals headline |
| `headlineSection` | Sans | `20.sp / 26.sp` | `SemiBold` | `-0.3.sp` | Sheet & dialog titles |
| `titleBar` | Sans | `16.sp / 22.sp` | `SemiBold` | `0.sp` | Chat titles, card headers |
| `bodyProse` | Sans | `15.5.sp / 23.sp` | `Normal` | `0.sp` | Streaming Markdown prose, user prompts |
| `bodyCompact` | Sans | `13.5.sp / 19.sp` | `Normal` | `0.sp` | Previews, settings descriptions, compact rows |
| `labelUi` | Sans | `13.sp / 18.sp` | `Medium` | `0.1.sp` | Buttons, chips, menu items |
| `labelSmallUi` | Sans | `11.5.sp / 15.sp` | `Medium` | `0.15.sp` | Nav labels, timestamps, metadata pills |
| `labelTelemetry` | Mono (`tnum`) | `11.sp / 14.sp` | `Medium` | `0.5.sp` | Uppercase telemetry tags |
| `monoCode` | Mono (`tnum`) | `12.5.sp / 18.5.sp` | `Normal` | `0.sp` | Code blocks, diffs, command previews, logs |
| `monoMicro` | Mono (`tnum`) | `11.sp / 15.sp` | `Medium` | `0.2.sp` | Line numbers, countdowns, diff `+/-` counts |

---

## 6. Expressive Shapes & Motion

### Shape Tokens (`GravityWellShapes`)
- `dock = 28.dp` — Unified chat bottom dock, floating phone pill navigation bar
- `sheetTop = (28, 28, 0, 0).dp` — Modal bottom sheets
- `cardExpressive = 24.dp` — Quota hero cards, Approval Gate card, Files Changed summary card, Agent Studio preview card, grouped settings list outer corners
- `userBubble = (24, 24, 24, 8).dp` — Right-aligned user message bubble
- `cardRow = 20.dp` — Comfortable chat/action/vitals cards, expanded tool/thought cards
- `compactRow = 14.dp` — Compact chat rows, recessed command wells
- `iconBox = 12.dp` — Rounded-square icons (Files Changed `<>`, Workflow Bundles, Agent avatars)
- `inlineCode = 6.dp` — Borderless inline Markdown code spans
- `pill = 999.dp` — Host pill, filter chips, nav active indicator, outer ends of connected `ButtonGroup` (`4.dp` inner splits)

### Motion (`MotionScheme.expressive()`)
- Spring-based transitions for floating nav indicator, connected `ButtonGroup` selection, bottom dock `steps` / `queue` drawer expansion (`animateContentSize`), and tool/thought card expand/collapse.
- Morphing Material 3 Expressive `LoadingIndicator` for active tool calls, pending streams, and onboarding pre-flight legs.
- Active dependencies: `androidx.compose.material3:material3:1.5.0`, `compose-ui:1.13.1`, `compileSdk 37.2`, paired with shared expressive primitives in `ui/components/ExpressiveChrome.kt`.

---

## 7. Anti-Patterns Refused

- **No box-in-box borders:** Never stack `1.dp` strokes around every card, chip, search field, and button.
- **No rainbow icon menus:** Overflow menus and navigation chrome stay monochrome except semantic destructive items (`Delete`) and active live status indicators.
- **No dynamic wallpaper bleed:** `dynamicColor = false` always.
- **No center-blocking permission modals:** Approval and question gates dock cleanly above the composer so diffs stay scrollable.
- **No circular donut quota charts:** Keep calibrated continuous linear fuel bars with 25%/50%/75% ticks and tabular `tnum` percentages.
- **No exposed destructive actions on cards:** Keep delete/archive actions tucked inside clean rounded `⋮` menus.
