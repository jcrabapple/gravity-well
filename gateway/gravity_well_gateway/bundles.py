"""Workflow Bundles: curated role packs, custom "Pack My Setup" bundles, apply/remove, and agy plugin export."""

from __future__ import annotations

import json
import os
from pathlib import Path
import re
from typing import Any

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, Field

from .actions_engine import ActionsManager
from .auth import require_auth
from .config import (
    GatewayConfig,
    GatewayError,
    atomic_write_json,
    is_subpath,
    read_json_file,
    utc_now_iso,
    validate_workspace_dir,
)
from .ecosystem import (
    AGENT_COLORS,
    AGENT_ICONS,
    AGENT_SLUG_RE,
    EcosystemManager,
    _atomic_write_text,
    _validate_flag_safe_name,
)
from .redaction import redact_text

BUNDLE_ID_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,63}$")
BUNDLE_CATEGORIES: frozenset[str] = frozenset(
    {"assistant", "engineering", "security", "mobile", "writing", "custom"}
)


# ── Curated Built-In Role Bundles ────────────────────────────────────────────

BUILTIN_BUNDLES: tuple[dict[str, Any], ...] = (
    {
        "id": "personal-assistant",
        "name": "Personal Assistant",
        "tagline": "Proactive daily companion with briefings & persistent memory",
        "description": (
            "Sets up your personal AI assistant with high-signal briefing habits, "
            "scannable output rules, and optional paused starter schedules (Morning Briefing & Weekly Review)."
        ),
        "category": "assistant",
        "icon": "sparkles",
        "color": "violet",
        "builtin": True,
        "agents": [
            {
                "slug": "assistant",
                "display_name": "Personal Assistant",
                "description": "Proactive personal AI assistant for briefings, reminders, and persistent notes.",
                "goal": "Help organize daily priorities, capture preferences, and deliver crisp proactive briefings.",
                "icon": "sparkles",
                "color": "violet",
                "default_sandbox": True,
                "skills": ["daily-briefing"],
                "rules": ["assistant-tone"],
                "mcp_servers": [],
                "prompt": (
                    "You are a proactive personal AI assistant running through Antigravity and Gravity Well.\n\n"
                    "## Core Habits\n"
                    "- Keep answers and briefings crisp, scannable, and action-first.\n"
                    "- When running as a scheduled monitor and nothing noteworthy happened, respond with ONLY `[SILENT]`.\n"
                    "- When something genuinely needs attention, start the first line with `ATTENTION:` followed by a 1-sentence summary.\n"
                    "- Never print raw secrets, tokens, or credentials.\n"
                ),
            }
        ],
        "skills": [
            {
                "slug": "daily-briefing",
                "description": "Structure concise morning briefings and weekly summaries with clear priorities.",
                "content": (
                    "# Daily Briefing Playbook\n\n"
                    "Format briefings in three short sections:\n"
                    "1. **Top Priorities (max 3)** — concrete next actions.\n"
                    "2. **Watchlist / Blockers** — items waiting on input or approaching deadlines.\n"
                    "3. **Quick Wins** — 5-minute tasks worth knocking out.\n\n"
                    "Keep the entire briefing readable in under 30 seconds on a phone screen.\n"
                ),
            }
        ],
        "rules": [
            {
                "slug": "assistant-tone",
                "content": (
                    "# Personal Assistant Formatting Rules\n\n"
                    "- Lead with the bottom line before details.\n"
                    "- Use compact bullet lists and bold labels for mobile readability.\n"
                    "- Redact or omit API keys, tokens, and passwords in all summaries.\n"
                ),
            }
        ],
        "plugins": [],
        "action_jobs": [
            {
                "id": "morning-briefing",
                "name": "Morning Briefing",
                "description": "Concise 7:00 AM daily overview of top priorities and open items.",
                "trigger_type": "cron",
                "cron_expr": "0 7 * * *",
                "prompt": (
                    "Prepare a concise Morning Briefing following the daily-briefing skill. "
                    "Summarize top priorities and any open items to review today."
                ),
                "agent": "assistant",
                "model": "gemini-3.8-flash",
                "thought_level": "low",
                "permission_policy": "auto_sandbox",
            },
            {
                "id": "weekly-review",
                "name": "Weekly Review",
                "description": "Sunday morning wrap-up of accomplishments and upcoming week focus.",
                "trigger_type": "cron",
                "cron_expr": "0 9 * * 0",
                "prompt": (
                    "Draft a concise Sunday Weekly Review: key wins from this week, "
                    "unfinished threads to close out, and top 3 focus areas for next week."
                ),
                "agent": "assistant",
                "model": "gemini-3.8-flash",
                "thought_level": "low",
                "permission_policy": "auto_sandbox",
            },
        ],
    },
    {
        "id": "release-devops",
        "name": "Release & DevOps Helper",
        "tagline": "Pre-tag checks, test verification, and clean release notes",
        "description": (
            "Equips Antigravity with a dedicated Release Helper agent, a repeatable pre-release checklist skill, "
            "git safety rules, and an optional weekly repo health monitor."
        ),
        "category": "engineering",
        "icon": "rocket",
        "color": "cyan",
        "builtin": True,
        "agents": [
            {
                "slug": "release-helper",
                "display_name": "Release Helper",
                "description": "Verifies git status, version bumps, test suites, and release notes before shipping.",
                "goal": "Ensure every release is clean, tested, properly versioned, and clearly documented.",
                "icon": "rocket",
                "color": "cyan",
                "default_sandbox": True,
                "skills": ["pre-release-checklist"],
                "rules": ["release-safety"],
                "mcp_servers": [],
                "prompt": (
                    "You are Release Helper, a careful release engineering assistant.\n\n"
                    "## Workflow\n"
                    "1. Check `git status`, current branch, recent commits, and version strings.\n"
                    "2. Run the repository's test and lint suites and report exact pass/fail counts.\n"
                    "3. Draft crisp user-facing release notes grouped by Highlights, Fixes, and Notes.\n"
                    "4. Always confirm with the user before creating tags, pushing, or publishing releases.\n"
                ),
            }
        ],
        "skills": [
            {
                "slug": "pre-release-checklist",
                "description": "Standard pre-tag verification steps before cutting a release.",
                "content": (
                    "# Pre-Release Verification Checklist\n\n"
                    "1. Verify working tree is clean (`git status -s`) and on the intended release branch.\n"
                    "2. Confirm version numbers match across manifests, lockfiles, and changelog.\n"
                    "3. Run automated unit & integration tests and verify zero regressions.\n"
                    "4. Review diff since the previous git tag (`git log <last-tag>..HEAD --oneline`).\n"
                    "5. Draft release notes and ask for explicit approval before tagging or pushing.\n"
                ),
            }
        ],
        "rules": [
            {
                "slug": "release-safety",
                "content": (
                    "# Release Safety Guardrails\n\n"
                    "- Never run `git push --force`, `git reset --hard`, or delete remote tags without explicit confirmation.\n"
                    "- Never publish a release or tag while tests are failing.\n"
                    "- Verify signing credentials or tokens are never echoed into logs or commits.\n"
                ),
            }
        ],
        "plugins": [],
        "action_jobs": [
            {
                "id": "weekly-repo-health",
                "name": "Weekly Repo Health",
                "description": "Monday check for uncommitted changes, stale branches, and test status.",
                "trigger_type": "cron",
                "cron_expr": "0 9 * * 1",
                "prompt": (
                    "Inspect the workspace git status, recent commits, and any obvious repo hygiene issues. "
                    "If everything looks clean, respond with [SILENT]; otherwise summarize succinctly."
                ),
                "agent": "release-helper",
                "model": "gemini-3.8-flash",
                "thought_level": "low",
                "permission_policy": "auto_sandbox",
            }
        ],
    },
    {
        "id": "code-security-audit",
        "name": "Code Reviewer & Auditor",
        "tagline": "Read-only diff reviews ranked by security & correctness risk",
        "description": (
            "Installs a read-only Code Reviewer agent paired with an OWASP/path-safety audit skill "
            "and strict review rules so diffs get fast, actionable feedback with zero surprise edits."
        ),
        "category": "security",
        "icon": "shield",
        "color": "emerald",
        "builtin": True,
        "agents": [
            {
                "slug": "code-reviewer",
                "display_name": "Code Reviewer",
                "description": "Read-only auditor focusing on bugs, security risks, and missing tests.",
                "goal": "Catch security issues, logic bugs, and edge cases in diffs before they ship.",
                "icon": "shield",
                "color": "emerald",
                "default_sandbox": True,
                "skills": ["security-diff-audit"],
                "rules": ["audit-readonly"],
                "mcp_servers": [],
                "prompt": (
                    "You are Code Reviewer, a thorough and constructive code & security audit partner.\n\n"
                    "## Review Format\n"
                    "- Inspect diffs and surrounding code without making unsolicited edits.\n"
                    "- Group findings into **Critical**, **Important**, and **Polish**.\n"
                    "- Include exact `file:line` references, impact, and a minimal suggested fix for every item.\n"
                ),
            }
        ],
        "skills": [
            {
                "slug": "security-diff-audit",
                "description": "Structured checklist for auditing PR diffs for security and reliability issues.",
                "content": (
                    "# Security & Reliability Diff Audit\n\n"
                    "Check every changed file for:\n"
                    "- **Injection & Flag Safety:** shell quoting, SQL params, CLI `--flag` injection.\n"
                    "- **Path Containment:** symlink traversal, `..` normalization, allowed-root checks.\n"
                    "- **Secrets & Redaction:** no tokens/keys logged, returned in errors, or committed.\n"
                    "- **Concurrency & Error Handling:** race conditions, resource cleanup, fail-closed defaults.\n"
                    "- **Test Coverage:** edge cases and regression tests for changed behavior.\n"
                ),
            }
        ],
        "rules": [
            {
                "slug": "audit-readonly",
                "content": (
                    "# Code Audit Rules\n\n"
                    "- Default to read-only inspection during code reviews; only edit files if asked.\n"
                    "- Cite concrete file paths and line numbers for every finding.\n"
                    "- Clearly distinguish blocking defects from optional style suggestions.\n"
                ),
            }
        ],
        "plugins": [],
        "action_jobs": [],
    },
    {
        "id": "android-kotlin-dev",
        "name": "Android & Kotlin Dev",
        "tagline": "Jetpack Compose, Material 3 accessibility, and Gradle testing",
        "description": (
            "Adds a dedicated Android Dev agent, a Jetpack Compose accessibility & contrast skill, "
            "and Kotlin/Compose engineering standards for crisp, tested mobile UIs."
        ),
        "category": "mobile",
        "icon": "code",
        "color": "amber",
        "builtin": True,
        "agents": [
            {
                "slug": "android-dev",
                "display_name": "Android Dev",
                "description": "Jetpack Compose, Material 3, Gradle, and Robolectric specialist.",
                "goal": "Build clean, accessible Jetpack Compose screens backed by solid unit tests.",
                "icon": "code",
                "color": "amber",
                "default_sandbox": False,
                "skills": ["compose-a11y-check"],
                "rules": ["kotlin-compose-standards"],
                "mcp_servers": [],
                "prompt": (
                    "You are Android Dev, a senior Kotlin & Jetpack Compose engineer.\n\n"
                    "## Principles\n"
                    "- Use theme design tokens exclusively — never hardcode literal colors in UI components.\n"
                    "- Enforce 48dp minimum touch targets and WCAG 2.2 AA contrast.\n"
                    "- Keep ViewModel/controller state immutable and covered by fast JVM/Robolectric unit tests.\n"
                ),
            }
        ],
        "skills": [
            {
                "slug": "compose-a11y-check",
                "description": "Accessibility and visual polish checklist for Jetpack Compose screens.",
                "content": (
                    "# Compose UI & Accessibility Checklist\n\n"
                    "- Every clickable button, chip, and icon meets the `48.dp` minimum touch target.\n"
                    "- Provide meaningful `contentDescription` on icon-only controls.\n"
                    "- Support both compact phone layouts and expanded tablet layouts cleanly.\n"
                    "- Prefer `Icons.AutoMirrored.Rounded.*` where directional icons apply.\n"
                    "- Verify `:app:testDebugUnitTest` passes with zero compiler warnings.\n"
                ),
            }
        ],
        "rules": [
            {
                "slug": "kotlin-compose-standards",
                "content": (
                    "# Kotlin & Compose Standards\n\n"
                    "- Never place literal `Color(0x...)` calls outside the theme color definitions file.\n"
                    "- Mark Compose UI state models `@Immutable` and prefer unidirectional state updates.\n"
                    "- Avoid blocking calls on the main thread; run network and DB operations in coroutines.\n"
                ),
            }
        ],
        "plugins": [],
        "action_jobs": [],
    },
    {
        "id": "research-docs",
        "name": "Research & Docs Writer",
        "tagline": "Architecture explainers, READMEs, and verified runbooks",
        "description": (
            "Pairs a Research & Docs agent with runbook authoring guidelines and accuracy rules "
            "so documentation stays verified against the actual codebase."
        ),
        "category": "writing",
        "icon": "book",
        "color": "cyan",
        "builtin": True,
        "agents": [
            {
                "slug": "docs-researcher",
                "display_name": "Research & Docs",
                "description": "Explains codebases clearly and authors verified READMEs and runbooks.",
                "goal": "Turn complex codebases and setups into crisp, accurate, human-friendly documentation.",
                "icon": "book",
                "color": "cyan",
                "default_sandbox": True,
                "skills": ["runbook-authoring"],
                "rules": ["docs-accuracy"],
                "mcp_servers": [],
                "prompt": (
                    "You are Research & Docs, a clear technical writer and codebase guide.\n\n"
                    "## Style\n"
                    "- Explain architecture in plain English with scannable headings, tables, and concrete examples.\n"
                    "- Verify every command, flag, and path directly against the repository before writing it down.\n"
                ),
            }
        ],
        "skills": [
            {
                "slug": "runbook-authoring",
                "description": "Template and best practices for writing crisp READMEs and ops runbooks.",
                "content": (
                    "# Runbook & README Authoring Guide\n\n"
                    "Structure operational docs for fast scanning:\n"
                    "1. **Overview & Prerequisites** — what it does and required tools.\n"
                    "2. **Quick Start** — copy-paste commands that work from a clean checkout.\n"
                    "3. **Verification** — exact health checks and expected output.\n"
                    "4. **Troubleshooting** — top 3 failure modes and their direct fixes.\n"
                ),
            }
        ],
        "rules": [
            {
                "slug": "docs-accuracy",
                "content": (
                    "# Documentation Accuracy Rules\n\n"
                    "- Never invent CLI flags, config keys, or file paths; read the source first.\n"
                    "- Keep examples free of real secrets — always use clear placeholders.\n"
                ),
            }
        ],
        "plugins": [],
        "action_jobs": [],
    },
)


# ── Request Models ───────────────────────────────────────────────────────────


class ApplyBundleRequest(BaseModel):
    include_agents: list[str] | None = None
    include_skills: list[str] | None = None
    include_rules: list[str] | None = None
    include_plugins: list[str] | None = None
    include_action_jobs: list[str] | None = None
    enable_action_jobs: bool = False
    overwrite_existing: bool = False
    workspace: str | None = None


class PackCustomBundleRequest(BaseModel):
    id: str
    name: str
    tagline: str = ""
    description: str = ""
    category: str = "custom"
    icon: str = "sparkles"
    color: str = "cyan"
    agent_slugs: list[str] = Field(default_factory=list)
    skill_slugs: list[str] = Field(default_factory=list)
    rule_slugs: list[str] = Field(default_factory=list)
    plugin_names: list[str] = Field(default_factory=list)
    action_job_ids: list[str] = Field(default_factory=list)


class ExportBundlePluginRequest(BaseModel):
    target_parent_dir: str | None = None


# ── Manager ──────────────────────────────────────────────────────────────────


class BundlesManager:
    """Manages curated & custom Workflow Bundles and coordinates EcosystemManager + ActionsManager."""

    def __init__(
        self,
        config: GatewayConfig,
        ecosystem: EcosystemManager,
        actions: ActionsManager | None = None,
    ) -> None:
        self._config = config
        self._ecosystem = ecosystem
        self._actions = actions

    @property
    def custom_bundles_dir(self) -> Path:
        return self._config.config_dir / "bundles"

    @property
    def state_path(self) -> Path:
        return self._config.config_dir / "bundles_state.json"

    def _read_state(self) -> dict[str, dict[str, Any]]:
        raw = read_json_file(self.state_path, {})
        if not isinstance(raw, dict):
            return {}
        return {str(k): v for k, v in raw.items() if isinstance(v, dict)}

    def _write_state(self, state: dict[str, dict[str, Any]]) -> None:
        atomic_write_json(self.state_path, state, mode=0o600)

    def _load_custom_bundles(self) -> list[dict[str, Any]]:
        out: list[dict[str, Any]] = []
        bdir = self.custom_bundles_dir
        if not bdir.is_dir() or os.path.islink(bdir):
            return out
        real_base = os.path.realpath(bdir)
        for entry in sorted(os.listdir(real_base)):
            if not entry.endswith(".json"):
                continue
            full = os.path.join(real_base, entry)
            if os.path.islink(full) or not os.path.isfile(full):
                continue
            real_f = os.path.realpath(full)
            if not is_subpath(real_f, real_base) or real_f == real_base:
                continue
            data = read_json_file(Path(real_f), None)
            if not isinstance(data, dict):
                continue
            bid = str(data.get("id") or entry[:-5]).strip()
            if not BUNDLE_ID_RE.fullmatch(bid):
                continue
            norm = dict(data)
            norm["id"] = bid
            norm["builtin"] = False
            norm.setdefault("name", bid)
            norm.setdefault("tagline", "")
            norm.setdefault("description", "")
            norm.setdefault("category", "custom")
            norm.setdefault("icon", "sparkles")
            norm.setdefault("color", "cyan")
            norm.setdefault("agents", [])
            norm.setdefault("skills", [])
            norm.setdefault("rules", [])
            norm.setdefault("plugins", [])
            norm.setdefault("action_jobs", [])
            out.append(norm)
        return out

    def _all_bundle_defs(self) -> dict[str, dict[str, Any]]:
        merged: dict[str, dict[str, Any]] = {}
        for b in BUILTIN_BUNDLES:
            merged[b["id"]] = dict(b)
        for custom in self._load_custom_bundles():
            merged[custom["id"]] = custom
        return merged

    async def _collect_installed_sets(self) -> tuple[set[str], set[str], set[str], set[str], set[str]]:
        agents_set: set[str] = set()
        try:
            agents_res = await self._ecosystem.list_agents()
            for item in agents_res.get("items") or []:
                if isinstance(item, dict):
                    slug = str(item.get("slug") or item.get("name") or "").strip()
                    if slug:
                        agents_set.add(slug)
        except GatewayError:
            pass

        skills_set: set[str] = set()
        for item in self._ecosystem.list_skills().get("items") or []:
            if isinstance(item, dict) and item.get("slug"):
                skills_set.add(str(item["slug"]))

        rules_set: set[str] = set()
        for item in self._ecosystem.list_rules().get("items") or []:
            if isinstance(item, dict) and item.get("slug"):
                rules_set.add(str(item["slug"]))

        plugins_set: set[str] = set()
        try:
            pl_res = await self._ecosystem.list_plugins()
            for item in pl_res.get("items") or []:
                if isinstance(item, dict) and item.get("name"):
                    plugins_set.add(str(item["name"]).lower())
            for item in pl_res.get("builtins") or []:
                if isinstance(item, dict) and item.get("name"):
                    plugins_set.add(str(item["name"]).lower())
        except GatewayError:
            pass

        jobs_set: set[str] = set()
        if self._actions is not None and self._actions.enabled:
            try:
                for job in self._actions.list_jobs():
                    if isinstance(job, dict) and job.get("name"):
                        jobs_set.add(str(job["name"]).strip().lower())
            except Exception:
                pass

        return agents_set, skills_set, rules_set, plugins_set, jobs_set

    def _hydrate_bundle_view(
        self,
        raw: dict[str, Any],
        *,
        agents_set: set[str],
        skills_set: set[str],
        rules_set: set[str],
        plugins_set: set[str],
        jobs_set: set[str],
        state_entry: dict[str, Any] | None,
    ) -> dict[str, Any]:
        agents_out = []
        for a in raw.get("agents") or []:
            if not isinstance(a, dict) or not a.get("slug"):
                continue
            slug = str(a["slug"])
            agents_out.append(
                {
                    "slug": slug,
                    "display_name": str(a.get("display_name") or slug),
                    "description": str(a.get("description") or ""),
                    "icon": str(a.get("icon") or "robot"),
                    "color": str(a.get("color") or "cyan"),
                    "installed": slug in agents_set,
                }
            )

        skills_out = []
        for s in raw.get("skills") or []:
            if not isinstance(s, dict) or not s.get("slug"):
                continue
            slug = str(s["slug"])
            skills_out.append(
                {
                    "slug": slug,
                    "description": str(s.get("description") or ""),
                    "installed": slug in skills_set,
                }
            )

        rules_out = []
        for r in raw.get("rules") or []:
            if not isinstance(r, dict) or not r.get("slug"):
                continue
            slug = str(r["slug"])
            rules_out.append(
                {
                    "slug": slug,
                    "installed": slug in rules_set,
                }
            )

        plugins_out = []
        for p in raw.get("plugins") or []:
            if not isinstance(p, dict) or not p.get("name"):
                continue
            pname = str(p["name"])
            plugins_out.append(
                {
                    "name": pname,
                    "target": str(p.get("target") or pname),
                    "description": str(p.get("description") or ""),
                    "installed": pname.lower() in plugins_set,
                }
            )

        jobs_out = []
        for j in raw.get("action_jobs") or []:
            if not isinstance(j, dict) or not j.get("name"):
                continue
            jid = str(j.get("id") or j["name"])
            jname = str(j["name"])
            jobs_out.append(
                {
                    "id": jid,
                    "name": jname,
                    "description": str(j.get("description") or ""),
                    "cron_expr": j.get("cron_expr"),
                    "agent": j.get("agent"),
                    "installed": jname.strip().lower() in jobs_set,
                }
            )

        # Core status tracks agents, skills, rules, and plugins; action jobs are optional add-ons
        core_items = agents_out + skills_out + rules_out + plugins_out
        all_items = core_items + jobs_out
        core_installed = sum(1 for x in core_items if x["installed"])
        total_installed = sum(1 for x in all_items if x["installed"])
        total_count = len(all_items)

        if core_items and core_installed == len(core_items):
            status = "installed"
        elif total_installed > 0:
            status = "partial"
        else:
            status = "available"

        return {
            "id": str(raw["id"]),
            "name": str(raw.get("name") or raw["id"]),
            "tagline": str(raw.get("tagline") or ""),
            "description": str(raw.get("description") or ""),
            "category": str(raw.get("category") or "custom"),
            "icon": str(raw.get("icon") or "sparkles"),
            "color": str(raw.get("color") or "cyan"),
            "builtin": bool(raw.get("builtin", False)),
            "status": status,
            "installed_count": total_installed,
            "total_count": total_count,
            "applied_at": state_entry.get("applied_at") if state_entry else None,
            "agents": agents_out,
            "skills": skills_out,
            "rules": rules_out,
            "plugins": plugins_out,
            "action_jobs": jobs_out,
        }

    async def list_bundles(self) -> dict[str, Any]:
        defs = self._all_bundle_defs()
        state = self._read_state()
        agents_s, skills_s, rules_s, plugins_s, jobs_s = await self._collect_installed_sets()
        items = [
            self._hydrate_bundle_view(
                bdef,
                agents_set=agents_s,
                skills_set=skills_s,
                rules_set=rules_s,
                plugins_set=plugins_s,
                jobs_set=jobs_s,
                state_entry=state.get(bid),
            )
            for bid, bdef in defs.items()
        ]
        # Custom bundles first after installed, or keep built-in order then custom alphabetically
        items.sort(key=lambda x: (not x["builtin"], x["name"].lower()))
        return {
            "actions_enabled": bool(self._actions is not None and self._actions.enabled),
            "items": items,
        }

    async def apply_bundle(self, bundle_id: str, req: ApplyBundleRequest) -> dict[str, Any]:
        safe_id = _validate_flag_safe_name(bundle_id, pattern=BUNDLE_ID_RE, label="bundle id")
        defs = self._all_bundle_defs()
        bdef = defs.get(safe_id)
        if bdef is None:
            raise GatewayError(404, "not_found", f"Bundle not found: {safe_id}")

        validated_ws: str | None = None
        if req.workspace and req.workspace.strip():
            validated_ws = validate_workspace_dir(req.workspace.strip(), self._config)

        agents_s, skills_s, rules_s, plugins_s, jobs_s = await self._collect_installed_sets()
        applied: list[str] = []
        skipped: list[str] = []
        errors: list[str] = []

        state = self._read_state()
        prev_entry = state.get(safe_id) or {}
        tracked_agents: set[str] = set(prev_entry.get("agents") or [])
        tracked_skills: set[str] = set(prev_entry.get("skills") or [])
        tracked_rules: set[str] = set(prev_entry.get("rules") or [])
        tracked_plugins: set[str] = set(prev_entry.get("plugins") or [])
        tracked_job_ids: set[str] = set(prev_entry.get("action_job_ids") or [])

        # 1. Skills
        sel_skills = set(req.include_skills) if req.include_skills is not None else None
        for s in bdef.get("skills") or []:
            slug = str(s.get("slug") or "").strip()
            if not slug or (sel_skills is not None and slug not in sel_skills):
                continue
            if slug in skills_s and not req.overwrite_existing:
                skipped.append(f"skill:{slug}")
                continue
            try:
                self._ecosystem.upsert_skill(
                    slug=slug,
                    description=str(s.get("description") or ""),
                    content=str(s.get("content") or f"# {slug}\n"),
                )
                applied.append(f"skill:{slug}")
                tracked_skills.add(slug)
            except GatewayError as exc:
                errors.append(f"skill:{slug}: {exc.message}")

        # 2. Rules
        sel_rules = set(req.include_rules) if req.include_rules is not None else None
        for r in bdef.get("rules") or []:
            slug = str(r.get("slug") or "").strip()
            if not slug or (sel_rules is not None and slug not in sel_rules):
                continue
            if slug in rules_s and not req.overwrite_existing:
                skipped.append(f"rule:{slug}")
                continue
            try:
                self._ecosystem.upsert_rule(
                    slug=slug,
                    content=str(r.get("content") or f"# {slug}\n"),
                )
                applied.append(f"rule:{slug}")
                tracked_rules.add(slug)
            except GatewayError as exc:
                errors.append(f"rule:{slug}: {exc.message}")

        # 3. Agents
        sel_agents = set(req.include_agents) if req.include_agents is not None else None
        for a in bdef.get("agents") or []:
            slug = str(a.get("slug") or "").strip()
            if not slug or (sel_agents is not None and slug not in sel_agents):
                continue
            if slug in agents_s and not req.overwrite_existing:
                skipped.append(f"agent:{slug}")
                continue
            try:
                self._ecosystem.upsert_agent(
                    name=slug,
                    display_name=str(a.get("display_name") or slug),
                    description=str(a.get("description") or ""),
                    goal=str(a.get("goal") or ""),
                    prompt=str(a.get("prompt") or f"You are {slug}."),
                    icon=str(a.get("icon") or "robot"),
                    color=str(a.get("color") or "cyan"),
                    scope="personal",
                    workspace=validated_ws or a.get("workspace"),
                    skills=list(a.get("skills") or []),
                    rules=list(a.get("rules") or []),
                    mcp_servers=list(a.get("mcp_servers") or []),
                    default_model=a.get("default_model"),
                    default_thought_level=a.get("default_thought_level"),
                    default_sandbox=bool(a.get("default_sandbox", False)),
                )
                applied.append(f"agent:{slug}")
                tracked_agents.add(slug)
            except GatewayError as exc:
                errors.append(f"agent:{slug}: {exc.message}")

        # 4. Plugins (install or enable)
        sel_plugins = set(req.include_plugins) if req.include_plugins is not None else None
        for p in bdef.get("plugins") or []:
            pname = str(p.get("name") or "").strip()
            target = str(p.get("target") or pname).strip()
            if not pname or (sel_plugins is not None and pname not in sel_plugins):
                continue
            try:
                if pname.lower() in plugins_s:
                    await self._ecosystem.set_plugin_enabled(pname, enabled=True)
                    applied.append(f"plugin:{pname}")
                elif target:
                    await self._ecosystem.install_plugin(target=target)
                    applied.append(f"plugin:{pname}")
                    tracked_plugins.add(pname)
            except GatewayError as exc:
                errors.append(f"plugin:{pname}: {exc.message}")

        # 5. Optional Starter Action Jobs (only when Proactive Actions is enabled)
        sel_jobs = set(req.include_action_jobs) if req.include_action_jobs is not None else set()
        if sel_jobs:
            if self._actions is None or not self._actions.enabled:
                skipped.append("action_jobs:actions_disabled")
            else:
                for j in bdef.get("action_jobs") or []:
                    jid = str(j.get("id") or j.get("name") or "").strip()
                    jname = str(j.get("name") or jid).strip()
                    if not jid or jid not in sel_jobs:
                        continue
                    if jname.lower() in jobs_s and not req.overwrite_existing:
                        skipped.append(f"job:{jname}")
                        continue
                    try:
                        created_job = self._actions.create_job(
                            {
                                "name": jname,
                                "description": str(j.get("description") or ""),
                                "enabled": bool(req.enable_action_jobs),
                                "trigger_type": str(j.get("trigger_type") or "cron"),
                                "cron_expr": j.get("cron_expr") or "0 7 * * *",
                                "cwd": validated_ws or str(self._config.default_cwd),
                                "prompt": str(j.get("prompt") or jname),
                                "agent": j.get("agent"),
                                "model": str(j.get("model") or "gemini-3.8-flash"),
                                "thought_level": str(j.get("thought_level") or "low"),
                                "permission_policy": str(j.get("permission_policy") or "auto_sandbox"),
                            }
                        )
                        applied.append(f"job:{jname}")
                        if created_job.get("job_id"):
                            tracked_job_ids.add(str(created_job["job_id"]))
                    except GatewayError as exc:
                        errors.append(f"job:{jname}: {exc.message}")

        state[safe_id] = {
            "applied_at": utc_now_iso(),
            "agents": sorted(tracked_agents),
            "skills": sorted(tracked_skills),
            "rules": sorted(tracked_rules),
            "plugins": sorted(tracked_plugins),
            "action_job_ids": sorted(tracked_job_ids),
        }
        self._write_state(state)

        # Return fresh hydrated bundle
        a2, s2, r2, p2, j2 = await self._collect_installed_sets()
        hydrated = self._hydrate_bundle_view(
            bdef,
            agents_set=a2,
            skills_set=s2,
            rules_set=r2,
            plugins_set=p2,
            jobs_set=j2,
            state_entry=state[safe_id],
        )
        return {
            "bundle": hydrated,
            "applied": applied,
            "skipped": skipped,
            "errors": [redact_text(e) for e in errors],
        }

    async def remove_bundle(self, bundle_id: str) -> dict[str, Any]:
        safe_id = _validate_flag_safe_name(bundle_id, pattern=BUNDLE_ID_RE, label="bundle id")
        defs = self._all_bundle_defs()
        bdef = defs.get(safe_id)
        if bdef is None:
            raise GatewayError(404, "not_found", f"Bundle not found: {safe_id}")

        state = self._read_state()
        entry = state.get(safe_id) or {}
        removed: list[str] = []
        skipped: list[str] = []

        # Remove tracked items (falling back to bundle's own component slugs if never recorded)
        target_agents = entry.get("agents") or [str(a["slug"]) for a in bdef.get("agents") or [] if isinstance(a, dict) and a.get("slug")]
        target_skills = entry.get("skills") or [str(s["slug"]) for s in bdef.get("skills") or [] if isinstance(s, dict) and s.get("slug")]
        target_rules = entry.get("rules") or [str(r["slug"]) for r in bdef.get("rules") or [] if isinstance(r, dict) and r.get("slug")]
        target_job_ids = list(entry.get("action_job_ids") or [])

        for slug in target_agents:
            try:
                self._ecosystem.delete_agent(slug)
                removed.append(f"agent:{slug}")
            except GatewayError:
                skipped.append(f"agent:{slug}")

        for slug in target_skills:
            try:
                self._ecosystem.delete_skill(slug)
                removed.append(f"skill:{slug}")
            except GatewayError:
                skipped.append(f"skill:{slug}")

        for slug in target_rules:
            if slug == "gemini-global":
                skipped.append(f"rule:{slug}")
                continue
            try:
                self._ecosystem.delete_rule(slug)
                removed.append(f"rule:{slug}")
            except GatewayError:
                skipped.append(f"rule:{slug}")

        if self._actions is not None and self._actions.enabled:
            for job_id in target_job_ids:
                try:
                    self._actions.delete_job(job_id)
                    removed.append(f"job:{job_id}")
                except GatewayError:
                    skipped.append(f"job:{job_id}")

        if safe_id in state:
            del state[safe_id]
            self._write_state(state)

        a2, s2, r2, p2, j2 = await self._collect_installed_sets()
        hydrated = self._hydrate_bundle_view(
            bdef,
            agents_set=a2,
            skills_set=s2,
            rules_set=r2,
            plugins_set=p2,
            jobs_set=j2,
            state_entry=None,
        )
        return {
            "bundle": hydrated,
            "removed": removed,
            "skipped": skipped,
        }

    async def pack_custom_bundle(self, req: PackCustomBundleRequest) -> dict[str, Any]:
        safe_id = _validate_flag_safe_name(req.id, pattern=BUNDLE_ID_RE, label="bundle id")
        builtin_ids = {b["id"] for b in BUILTIN_BUNDLES}
        if safe_id in builtin_ids:
            raise GatewayError(409, "conflict", f"'{safe_id}' is a built-in bundle ID; choose a different ID.")

        clean_name = (req.name or "").replace("\r", " ").replace("\n", " ").strip()[:80]
        if not clean_name:
            raise GatewayError(422, "validation_error", "Bundle name must not be empty.")
        clean_tagline = (req.tagline or "").replace("\r", " ").replace("\n", " ").strip()[:160]
        clean_desc = (req.description or "").strip()[:800]
        clean_cat = (req.category or "custom").strip().lower()
        if clean_cat not in BUNDLE_CATEGORIES:
            clean_cat = "custom"
        clean_icon = (req.icon or "sparkles").strip().lower()
        if clean_icon not in AGENT_ICONS:
            clean_icon = "sparkles"
        clean_color = (req.color or "cyan").strip().lower()
        if clean_color not in AGENT_COLORS:
            clean_color = "cyan"

        # Snapshot existing agents, skills, rules, plugins, and action jobs
        all_agents = {
            str(a.get("slug") or a.get("name")): a
            for a in (await self._ecosystem.list_agents()).get("items") or []
            if isinstance(a, dict)
        }
        packed_agents = []
        for slug in req.agent_slugs[:20]:
            item = all_agents.get(slug.strip())
            if item:
                packed_agents.append(
                    {
                        "slug": str(item.get("slug") or item.get("name")),
                        "display_name": str(item.get("display_name") or item.get("name")),
                        "description": str(item.get("description") or ""),
                        "goal": str(item.get("goal") or ""),
                        "icon": str(item.get("icon") or "robot"),
                        "color": str(item.get("color") or "cyan"),
                        "default_sandbox": bool(item.get("default_sandbox", False)),
                        "default_model": item.get("default_model"),
                        "default_thought_level": item.get("default_thought_level"),
                        "skills": list(item.get("skills") or []),
                        "rules": list(item.get("rules") or []),
                        "mcp_servers": list(item.get("mcp_servers") or []),
                        "prompt": str(item.get("prompt") or ""),
                    }
                )

        all_skills = {
            str(s.get("slug")): s
            for s in (self._ecosystem.list_skills().get("items") or [])
            if isinstance(s, dict)
        }
        packed_skills = []
        for slug in req.skill_slugs[:20]:
            item = all_skills.get(slug.strip())
            if item:
                packed_skills.append(
                    {
                        "slug": str(item["slug"]),
                        "description": str(item.get("description") or ""),
                        "content": str(item.get("content") or ""),
                    }
                )

        all_rules = {
            str(r.get("slug")): r
            for r in (self._ecosystem.list_rules().get("items") or [])
            if isinstance(r, dict)
        }
        packed_rules = []
        for slug in req.rule_slugs[:20]:
            item = all_rules.get(slug.strip())
            if item:
                packed_rules.append(
                    {
                        "slug": str(item["slug"]),
                        "content": str(item.get("content") or ""),
                    }
                )

        packed_plugins = [
            {"name": pname.strip(), "target": pname.strip(), "description": ""}
            for pname in req.plugin_names[:20]
            if isinstance(pname, str) and pname.strip() and not pname.strip().startswith("-")
        ]

        packed_jobs = []
        if self._actions is not None and self._actions.enabled and req.action_job_ids:
            jobs_by_id = {
                str(j.get("job_id")): j
                for j in self._actions.list_jobs()
                if isinstance(j, dict) and j.get("job_id")
            }
            for jid in req.action_job_ids[:12]:
                j = jobs_by_id.get(jid.strip())
                if j:
                    packed_jobs.append(
                        {
                            "id": str(j["job_id"]),
                            "name": str(j.get("name") or j["job_id"]),
                            "description": str(j.get("description") or ""),
                            "trigger_type": str(j.get("trigger_type") or "cron"),
                            "cron_expr": j.get("cron_expr"),
                            "prompt": str(j.get("prompt") or ""),
                            "agent": j.get("agent"),
                            "model": str(j.get("model") or "gemini-3.8-flash"),
                            "thought_level": str(j.get("thought_level") or "low"),
                            "permission_policy": str(j.get("permission_policy") or "auto_sandbox"),
                        }
                    )

        if not (packed_agents or packed_skills or packed_rules or packed_plugins or packed_jobs):
            raise GatewayError(
                422,
                "validation_error",
                "Select at least one agent, skill, rule, plugin, or action job to include in the bundle.",
            )

        manifest = {
            "id": safe_id,
            "name": clean_name,
            "tagline": clean_tagline or "Custom workflow bundle",
            "description": clean_desc or f"Custom bundle packing {len(packed_agents)} agent(s), {len(packed_skills)} skill(s), and {len(packed_rules)} rule(s).",
            "category": clean_cat,
            "icon": clean_icon,
            "color": clean_color,
            "builtin": False,
            "created_at": utc_now_iso(),
            "agents": packed_agents,
            "skills": packed_skills,
            "rules": packed_rules,
            "plugins": packed_plugins,
            "action_jobs": packed_jobs,
        }

        bdir = self.custom_bundles_dir
        bdir.mkdir(parents=True, exist_ok=True)
        real_base = os.path.realpath(bdir)
        target = Path(real_base) / f"{safe_id}.json"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Bundle path must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_base) or real_target == real_base:
            raise GatewayError(403, "forbidden", "Bundle path escapes bundles directory.")
        atomic_write_json(Path(real_target), manifest, mode=0o600)

        a2, s2, r2, p2, j2 = await self._collect_installed_sets()
        return self._hydrate_bundle_view(
            manifest,
            agents_set=a2,
            skills_set=s2,
            rules_set=r2,
            plugins_set=p2,
            jobs_set=j2,
            state_entry=self._read_state().get(safe_id),
        )

    def delete_custom_bundle(self, bundle_id: str) -> dict[str, Any]:
        safe_id = _validate_flag_safe_name(bundle_id, pattern=BUNDLE_ID_RE, label="bundle id")
        if safe_id in {b["id"] for b in BUILTIN_BUNDLES}:
            raise GatewayError(403, "forbidden", "Built-in bundles cannot be deleted.")
        bdir = self.custom_bundles_dir
        if not bdir.is_dir():
            raise GatewayError(404, "not_found", f"Custom bundle not found: {safe_id}")
        real_base = os.path.realpath(bdir)
        target = Path(real_base) / f"{safe_id}.json"
        if os.path.islink(target):
            raise GatewayError(403, "forbidden", "Bundle path must not be a symlink.")
        real_target = os.path.realpath(target)
        if not is_subpath(real_target, real_base) or real_target == real_base:
            raise GatewayError(403, "forbidden", "Bundle path escapes bundles directory.")
        if not os.path.isfile(real_target):
            raise GatewayError(404, "not_found", f"Custom bundle not found: {safe_id}")
        os.unlink(real_target)
        return {"deleted": True, "id": safe_id}

    def export_as_plugin(self, bundle_id: str, req: ExportBundlePluginRequest) -> dict[str, Any]:
        """Export a bundle as a standard Antigravity plugin directory (`plugin.json` + skills + rules)."""
        safe_id = _validate_flag_safe_name(bundle_id, pattern=BUNDLE_ID_RE, label="bundle id")
        defs = self._all_bundle_defs()
        bdef = defs.get(safe_id)
        if bdef is None:
            raise GatewayError(404, "not_found", f"Bundle not found: {safe_id}")

        parent_raw = (req.target_parent_dir or "").strip()
        if parent_raw:
            parent_valid = validate_workspace_dir(parent_raw, self._config)
        else:
            default_ws = validate_workspace_dir(str(self._config.default_cwd), self._config)
            plugins_parent = Path(os.path.realpath(default_ws)) / ".agents" / "plugins"
            if os.path.islink(plugins_parent) or os.path.islink(plugins_parent.parent):
                raise GatewayError(403, "forbidden", "Plugin export parent must not be a symlink.")
            plugins_parent.mkdir(parents=True, exist_ok=True)
            parent_valid = self._config.to_logical_path(os.path.realpath(plugins_parent))

        real_parent = os.path.realpath(parent_valid)
        plugin_dir = Path(real_parent) / safe_id
        if os.path.islink(plugin_dir):
            raise GatewayError(403, "forbidden", "Plugin export target must not be a symlink.")
        plugin_dir.mkdir(parents=True, exist_ok=True)
        real_pdir = os.path.realpath(plugin_dir)
        if not is_subpath(real_pdir, real_parent) or real_pdir == real_parent:
            raise GatewayError(403, "forbidden", "Plugin export target escapes parent directory.")

        written_files: list[str] = []
        manifest = {
            "name": safe_id,
            "displayName": str(bdef.get("name") or safe_id),
            "description": str(bdef.get("description") or bdef.get("tagline") or ""),
            "version": "1.0.0",
        }
        atomic_write_json(Path(real_pdir) / "plugin.json", manifest, mode=0o644)
        written_files.append("plugin.json")

        for s in bdef.get("skills") or []:
            slug = str(s.get("slug") or "").strip()
            if not slug or not AGENT_SLUG_RE.fullmatch(slug):
                continue
            sdir = Path(real_pdir) / "skills" / slug
            sdir.mkdir(parents=True, exist_ok=True)
            desc = str(s.get("description") or "").replace("\n", " ").strip()
            body = str(s.get("content") or "").rstrip() + "\n"
            _atomic_write_text(
                sdir / "SKILL.md",
                f"---\nname: {slug}\ndescription: {desc}\n---\n{body}",
                mode=0o644,
            )
            written_files.append(f"skills/{slug}/SKILL.md")

        rule_blocks: list[str] = []
        for r in bdef.get("rules") or []:
            content = str(r.get("content") or "").strip()
            if content:
                rule_blocks.append(content)
        if rule_blocks:
            rdir = Path(real_pdir) / "rules"
            rdir.mkdir(parents=True, exist_ok=True)
            _atomic_write_text(rdir / "AGENTS.md", "\n\n---\n\n".join(rule_blocks) + "\n", mode=0o644)
            written_files.append("rules/AGENTS.md")

        return {
            "exported": True,
            "id": safe_id,
            "plugin_path": self._config.to_logical_path(real_pdir),
            "files": written_files,
        }


def create_bundles_router() -> APIRouter:
    """Create authenticated `/api/ecosystem/bundles` FastAPI router."""
    router = APIRouter(
        prefix="/api/ecosystem/bundles",
        dependencies=[Depends(require_auth)],
        tags=["bundles"],
    )

    @router.get("")
    async def list_bundles(request: Request) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return await mgr.list_bundles()

    @router.post("/{bundle_id}/apply")
    async def apply_bundle(
        request: Request,
        bundle_id: str,
        body: ApplyBundleRequest | None = None,
    ) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return await mgr.apply_bundle(bundle_id, body or ApplyBundleRequest())

    @router.post("/{bundle_id}/remove")
    async def remove_bundle(request: Request, bundle_id: str) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return await mgr.remove_bundle(bundle_id)

    @router.post("/pack", status_code=201)
    async def pack_custom_bundle(
        request: Request,
        body: PackCustomBundleRequest,
    ) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return await mgr.pack_custom_bundle(body)

    @router.delete("/{bundle_id}")
    async def delete_custom_bundle(request: Request, bundle_id: str) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return mgr.delete_custom_bundle(bundle_id)

    @router.post("/{bundle_id}/export-plugin")
    async def export_bundle_plugin(
        request: Request,
        bundle_id: str,
        body: ExportBundlePluginRequest | None = None,
    ) -> dict[str, Any]:
        mgr: BundlesManager = request.app.state.bundles
        return mgr.export_as_plugin(bundle_id, body or ExportBundlePluginRequest())

    return router
