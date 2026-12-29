"""Unit tests for shared atomic file write helpers in config.py."""

from __future__ import annotations

import json
import os
import stat
import tempfile
from pathlib import Path

import pytest

from gravity_well_gateway.config import (
    atomic_write_bytes,
    atomic_write_json,
    atomic_write_text,
)


def test_write_bytes_default_and_custom_mode(tmp_path: Path) -> None:
    default_target = tmp_path / "secret.bin"
    atomic_write_bytes(default_target, b"\x00\x01binary")
    assert default_target.read_bytes() == b"\x00\x01binary"
    assert stat.S_IMODE(os.stat(default_target).st_mode) == 0o600

    readable_target = tmp_path / "public.bin"
    atomic_write_bytes(readable_target, b"hello", mode=0o644)
    assert readable_target.read_bytes() == b"hello"
    assert stat.S_IMODE(os.stat(readable_target).st_mode) == 0o644


def test_write_bytes_dir_mode_and_ignores_dir_chmod_oserror(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    nested_dir = tmp_path / "a" / "b"
    target = nested_dir / "payload.bin"
    atomic_write_bytes(target, b"data", mode=0o600, dir_mode=0o700)
    assert target.read_bytes() == b"data"
    assert stat.S_IMODE(os.stat(nested_dir).st_mode) == 0o700
    assert stat.S_IMODE(os.stat(target).st_mode) == 0o600

    # OSError when chmod'ing the parent directory must be ignored
    real_chmod = os.chmod

    def fake_chmod(path_or_fd: object, mode: int) -> None:
        if isinstance(path_or_fd, (str, os.PathLike)):
            raise OSError("chmod denied on parent dir")
        real_chmod(path_or_fd, mode)  # type: ignore[arg-type]

    monkeypatch.setattr(os, "chmod", fake_chmod)
    target2 = tmp_path / "c" / "payload2.bin"
    atomic_write_bytes(target2, b"data2", mode=0o600, dir_mode=0o700)
    assert target2.read_bytes() == b"data2"
    assert stat.S_IMODE(os.stat(target2).st_mode) == 0o600


def test_write_bytes_custom_and_default_prefix(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    seen_prefixes: list[str] = []
    real_mkstemp = tempfile.mkstemp

    def spy_mkstemp(*args: object, **kwargs: object) -> tuple[int, str]:
        seen_prefixes.append(str(kwargs.get("prefix", "")))
        return real_mkstemp(*args, **kwargs)  # type: ignore[arg-type]

    monkeypatch.setattr(tempfile, "mkstemp", spy_mkstemp)

    target = tmp_path / "item.bin"
    atomic_write_bytes(target, b"one")
    atomic_write_bytes(target, b"two", prefix=".custom.tmp.")

    assert seen_prefixes == [".item.bin.", ".custom.tmp."]
    assert target.read_bytes() == b"two"


def test_write_bytes_cleans_up_temp_file_on_write_error(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    target = tmp_path / "existing.bin"
    target.write_bytes(b"original")

    def fail_write(_fd: int, _data: bytes) -> int:
        raise OSError("disk full")

    monkeypatch.setattr(os, "write", fail_write)

    with pytest.raises(OSError, match="disk full"):
        atomic_write_bytes(target, b"replacement", prefix=".failwrite.")

    assert target.read_bytes() == b"original"
    assert [p.name for p in tmp_path.iterdir()] == ["existing.bin"]


def test_write_bytes_cleans_up_temp_file_on_replace_error(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    target = tmp_path / "existing.bin"
    target.write_bytes(b"original")

    def fail_replace(_src: object, _dst: object) -> None:
        raise OSError("replace failed")

    monkeypatch.setattr(os, "replace", fail_replace)

    with pytest.raises(OSError, match="replace failed"):
        atomic_write_bytes(target, b"replacement", prefix=".failreplace.")

    assert target.read_bytes() == b"original"
    assert [p.name for p in tmp_path.iterdir()] == ["existing.bin"]


def test_write_text_utf8_mode_dir_mode_and_prefix(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    seen_prefixes: list[str] = []
    real_mkstemp = tempfile.mkstemp

    def spy_mkstemp(*args: object, **kwargs: object) -> tuple[int, str]:
        seen_prefixes.append(str(kwargs.get("prefix", "")))
        return real_mkstemp(*args, **kwargs)  # type: ignore[arg-type]

    monkeypatch.setattr(tempfile, "mkstemp", spy_mkstemp)

    target = tmp_path / "secure" / "notes.md"
    atomic_write_text(
        target,
        "Hello — café\n",
        mode=0o644,
        prefix=".notes.tmp.",
        dir_mode=0o700,
    )

    assert target.read_text(encoding="utf-8") == "Hello — café\n"
    assert stat.S_IMODE(os.stat(target).st_mode) == 0o644
    assert stat.S_IMODE(os.stat(target.parent).st_mode) == 0o700
    assert seen_prefixes == [".notes.tmp."]


def test_write_json_sorts_keys_indents_and_sets_mode(tmp_path: Path) -> None:
    target = tmp_path / "state.json"
    atomic_write_json(target, {"b": 1, "a": [2, 3]})
    raw = target.read_text(encoding="utf-8")
    assert raw == json.dumps({"b": 1, "a": [2, 3]}, indent=2, sort_keys=True) + "\n"
    assert stat.S_IMODE(os.stat(target).st_mode) == 0o600
