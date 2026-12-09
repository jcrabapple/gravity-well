import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { reduceEventsToTimeline } from '../components/ChatConsole';
import { DockedApprovals, formatAutoReview } from '../components/DockedApprovals';
import type { GatewayEvent, PendingPermission } from '../api/types';

afterEach(() => {
  cleanup();
});

describe('autoReview metadata & multimodal attachments', () => {
  it('formats autoReview escalated and auto-approved payloads', () => {
    const escalated = formatAutoReview({
      decision: 'escalated',
      mode: 'auto',
      trigger: { type: 'default_fallback' },
    });
    expect(escalated).toEqual({
      badge: 'Escalated',
      detail: 'auto mode · default fallback',
      escalated: true,
    });

    const approved = formatAutoReview({
      decision: 'auto_approved',
      mode: 'accept-edits',
      trigger: { reason: 'workspace git edit' },
    });
    expect(approved).toEqual({
      badge: 'Auto-approved',
      detail: 'accept-edits mode · workspace git edit',
      escalated: false,
    });

    expect(formatAutoReview(undefined)).toBeNull();
  });

  it('renders autoReview badge and escalation reason in DockedApprovals', () => {
    const perm: PendingPermission = {
      request_id: 'perm_ar_1',
      tool_call: {
        toolCallId: 'tc_1',
        kind: 'execute',
        title: 'echo test >> ~/.bashrc',
        rawInput: { CommandLine: 'echo test >> ~/.bashrc' },
      },
      options: [
        { optionId: 'allow', name: 'Allow', kind: 'allow_once' },
        { optionId: 'deny', name: 'Deny', kind: 'reject_once' },
      ],
      auto_review: {
        decision: 'escalated',
        mode: 'auto',
        trigger: { type: 'default_fallback' },
      },
    };

    render(
      <DockedApprovals
        permissions={[perm]}
        questions={[]}
        workspace="/home/jason/projects/demo"
        onResolvePermission={vi.fn().mockResolvedValue(undefined)}
        onResolveQuestion={vi.fn().mockResolvedValue(undefined)}
      />
    );

    expect(screen.getByTestId('auto-review-badge').textContent).toBe('Escalated');
    expect(screen.getByTestId('auto-review-detail').textContent).toContain(
      'auto mode · default fallback'
    );
  });

  it('preserves autoReview across tool_call_update events and multimodal attachment metadata', () => {
    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 'sess_1',
        type: 'user_message_chunk',
        ts: '2026-12-09T12:00:00Z',
        payload: {
          text: 'Transcribe and inspect',
          attachments: [
            { attachment_id: 'att_1', filename: 'voice.wav', mime_type: 'audio/wav' },
            { attachment_id: 'att_2', filename: 'clip.mp4', mime_type: 'video/mp4' },
            { attachment_id: 'att_3', filename: 'spec.pdf', mime_type: 'application/pdf' },
          ],
        },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 'sess_1',
        type: 'tool_call',
        ts: '2026-12-09T12:00:01Z',
        payload: {
          tool_call_id: 'tc_9',
          title: 'echo test >> ~/.bashrc',
          kind: 'execute',
          status: 'in_progress',
        },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 'sess_1',
        type: 'tool_call_update',
        ts: '2026-12-09T12:00:02Z',
        payload: {
          tool_call_id: 'tc_9',
          status: 'pending',
          auto_review: {
            decision: 'escalated',
            mode: 'auto',
            trigger: { type: 'default_fallback' },
          },
        },
      },
      {
        cursor: 4,
        seq: 4,
        session_id: 'sess_1',
        type: 'tool_call_update',
        ts: '2026-12-09T12:00:03Z',
        payload: {
          tool_call_id: 'tc_9',
          status: 'failed',
        },
      },
    ];

    const timeline = reduceEventsToTimeline(events);
    expect(timeline).toHaveLength(2);
    expect(timeline[0].attachments?.map((a) => a.mime_type)).toEqual([
      'audio/wav',
      'video/mp4',
      'application/pdf',
    ]);
    expect(timeline[1].kind).toBe('tool');
    expect(timeline[1].toolStatus).toBe('failed');
    expect(timeline[1].autoReview).toEqual({
      decision: 'escalated',
      mode: 'auto',
      trigger: { type: 'default_fallback' },
    });
  });
});
