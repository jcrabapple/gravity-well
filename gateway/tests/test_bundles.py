"""Tests for Workflow Bundles: built-in packs, selective apply/remove, Pack My Setup, and plugin export."""

from __future__ import annotations

import json
from pathlib import Path

from starlette.testclient import TestClient

from conftest import SandboxEnv
from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.main import create_app


def test_bundles_list_apply_skip_overwrite_and_remove(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    monkeypatch,
) -> None:
    monkeypatch.setenv("GRAVITY_WELL_ACTIONS_ENABLED", "1")
    app = create_app(config=GatewayConfig.from_env())

    with TestClient(app) as tc:
        # Unauthenticated rejected
        assert tc.get("/api/ecosystem/bundles").status_code == 401

        r_list = tc.get("/api/ecosystem/bundles", headers=auth_headers)
        assert r_list.status_code == 200
        payload = r_list.json()
        assert payload["actions_enabled"] is True
        by_id = {b["id"]: b for b in payload["items"]}
        assert {
            "personal-assistant",
            "release-devops",
            "code-security-audit",
            "android-kotlin-dev",
            "research-docs",
        }.issubset(by_id.keys())
        assert by_id["release-devops"]["status"] == "available"

        # Apply release-devops including its starter Action job (paused by default)
        r_apply = tc.post(
            "/api/ecosystem/bundles/release-devops/apply",
            headers=auth_headers,
            json={
                "include_agents": ["release-helper"],
                "include_skills": ["pre-release-checklist"],
                "include_rules": ["release-safety"],
                "include_action_jobs": ["weekly-repo-health"],
                "enable_action_jobs": False,
                "overwrite_existing": False,
            },
        )
        assert r_apply.status_code == 200, r_apply.text
        applied = r_apply.json()
        assert "agent:release-helper" in applied["applied"]
        assert "skill:pre-release-checklist" in applied["applied"]
        assert "rule:release-safety" in applied["applied"]
        assert "job:Weekly Repo Health" in applied["applied"]
        assert applied["errors"] == []
        assert applied["bundle"]["status"] == "installed"

        # Verify files written to disk & Action job created paused (enabled=False)
        assert (sandbox.agy_cli_dir / "agents" / "release-helper.md").is_file()
        assert (sandbox.gemini_dir / "skills" / "pre-release-checklist" / "SKILL.md").is_file()
        assert (sandbox.gemini_dir / "rules" / "release-safety.md").is_file()

        jobs = tc.get("/api/actions/jobs", headers=auth_headers).json()["items"]
        assert len(jobs) == 1
        assert jobs[0]["name"] == "Weekly Repo Health"
        assert jobs[0]["enabled"] is False

        # Re-applying without overwrite_existing skips existing items cleanly
        r_again = tc.post(
            "/api/ecosystem/bundles/release-devops/apply",
            headers=auth_headers,
            json={
                "include_agents": ["release-helper"],
                "include_skills": ["pre-release-checklist"],
                "include_rules": ["release-safety"],
                "overwrite_existing": False,
            },
        )
        assert r_again.status_code == 200
        assert "agent:release-helper" in r_again.json()["skipped"]
        assert "skill:pre-release-checklist" in r_again.json()["skipped"]

        # Remove bundle cleans up its installed agent, skill, rule, and tracked job
        r_rem = tc.post("/api/ecosystem/bundles/release-devops/remove", headers=auth_headers)
        assert r_rem.status_code == 200
        rem = r_rem.json()
        assert "agent:release-helper" in rem["removed"]
        assert "skill:pre-release-checklist" in rem["removed"]
        assert "rule:release-safety" in rem["removed"]
        assert any(x.startswith("job:") for x in rem["removed"])
        assert rem["bundle"]["status"] == "available"
        assert not (sandbox.agy_cli_dir / "agents" / "release-helper.md").exists()
        assert tc.get("/api/actions/jobs", headers=auth_headers).json()["items"] == []


def test_bundles_pack_custom_export_plugin_and_containment(
    sandbox: SandboxEnv,
    auth_headers: dict[str, str],
    tmp_path: Path,
) -> None:
    app = create_app(config=GatewayConfig.from_env())
    outside_dir = tmp_path / "outside-export"
    outside_dir.mkdir(parents=True, exist_ok=True)

    with TestClient(app) as tc:
        # Seed a custom agent, skill, and rule
        assert tc.post(
            "/api/ecosystem/agents",
            headers=auth_headers,
            json={
                "name": "my-helper",
                "display_name": "My Helper",
                "icon": "wrench",
                "color": "amber",
                "prompt": "Help with custom tasks.",
            },
        ).status_code == 201
        assert tc.post(
            "/api/ecosystem/skills",
            headers=auth_headers,
            json={"slug": "my-playbook", "description": "Steps", "content": "# Steps\n1. Run check."},
        ).status_code == 201
        assert tc.post(
            "/api/ecosystem/rules",
            headers=auth_headers,
            json={"slug": "my-rule", "content": "Always verify tests."},
        ).status_code == 201

        # Reject packing built-in ID (409) and empty selection (422)
        assert tc.post(
            "/api/ecosystem/bundles/pack",
            headers=auth_headers,
            json={"id": "release-devops", "name": "Conflict", "agent_slugs": ["my-helper"]},
        ).status_code == 409
        assert tc.post(
            "/api/ecosystem/bundles/pack",
            headers=auth_headers,
            json={"id": "empty-pack", "name": "Empty"},
        ).status_code == 422

        # Pack My Setup creates a custom bundle snapshot
        r_pack = tc.post(
            "/api/ecosystem/bundles/pack",
            headers=auth_headers,
            json={
                "id": "jason-stack",
                "name": "Jason's Dev Stack",
                "tagline": "My daily driver setup",
                "icon": "wrench",
                "color": "amber",
                "agent_slugs": ["my-helper"],
                "skill_slugs": ["my-playbook"],
                "rule_slugs": ["my-rule"],
            },
        )
        assert r_pack.status_code == 201, r_pack.text
        packed = r_pack.json()
        assert packed["id"] == "jason-stack"
        assert packed["builtin"] is False
        assert packed["status"] == "installed"
        assert (sandbox.config_dir / "bundles" / "jason-stack.json").is_file()

        # Export as standard Antigravity plugin directory
        r_exp = tc.post(
            "/api/ecosystem/bundles/jason-stack/export-plugin",
            headers=auth_headers,
            json={"target_parent_dir": str(sandbox.workspace)},
        )
        assert r_exp.status_code == 200, r_exp.text
        exp = r_exp.json()
        assert exp["exported"] is True
        pdir = Path(exp["plugin_path"])
        assert (pdir / "plugin.json").is_file()
        assert json.loads((pdir / "plugin.json").read_text(encoding="utf-8"))["name"] == "jason-stack"
        assert (pdir / "skills" / "my-playbook" / "SKILL.md").is_file()
        assert (pdir / "rules" / "AGENTS.md").is_file()

        # Export outside allowed_roots MUST be rejected (403)
        assert tc.post(
            "/api/ecosystem/bundles/jason-stack/export-plugin",
            headers=auth_headers,
            json={"target_parent_dir": str(outside_dir)},
        ).status_code == 403

        # Cannot delete built-in bundle (403), CAN delete custom bundle
        assert tc.delete("/api/ecosystem/bundles/personal-assistant", headers=auth_headers).status_code == 403
        r_del = tc.delete("/api/ecosystem/bundles/jason-stack", headers=auth_headers)
        assert r_del.status_code == 200
        assert r_del.json()["deleted"] is True
        assert not (sandbox.config_dir / "bundles" / "jason-stack.json").exists()
