import { useState } from 'react';
import { ChevronDown, ChevronUp, HelpCircle, ShieldAlert } from 'lucide-react';
import type { AutoReviewMetadata, PendingPermission, PendingQuestion } from '../api/types';
import { pathBasename } from '../utils/format';

export interface AutoReviewDisplay {
  badge: string;
  detail?: string;
  escalated: boolean;
}

export function formatAutoReview(ar?: AutoReviewMetadata | null): AutoReviewDisplay | null {
  if (!ar || typeof ar !== 'object') return null;
  const decisionRaw = typeof ar.decision === 'string' ? ar.decision.trim().toLowerCase() : '';
  const escalated = decisionRaw === 'escalated' || decisionRaw === 'ask' || decisionRaw === 'review';
  const approved =
    decisionRaw === 'approved' ||
    decisionRaw === 'auto_approved' ||
    decisionRaw === 'allowed' ||
    decisionRaw === 'allow';
  const mode = typeof ar.mode === 'string' && ar.mode.trim() ? ar.mode.trim() : '';

  let triggerText = '';
  if (typeof ar.reason === 'string' && ar.reason.trim()) {
    triggerText = ar.reason.trim();
  } else if (typeof ar.trigger === 'string' && ar.trigger.trim()) {
    triggerText = ar.trigger.trim().replace(/_/g, ' ');
  } else if (ar.trigger && typeof ar.trigger === 'object') {
    const t = ar.trigger;
    if (typeof t.reason === 'string' && t.reason.trim()) {
      triggerText = t.reason.trim();
    } else if (typeof t.detail === 'string' && t.detail.trim()) {
      triggerText = t.detail.trim();
    } else if (typeof t.rule === 'string' && t.rule.trim()) {
      triggerText = t.rule.trim();
    } else if (typeof t.type === 'string' && t.type.trim()) {
      triggerText = t.type.trim().replace(/_/g, ' ');
    }
  }

  const badge = escalated
    ? 'Escalated'
    : approved
      ? 'Auto-approved'
      : decisionRaw
        ? decisionRaw.replace(/_/g, ' ')
        : 'Auto Review';

  const parts: string[] = [];
  if (mode) parts.push(`${mode} mode`);
  if (triggerText) parts.push(triggerText);

  return {
    badge,
    detail: parts.length > 0 ? parts.join(' · ') : undefined,
    escalated,
  };
}

interface DockedApprovalsProps {
  permissions: PendingPermission[];
  questions: PendingQuestion[];
  workspace?: string;
  onResolvePermission: (
    requestId: string,
    decision: 'allow_once' | 'allow_rule' | 'deny',
    optionId?: string | null
  ) => Promise<void>;
  onResolveQuestion: (
    requestId: string,
    action: 'accept' | 'decline' | 'cancel',
    answers: Record<string, unknown>
  ) => Promise<void>;
}

function QuestionCard({
  question,
  onResolve,
}: {
  question: PendingQuestion;
  onResolve: DockedApprovalsProps['onResolveQuestion'];
}) {
  const props = question.requested_schema?.properties || {};
  const required = new Set(question.requested_schema?.required || []);
  const keys = Object.keys(props);

  const [answers, setAnswers] = useState<Record<string, unknown>>(() => {
    const init: Record<string, unknown> = {};
    for (const k of keys) {
      const schema = props[k];
      if (schema?.default !== undefined) {
        init[k] = schema.default;
      } else if (schema?.type === 'boolean') {
        init[k] = false;
      } else {
        init[k] = '';
      }
    }
    return init;
  });
  const [busy, setBusy] = useState(false);

  const isFieldValid = (k: string): boolean => {
    const schema = props[k];
    const val = answers[k];
    if (schema?.type === 'boolean') return true;
    const str = val == null ? '' : String(val).trim();
    if (required.has(k) && !str) return false;
    if (str && (schema?.type === 'integer' || schema?.type === 'number')) {
      const num = Number(str);
      if (Number.isNaN(num)) return false;
      if (schema.type === 'integer' && !Number.isInteger(num)) return false;
    }
    return true;
  };

  const canAccept = keys.every(isFieldValid);

  function buildTypedPayload(): Record<string, unknown> {
    const out: Record<string, unknown> = {};
    for (const k of keys) {
      const schema = props[k];
      const val = answers[k];
      if (schema?.type === 'boolean') {
        out[k] = Boolean(val);
      } else if (schema?.type === 'integer' || schema?.type === 'number') {
        const s = String(val ?? '').trim();
        if (s !== '') out[k] = Number(s);
      } else {
        out[k] = String(val ?? '');
      }
    }
    return out;
  }

  async function submit(action: 'accept' | 'decline' | 'cancel') {
    setBusy(true);
    try {
      await onResolve(question.request_id, action, action === 'accept' ? buildTypedPayload() : {});
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="rounded-2xl bg-stratum-base border border-signal-cyan/60 p-3.5 space-y-3">
      <div className="flex items-start gap-2.5">
        <HelpCircle className="w-4 h-4 text-signal-cyan shrink-0 mt-0.5" />
        <div className="min-w-0 flex-1">
          <div className="text-[11px] font-mono uppercase tracking-wider text-signal-cyan">
            Question from Agent
          </div>
          <p className="text-sm text-ink-primary mt-0.5">{question.message}</p>
        </div>
      </div>

      {keys.length > 0 && (
        <div className="space-y-2.5">
          {keys.map((key) => {
            const schema = props[key];
            const choices = schema.enum || schema.items?.enum;
            const enumNames = schema.enumNames;
            const isBool = schema.type === 'boolean';
            const isNumeric = schema.type === 'integer' || schema.type === 'number';
            const invalid = !isFieldValid(key);

            return (
              <div key={key} className="space-y-1">
                <label className="block text-xs text-ink-secondary">
                  {schema.title || key}
                  {required.has(key) && <span className="text-signal-amber ml-1">*</span>}
                </label>
                {schema.description && schema.description !== schema.title && (
                  <p className="text-[11px] text-ink-muted">{schema.description}</p>
                )}

                {isBool ? (
                  <label className="inline-flex items-center gap-2 text-xs font-mono text-ink-primary cursor-pointer pt-0.5">
                    <input
                      type="checkbox"
                      checked={Boolean(answers[key])}
                      onChange={(e) =>
                        setAnswers((prev) => ({ ...prev, [key]: e.target.checked }))
                      }
                      className="accent-signal-cyan w-4 h-4"
                    />
                    {Boolean(answers[key]) ? 'Enabled (true)' : 'Disabled (false)'}
                  </label>
                ) : choices && choices.length > 0 ? (
                  <div className="flex flex-wrap gap-1.5">
                    {choices.map((opt, idx) => (
                      <button
                        key={opt}
                        type="button"
                        onClick={() => setAnswers((prev) => ({ ...prev, [key]: opt }))}
                        className={`px-3 py-1.5 rounded-full text-xs border transition-colors ${
                          String(answers[key]) === opt
                            ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                            : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                        }`}
                      >
                        {enumNames?.[idx] || opt}
                      </button>
                    ))}
                  </div>
                ) : (
                  <input
                    type={isNumeric ? 'number' : 'text'}
                    step={schema.type === 'integer' ? '1' : 'any'}
                    value={String(answers[key] ?? '')}
                    onChange={(e) => setAnswers((prev) => ({ ...prev, [key]: e.target.value }))}
                    placeholder={isNumeric ? 'Enter a number…' : 'Type answer…'}
                    className={`w-full h-10 rounded-[10px] bg-stratum-well border px-3 text-xs text-ink-primary placeholder:text-ink-muted ${
                      invalid ? 'border-signal-crimson' : 'border-hairline'
                    }`}
                  />
                )}
              </div>
            );
          })}
        </div>
      )}

      <div className="flex flex-wrap gap-2 justify-end">
        <button
          type="button"
          disabled={busy}
          onClick={() => void submit('cancel')}
          className="h-9 px-3 rounded-full bg-stratum-well border border-hairline text-xs text-ink-muted hover:text-ink-primary"
        >
          Cancel
        </button>
        <button
          type="button"
          disabled={busy}
          onClick={() => void submit('decline')}
          className="h-9 px-3.5 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary"
        >
          Decline
        </button>
        <button
          type="button"
          disabled={busy || !canAccept}
          onClick={() => void submit('accept')}
          className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold disabled:opacity-40"
        >
          Submit Answer
        </button>
      </div>
    </div>
  );
}

export function DockedApprovals({
  permissions,
  questions,
  workspace,
  onResolvePermission,
  onResolveQuestion,
}: DockedApprovalsProps) {
  const [busyId, setBusyId] = useState<string | null>(null);
  const [expandedDetails, setExpandedDetails] = useState<Record<string, boolean>>({});

  if (permissions.length === 0 && questions.length === 0) return null;

  async function handleDecision(
    requestId: string,
    decision: 'allow_once' | 'allow_rule' | 'deny',
    optionId?: string | null
  ) {
    setBusyId(requestId);
    try {
      await onResolvePermission(requestId, decision, optionId);
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="px-3 sm:px-4 pt-2 pb-1 space-y-2 bg-chassis-void border-t border-hairline">
      {permissions.map((perm) => {
        const rawInput = perm.tool_call?.rawInput ?? perm.tool_call?.raw_input;
        const inputText =
          typeof rawInput === 'string'
            ? rawInput
            : rawInput != null
              ? JSON.stringify(rawInput, null, 2)
              : '';
        const isBusy = busyId === perm.request_id;
        const options = perm.options || [];
        const allowOnceOpt = options.find((o) => o.kind === 'allow_once');
        const allowAlwaysOpt = options.find((o) => o.kind === 'allow_always');
        const denyOpt = options.find((o) => o.kind === 'reject_once' || o.kind === 'reject_always');
        const showAlwaysAllow = options.length === 0 || Boolean(allowAlwaysOpt);
        const isExpanded = Boolean(expandedDetails[perm.request_id]);
        const isLongInput = inputText.length > 220 || inputText.split('\n').length > 4;
        const autoReviewInfo = formatAutoReview(perm.auto_review);

        return (
          <div
            key={perm.request_id}
            className="rounded-2xl bg-stratum-base border border-signal-amber/70 p-3.5 space-y-2.5"
          >
            <div className="flex items-start justify-between gap-2.5">
              <div className="flex items-start gap-2.5 min-w-0 flex-1">
                <div className="w-7 h-7 rounded-full bg-signal-amber-dim flex items-center justify-center shrink-0">
                  <ShieldAlert className="w-4 h-4 text-signal-amber" />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-[11px] font-mono uppercase tracking-wider text-signal-amber">
                      Approval Required
                    </span>
                    {perm.tool_call?.kind && (
                      <span className="text-[10.5px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-secondary">
                        {perm.tool_call.kind}
                      </span>
                    )}
                    {autoReviewInfo && (
                      <span
                        data-testid="auto-review-badge"
                        className="text-[10.5px] font-mono px-1.5 py-0.5 rounded bg-signal-amber-dim border border-signal-amber/40 text-signal-amber"
                      >
                        {autoReviewInfo.badge}
                      </span>
                    )}
                    {workspace && (
                      <span className="text-[10px] font-mono text-ink-muted">
                        Scoped to {pathBasename(workspace)}
                      </span>
                    )}
                  </div>
                  <div className="text-sm font-medium text-ink-primary mt-0.5 truncate">
                    {perm.tool_call?.title || 'Tool execution'}
                  </div>
                  {autoReviewInfo?.detail && (
                    <div
                      data-testid="auto-review-detail"
                      className="text-[11px] font-mono text-ink-secondary mt-0.5 truncate"
                    >
                      Auto Review: {autoReviewInfo.detail}
                    </div>
                  )}
                </div>
              </div>
              {inputText && isLongInput && (
                <button
                  type="button"
                  onClick={() =>
                    setExpandedDetails((prev) => ({
                      ...prev,
                      [perm.request_id]: !prev[perm.request_id],
                    }))
                  }
                  className="shrink-0 text-[11px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-0.5"
                >
                  {isExpanded ? (
                    <>
                      Less <ChevronUp className="w-3.5 h-3.5" />
                    </>
                  ) : (
                    <>
                      Details <ChevronDown className="w-3.5 h-3.5" />
                    </>
                  )}
                </button>
              )}
            </div>

            {inputText && (
              <pre
                className={`rounded-[10px] bg-stratum-well border border-hairline p-2.5 text-[11.5px] font-mono text-ink-secondary overflow-x-auto m-0 ${
                  isExpanded ? 'max-h-72' : 'max-h-24'
                }`}
              >
                {inputText}
              </pre>
            )}

            <div className="flex flex-wrap gap-2 justify-center pt-2">
              <button
                type="button"
                disabled={isBusy}
                onClick={() =>
                  void handleDecision(perm.request_id, 'deny', denyOpt?.optionId)
                }
                className="h-10 px-4 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-xs font-medium disabled:opacity-45"
              >
                {denyOpt?.name || 'Deny'}
              </button>
              {showAlwaysAllow && (
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() =>
                    void handleDecision(
                      perm.request_id,
                      'allow_rule',
                      allowAlwaysOpt?.optionId
                    )
                  }
                  className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-ink-primary text-xs font-medium hover:border-hairline-strong disabled:opacity-45"
                >
                  Always allow in project
                </button>
              )}
              <button
                type="button"
                disabled={isBusy}
                onClick={() =>
                  void handleDecision(
                    perm.request_id,
                    'allow_once',
                    allowOnceOpt?.optionId
                  )
                }
                className="h-10 px-4 rounded-full bg-signal-amber text-ink-inverse text-xs font-semibold disabled:opacity-45"
              >
                {allowOnceOpt?.name || 'Allow once'}
              </button>
            </div>
          </div>
        );
      })}

      {questions.map((q) => (
        <QuestionCard key={q.request_id} question={q} onResolve={onResolveQuestion} />
      ))}
    </div>
  );
}
