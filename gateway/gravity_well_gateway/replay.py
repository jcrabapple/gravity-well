"""Monotonic global cursor, per-session seq ring buffers, and live WebSocket pub/sub hub."""

from __future__ import annotations

import asyncio
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .config import atomic_write_json, read_json_file, utc_now_iso

_PERSIST_LEASE_STRIDE = 500


@dataclass(eq=False)
class ReplaySubscription:
    """Active live event subscription backed by an asyncio.Queue."""

    hub: ReplayHub
    queue: asyncio.Queue[dict[str, Any]] = field(default_factory=asyncio.Queue)
    session_filter: set[str] | None = None
    single_session_id: str | None = None

    def matches(self, event: dict[str, Any]) -> bool:
        sid = event.get("session_id")
        if self.single_session_id is not None:
            return sid == self.single_session_id
        if self.session_filter is not None and sid is not None:
            return sid in self.session_filter
        return True

    def close(self) -> None:
        self.hub.unsubscribe(self)


@dataclass(frozen=True)
class ReplayCatchup:
    """Atomic snapshot of ring-buffer catch-up state at subscription or HTTP poll time."""

    after: int | None
    truncated: bool
    min_cursor_retained: int
    latest_cursor: int
    events: list[dict[str, Any]]


class ReplayHub:
    """Manages global monotonic cursor, per-session seq ring buffers, and WS broadcast."""

    def __init__(
        self,
        session_maxlen: int = 2000,
        global_maxlen: int = 4000,
        state_path: Path | None = None,
    ) -> None:
        if session_maxlen < 1 or global_maxlen < 1:
            raise ValueError("Ring buffer maxlen must be >= 1")
        self._session_maxlen = session_maxlen
        self._global_maxlen = global_maxlen
        self._state_path = state_path
        self._cursor: int = 0
        self._global_buf: deque[dict[str, Any]] = deque(maxlen=global_maxlen)
        self._global_last_evicted_cursor: int = 0

        self._session_seq: dict[str, int] = {}
        self._session_bufs: dict[str, deque[dict[str, Any]]] = {}
        self._session_last_evicted_cursor: dict[str, int] = {}
        self._session_last_cursor: dict[str, int] = {}

        self._persisted_cursor_ceiling: int = 0
        self._persisted_seq_ceiling: dict[str, int] = {}
        self._persisted_last_cursor: dict[str, int] = {}

        self._subscribers: set[ReplaySubscription] = set()
        self._load_persisted_state()

    def _load_persisted_state(self) -> None:
        if self._state_path is None:
            return
        raw = read_json_file(self._state_path, {})
        if not isinstance(raw, dict):
            return
        try:
            saved_cursor = max(0, int(raw.get("cursor") or 0))
        except (TypeError, ValueError):
            saved_cursor = 0
        self._cursor = saved_cursor
        self._global_last_evicted_cursor = saved_cursor
        self._persisted_cursor_ceiling = saved_cursor

        raw_seqs = raw.get("session_seq")
        raw_last_cursors = raw.get("session_last_cursor")
        if isinstance(raw_seqs, dict):
            for sid, val in raw_seqs.items():
                if not isinstance(sid, str) or not sid:
                    continue
                try:
                    seq_int = max(0, int(val))
                except (TypeError, ValueError):
                    continue
                if seq_int <= 0:
                    continue
                self._session_seq[sid] = seq_int
                self._persisted_seq_ceiling[sid] = seq_int
                s_cursor = saved_cursor
                if isinstance(raw_last_cursors, dict) and sid in raw_last_cursors:
                    try:
                        parsed_c = max(0, int(raw_last_cursors[sid]))
                        if parsed_c > 0:
                            s_cursor = min(saved_cursor, parsed_c) if saved_cursor > 0 else parsed_c
                    except (TypeError, ValueError):
                        pass
                if s_cursor > 0:
                    self._session_last_cursor[sid] = s_cursor
                    self._session_last_evicted_cursor[sid] = s_cursor
                    self._persisted_last_cursor[sid] = s_cursor

    def _write_state_file(
        self,
        cursor: int,
        session_seq: dict[str, int],
        session_last_cursor: dict[str, int],
    ) -> None:
        if self._state_path is None:
            return
        try:
            atomic_write_json(
                self._state_path,
                {
                    "cursor": cursor,
                    "session_seq": session_seq,
                    "session_last_cursor": session_last_cursor,
                },
                mode=0o600,
            )
        except OSError:
            pass

    def _maybe_persist_lease(self, session_id: str | None, seq: int) -> None:
        if self._state_path is None:
            return
        needs_write = self._cursor > self._persisted_cursor_ceiling
        if session_id is not None and seq > self._persisted_seq_ceiling.get(session_id, 0):
            needs_write = True
        if not needs_write:
            return
        if self._cursor > self._persisted_cursor_ceiling:
            self._persisted_cursor_ceiling = self._cursor + _PERSIST_LEASE_STRIDE
        if session_id is not None:
            if seq > self._persisted_seq_ceiling.get(session_id, 0):
                self._persisted_seq_ceiling[session_id] = seq + _PERSIST_LEASE_STRIDE
            self._persisted_last_cursor[session_id] = self._persisted_cursor_ceiling
        self._write_state_file(
            self._persisted_cursor_ceiling,
            dict(self._persisted_seq_ceiling),
            dict(self._persisted_last_cursor),
        )

    def flush_state(self) -> None:
        """Persist exact monotonic cursor/seq watermarks on graceful shutdown."""
        if self._state_path is None:
            return
        self._persisted_cursor_ceiling = self._cursor
        self._persisted_seq_ceiling = dict(self._session_seq)
        self._persisted_last_cursor = dict(self._session_last_cursor)
        self._write_state_file(
            self._cursor,
            dict(self._session_seq),
            dict(self._session_last_cursor),
        )

    def forget_session(self, session_id: str) -> None:
        """Remove replay watermarks/buffers for a permanently deleted session."""
        self._session_seq.pop(session_id, None)
        self._session_bufs.pop(session_id, None)
        self._session_last_evicted_cursor.pop(session_id, None)
        self._session_last_cursor.pop(session_id, None)
        self._persisted_seq_ceiling.pop(session_id, None)
        self._persisted_last_cursor.pop(session_id, None)
        if self._state_path is not None:
            self._write_state_file(
                max(self._cursor, self._persisted_cursor_ceiling),
                dict(self._persisted_seq_ceiling),
                dict(self._persisted_last_cursor),
            )

    @property
    def latest_cursor(self) -> int:
        return self._cursor

    def session_seq(self, session_id: str) -> int:
        return self._session_seq.get(session_id, 0)

    def session_cursor(self, session_id: str) -> int:
        return self._session_last_cursor.get(session_id, 0)

    def emit(
        self,
        session_id: str | None,
        event_type: str,
        payload: dict[str, Any],
        *,
        include_global: bool = True,
    ) -> dict[str, Any]:
        """Assign monotonic cursor + per-session seq, store in ring buffers, and broadcast."""
        self._cursor += 1
        cursor = self._cursor

        if session_id is not None:
            seq = self._session_seq.get(session_id, 0) + 1
            self._session_seq[session_id] = seq
            self._session_last_cursor[session_id] = cursor
        else:
            seq = 0

        self._maybe_persist_lease(session_id, seq)

        event: dict[str, Any] = {
            "frame": "event",
            "cursor": cursor,
            "seq": seq,
            "session_id": session_id,
            "type": event_type,
            "ts": utc_now_iso(),
            "payload": payload,
        }

        if include_global:
            if len(self._global_buf) == self._global_maxlen:
                self._global_last_evicted_cursor = self._global_buf[0]["cursor"]
            self._global_buf.append(event)

        if session_id is not None:
            sbuf = self._session_bufs.get(session_id)
            if sbuf is None:
                sbuf = deque(maxlen=self._session_maxlen)
                self._session_bufs[session_id] = sbuf
            if len(sbuf) == self._session_maxlen:
                self._session_last_evicted_cursor[session_id] = sbuf[0]["cursor"]
            sbuf.append(event)

        for sub in list(self._subscribers):
            if not include_global:
                if sub.single_session_id == session_id or (
                    sub.session_filter is not None
                    and session_id is not None
                    and session_id in sub.session_filter
                ):
                    sub.queue.put_nowait(event)
            elif sub.matches(event):
                sub.queue.put_nowait(event)

        return event

    def _compute_catchup(
        self,
        buf: deque[dict[str, Any]],
        last_evicted_cursor: int,
        after: int | None,
        latest_cursor: int,
        limit: int | None = None,
    ) -> ReplayCatchup:
        min_retained = buf[0]["cursor"] if buf else 0
        if after is None:
            return ReplayCatchup(
                after=None,
                truncated=False,
                min_cursor_retained=min_retained,
                latest_cursor=latest_cursor,
                events=[],
            )
        truncated = after > 0 and (last_evicted_cursor > after or after > latest_cursor)
        if truncated:
            return ReplayCatchup(
                after=after,
                truncated=True,
                min_cursor_retained=min_retained,
                latest_cursor=latest_cursor,
                events=[],
            )
        events = [ev for ev in buf if ev["cursor"] > after]
        if limit is not None:
            events = events[:limit]
        return ReplayCatchup(
            after=after,
            truncated=False,
            min_cursor_retained=min_retained,
            latest_cursor=latest_cursor,
            events=events,
        )

    def get_session_events_http(
        self,
        session_id: str,
        after: int = 0,
        limit: int = 500,
    ) -> dict[str, Any]:
        """Return HTTP catch-up response for GET /api/sessions/{session_id}/events."""
        sbuf = self._session_bufs.get(session_id)
        if sbuf is None:
            sbuf = deque()
        last_evicted = self._session_last_evicted_cursor.get(session_id, 0)
        latest = sbuf[-1]["cursor"] if sbuf else self._session_last_cursor.get(session_id, self._cursor)
        catchup = self._compute_catchup(
            sbuf,
            last_evicted_cursor=last_evicted,
            after=after,
            latest_cursor=latest,
            limit=max(1, min(limit, 2000)),
        )
        return {
            "session_id": session_id,
            "after": after,
            "min_cursor_retained": catchup.min_cursor_retained,
            "latest_cursor": catchup.latest_cursor,
            "truncated": catchup.truncated,
            "events": catchup.events,
        }

    def subscribe_global(
        self,
        after: int | None = None,
        session_ids: set[str] | None = None,
    ) -> tuple[ReplaySubscription, ReplayCatchup]:
        """Atomically register a global WS subscriber and compute its replay catch-up."""
        sub = ReplaySubscription(hub=self, session_filter=session_ids)
        self._subscribers.add(sub)
        catchup = self._compute_catchup(
            self._global_buf,
            last_evicted_cursor=self._global_last_evicted_cursor,
            after=after,
            latest_cursor=self._cursor,
        )
        if session_ids is not None and catchup.events:
            filtered = [ev for ev in catchup.events if sub.matches(ev)]
            catchup = ReplayCatchup(
                after=catchup.after,
                truncated=catchup.truncated,
                min_cursor_retained=catchup.min_cursor_retained,
                latest_cursor=catchup.latest_cursor,
                events=filtered,
            )
        return sub, catchup

    def subscribe_session(
        self,
        session_id: str,
        after: int | None = None,
    ) -> tuple[ReplaySubscription, ReplayCatchup]:
        """Atomically register a single-session WS subscriber and compute its replay catch-up."""
        sub = ReplaySubscription(hub=self, single_session_id=session_id)
        self._subscribers.add(sub)
        sbuf = self._session_bufs.get(session_id)
        if sbuf is None:
            sbuf = deque()
        last_evicted = self._session_last_evicted_cursor.get(session_id, 0)
        latest = sbuf[-1]["cursor"] if sbuf else self._session_last_cursor.get(session_id, self._cursor)
        catchup = self._compute_catchup(
            sbuf,
            last_evicted_cursor=last_evicted,
            after=after,
            latest_cursor=latest,
        )
        return sub, catchup

    def unsubscribe(self, sub: ReplaySubscription) -> None:
        self._subscribers.discard(sub)
