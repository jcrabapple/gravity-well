"""Tests for agy 1.5.25+ autoReview metadata and 1.5.27+ multimodal ACP attachments."""

from __future__ import annotations

import asyncio
import base64
from typing import Any

import pytest

from gravity_well_gateway.config import GatewayConfig
from gravity_well_gateway.replay import ReplayHub
from gravity_well_gateway.storage import (
    StorageManager,
    sniff_and_validate_attachment,
)
from gravity_well_gateway.supervisor import (
    LiveSession,
    SessionSupervisor,
    _extract_auto_review,
)

from conftest import SandboxEnv


def _make_wav_bytes() -> bytes:
    return b"RIFF\x24\x00\x00\x00WAVEfmt \x10\x00\x00\x00\x01\x00\x01\x00\x40\x1f\x00\x00"


def _make_mp4_bytes(brand: bytes = b"isom") -> bytes:
    return b"\x00\x00\x00\x18ftyp" + brand + b"\x00\x00\x02\x00" + brand + b"mp41"


def _make_webm_bytes() -> bytes:
    return b"\x1a\x45\xdf\xa3\x9f\x42\x86\x81\x01"


@pytest.mark.parametrize(
    ("filename", "payload", "declared", "expected_mime"),
    [
        ("clip.wav", _make_wav_bytes(), "audio/x-wav", "audio/wav"),
        ("voice.mp3", b"ID3\x03\x00\x00\x00\x00\x00\x00", "audio/mp3", "audio/mpeg"),
        ("memo.ogg", b"OggS\x00\x02\x00\x00\x00\x00", "audio/ogg", "audio/ogg"),
        ("track.flac", b"fLaC\x00\x00\x00\x22", "audio/x-flac", "audio/flac"),
        ("note.aac", b"\xff\xf1\x50\x80\x00\x1f\xfc", "audio/aac", "audio/aac"),
        ("memo.m4a", _make_mp4_bytes(b"M4A "), "audio/x-m4a", "audio/mp4"),
        ("voice.weba", _make_webm_bytes(), "audio/webm", "audio/webm"),
        ("demo.mp4", _make_mp4_bytes(b"isom"), "video/mp4", "video/mp4"),
        ("clip.mov", _make_mp4_bytes(b"qt  "), "video/quicktime", "video/quicktime"),
        ("screen.webm", _make_webm_bytes(), "video/webm", "video/webm"),
        ("spec.pdf", b"%PDF-1.7\n1 0 obj\n<<>>\nendobj\n", "application/pdf", "application/pdf"),
    ],
)
def test_multimodal_magic_sniffing(
    filename: str,
    payload: bytes,
    declared: str,
    expected_mime: str,
) -> None:
    assert sniff_and_validate_attachment(payload, filename, declared) == expected_mime


def test_multimodal_resolve_attachments_acp_blocks(sandbox: SandboxEnv) -> None:
    cfg = GatewayConfig.from_env()
    storage = StorageManager(cfg)
    sid = "sess_multimodal_1"

    wav_raw = _make_wav_bytes()
    mp4_raw = _make_mp4_bytes()
    pdf_raw = b"%PDF-1.7\n%test\n"

    wav_meta = storage.save_attachment(sid, "clip.wav", "audio/wav", wav_raw)
    mp4_meta = storage.save_attachment(sid, "demo.mp4", "video/mp4", mp4_raw)
    pdf_meta = storage.save_attachment(sid, "doc.pdf", "application/pdf", pdf_raw)

    blocks = storage.resolve_attachments(
        sid,
        [wav_meta["attachment_id"], mp4_meta["attachment_id"], pdf_meta["attachment_id"]],
    )
    assert len(blocks) == 3

    # Audio uses inline ACP audio block (agy 1.5.27 promptCapabilities.audio)
    assert blocks[0] == {
        "type": "audio",
        "mimeType": "audio/wav",
        "data": base64.b64encode(wav_raw).decode("ascii"),
    }
    # Video uses embedded resource blob
    assert blocks[1]["type"] == "resource"
    assert blocks[1]["resource"]["mimeType"] == "video/mp4"
    assert blocks[1]["resource"]["blob"] == base64.b64encode(mp4_raw).decode("ascii")
    # PDF uses embedded resource blob
    assert blocks[2]["type"] == "resource"
    assert blocks[2]["resource"]["mimeType"] == "application/pdf"
    assert blocks[2]["resource"]["blob"] == base64.b64encode(pdf_raw).decode("ascii")


def test_extract_auto_review_and_supervisor_forwarding(sandbox: SandboxEnv) -> None:
    ar_payload = {
        "decision": "escalated",
        "mode": "auto",
        "trigger": {"type": "default_fallback"},
    }
    assert _extract_auto_review({"_meta": {"antigravity": {"autoReview": ar_payload}}}) == ar_payload
    assert _extract_auto_review({}, {"_meta": {"antigravity": {"autoReview": ar_payload}}}) == ar_payload
    assert _extract_auto_review({"_meta": {}}) is None

    async def _run() -> None:
        cfg = GatewayConfig.from_env()
        replay = ReplayHub()
        storage = StorageManager(cfg)
        sup = SessionSupervisor(cfg, replay, storage)

        class _FakeAcp:
            is_running = True

            async def request(
                self,
                method: str,
                params: dict[str, Any],
                timeout: float | None = None,
            ) -> dict[str, Any]:
                assert method == "initialize"
                return {
                    "protocolVersion": 1,
                    "agentCapabilities": {
                        "promptCapabilities": {"image": True, "audio": True, "embeddedContext": True},
                        "_meta": {"antigravity": {"autoReview": True}},
                    },
                }

        await sup._initialize_acp(_FakeAcp())  # type: ignore[arg-type]
        caps = sup.get_capabilities()
        assert caps["auto_review"] is True
        assert caps["prompt_audio"] is True

        session = LiveSession(
            session_id="sess_ar_1",
            cwd=str(sandbox.workspace),
            add_dirs=[],
            acp=_FakeAcp(),  # type: ignore[arg-type]
        )
        sup._sessions[session.session_id] = session

        # 1) tool_call_update with _meta.antigravity.autoReview
        await sup._handle_acp_update(
            session,
            {
                "sessionUpdate": "tool_call_update",
                "toolCallId": "tc_1",
                "status": "pending",
                "kind": "execute",
                "title": "echo test >> ~/.bashrc",
                "_meta": {"antigravity": {"autoReview": ar_payload}},
            },
        )
        events = replay.get_session_events_http(session.session_id)["events"]
        tc_ev = next(e for e in events if e["type"] == "tool_call_update")
        assert tc_ev["payload"]["auto_review"] == ar_payload

        # 2) session/request_permission with top-level _meta.antigravity.autoReview
        perm_task = asyncio.create_task(
            sup._broker_permission(
                session,
                {
                    "sessionId": session.session_id,
                    "toolCall": {
                        "toolCallId": "tc_1",
                        "kind": "execute",
                        "title": "echo test >> ~/.bashrc",
                    },
                    "options": [{"optionId": "allow", "name": "Allow", "kind": "allow_once"}],
                    "_meta": {"antigravity": {"autoReview": ar_payload}},
                },
            )
        )
        await asyncio.sleep(0.02)
        assert len(session.pending_permissions) == 1
        pending = next(iter(session.pending_permissions.values()))
        assert pending.to_dict()["auto_review"] == ar_payload

        events = replay.get_session_events_http(session.session_id)["events"]
        perm_ev = next(e for e in events if e["type"] == "permission_requested")
        assert perm_ev["payload"]["auto_review"] == ar_payload

        pending.future.set_result({"outcome": {"outcome": "cancelled"}})
        await perm_task

    asyncio.run(_run())
