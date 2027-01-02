import { useId, useRef, useState } from 'react';
import { AlertCircle, ChevronDown, ChevronUp, HelpCircle, ShieldAlert } from 'lucide-react';
import { FormField } from './ui/FormField';
import { TextInput } from './ui/FormControls';
import { DisclosureButton } from './ui/StatefulButtons';
import { ScrollableRegion } from './ScrollableRegion';
import type {
  AutoReviewMetadata,
  PendingPermission,
  PendingQuestion,
  QuestionPropertySchema,
} from '../api/types';
import { formatUserError } from '../utils/errors';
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

interface ParsedChoiceOption {
  value: string;
  label: string;
}

function parseTitledChoices(
  entries?: Array<{ const?: string; enum?: string[]; title?: string; description?: string }>
): ParsedChoiceOption[] {
  if (!Array.isArray(entries) || entries.length === 0) return [];
  const out: ParsedChoiceOption[] = [];
  for (const entry of entries) {
    if (!entry || typeof entry !== 'object') continue;
    const rawVal =
      typeof entry.const === 'string'
        ? entry.const
        : Array.isArray(entry.enum) && entry.enum.length === 1 && typeof entry.enum[0] === 'string'
          ? entry.enum[0]
          : null;
    if (rawVal === null) continue;
    const label =
      (typeof entry.title === 'string' && entry.title.trim()) ||
      (typeof entry.description === 'string' && entry.description.trim()) ||
      rawVal;
    out.push({ value: rawVal, label });
  }
  return out;
}

function parseEnumChoices(values?: string[], names?: string[]): ParsedChoiceOption[] {
  if (!Array.isArray(values) || values.length === 0) return [];
  return values.map((val, idx) => ({
    value: val,
    label: (names?.[idx] && names[idx].trim()) || val,
  }));
}

function resolveQuestionChoices(schema?: QuestionPropertySchema): {
  isMulti: boolean;
  options: ParsedChoiceOption[];
} {
  if (!schema) return { isMulti: false, options: [] };
  const isArray = schema.type === 'array' || Boolean(schema.items);
  if (isArray && schema.items) {
    const titled =
      parseTitledChoices(schema.items.anyOf) ||
      [];
    const options =
      titled.length > 0
        ? titled
        : parseTitledChoices(schema.items.oneOf).length > 0
          ? parseTitledChoices(schema.items.oneOf)
          : parseEnumChoices(schema.items.enum, schema.items.enumNames);
    if (options.length > 0) {
      return { isMulti: true, options };
    }
  }
  const singleTitled = parseTitledChoices(schema.oneOf);
  const singleAny = singleTitled.length > 0 ? singleTitled : parseTitledChoices(schema.anyOf);
  const options =
    singleAny.length > 0 ? singleAny : parseEnumChoices(schema.enum, schema.enumNames);
  return { isMulti: false, options };
}

function formatMultiSelectConstraintHint(minItems?: number, maxItems?: number): string | undefined {
  const hasMin = typeof minItems === 'number' && minItems > 0;
  const hasMax = typeof maxItems === 'number' && maxItems > 0;
  if (hasMin && hasMax) {
    if (minItems === maxItems) {
      return `Select ${minItems} option${minItems === 1 ? '' : 's'}`;
    }
    return `Select ${minItems}–${maxItems} options`;
  }
  if (hasMin) {
    return `Select at least ${minItems} option${minItems === 1 ? '' : 's'}`;
  }
  if (hasMax) {
    return `Select up to ${maxItems} option${maxItems === 1 ? '' : 's'}`;
  }
  return undefined;
}

function formatNumericConstraintHint(type?: string): string | undefined {
  if (type === 'integer') return 'Whole number';
  if (type === 'number') return 'Decimal number';
  return undefined;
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
      const { isMulti } = resolveQuestionChoices(schema);
      if (schema?.default !== undefined) {
        init[k] = schema.default;
      } else if (schema?.type === 'boolean') {
        init[k] = false;
      } else if (isMulti || schema?.type === 'array') {
        init[k] = [];
      } else {
        init[k] = '';
      }
    }
    return init;
  });
  const cardId = useId();
  const fieldControlRefs = useRef<Record<string, HTMLElement | null>>({});
  const [busy, setBusy] = useState(false);
  const [touched, setTouched] = useState<Record<string, boolean>>({});
  const [attemptedSubmit, setAttemptedSubmit] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [lastFailedAction, setLastFailedAction] = useState<'accept' | 'decline' | 'cancel' | null>(
    null
  );

  const clearSubmitError = () => {
    setSubmitError(null);
    setLastFailedAction(null);
  };

  const markTouched = (k: string) => {
    setTouched((prev) => (prev[k] ? prev : { ...prev, [k]: true }));
  };

  const getFieldError = (k: string): string | null => {
    const schema = props[k];
    const val = answers[k];
    const { isMulti, options } = resolveQuestionChoices(schema);
    if (schema?.type === 'boolean') return null;
    if (isMulti || schema?.type === 'array') {
      const arr = Array.isArray(val) ? val : [];
      if (
        typeof schema?.minItems === 'number' &&
        schema.minItems > 1 &&
        (required.has(k) || arr.length > 0) &&
        arr.length < schema.minItems
      ) {
        return `Select at least ${schema.minItems} options.`;
      }
      if (required.has(k) && arr.length === 0) return 'Select at least one option.';
      if (
        typeof schema?.minItems === 'number' &&
        (required.has(k) || arr.length > 0) &&
        arr.length < schema.minItems
      ) {
        return `Select at least ${schema.minItems} option${schema.minItems === 1 ? '' : 's'}.`;
      }
      if (typeof schema?.maxItems === 'number' && arr.length > schema.maxItems) {
        return `Select at most ${schema.maxItems} option${schema.maxItems === 1 ? '' : 's'}.`;
      }
      return null;
    }
    const str = val == null ? '' : String(val).trim();
    if (required.has(k) && !str) {
      return options.length > 0 ? 'Select an option.' : 'This field is required.';
    }
    if (str && (schema?.type === 'integer' || schema?.type === 'number')) {
      const num = Number(str);
      if (Number.isNaN(num)) return 'Enter a valid number.';
      if (schema.type === 'integer' && !Number.isInteger(num)) return 'Enter a whole number.';
    }
    return null;
  };

  function buildTypedPayload(): Record<string, unknown> {
    const out: Record<string, unknown> = {};
    for (const k of keys) {
      const schema = props[k];
      const val = answers[k];
      const { isMulti, options } = resolveQuestionChoices(schema);
      if (schema?.type === 'boolean') {
        out[k] = Boolean(val);
      } else if (isMulti || schema?.type === 'array') {
        const arr = Array.isArray(val) ? val.map((item) => String(item)) : [];
        if (arr.length > 0) {
          out[k] = arr;
        }
      } else if (schema?.type === 'integer' || schema?.type === 'number') {
        const s = String(val ?? '').trim();
        if (s !== '') out[k] = Number(s);
      } else if (options.length > 0) {
        const s = val == null ? '' : String(val);
        if (s !== '') out[k] = s;
      } else {
        const s = val == null ? '' : String(val);
        if (s.trim() !== '' || required.has(k)) {
          out[k] = s;
        }
      }
    }
    return out;
  }

  async function submit(action: 'accept' | 'decline' | 'cancel') {
    clearSubmitError();
    if (action === 'accept') {
      setAttemptedSubmit(true);
      const firstInvalidKey = keys.find((k) => getFieldError(k) !== null);
      if (firstInvalidKey) {
        fieldControlRefs.current[firstInvalidKey]?.focus();
        return;
      }
    }
    setBusy(true);
    try {
      await onResolve(question.request_id, action, action === 'accept' ? buildTypedPayload() : {});
    } catch (err) {
      setSubmitError(formatUserError(err, 'Failed to submit answer.'));
      setLastFailedAction(action);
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
          {keys.map((key, idx) => {
            const schema = props[key];
            const { isMulti, options } = resolveQuestionChoices(schema);
            const isBool = schema.type === 'boolean';
            const isNumeric = schema.type === 'integer' || schema.type === 'number';
            const fieldLabel = schema.title || key;
            const fieldHint =
              schema.description && schema.description !== schema.title
                ? schema.description
                : undefined;
            const showError = Boolean(touched[key] || attemptedSubmit);
            const fieldError = showError ? getFieldError(key) : null;
            const isRequired = required.has(key);

            if (isBool) {
              return (
                <FormField
                  key={key}
                  label={fieldLabel}
                  required={isRequired}
                  hint={fieldHint}
                  className="space-y-1"
                  labelClassName="block text-xs text-ink-secondary"
                >
                  {(field) => (
                    <div className="inline-flex items-center gap-2 text-xs font-mono text-ink-primary pt-0.5">
                      <input
                        {...field}
                        ref={(el) => {
                          fieldControlRefs.current[key] = el;
                        }}
                        type="checkbox"
                        checked={Boolean(answers[key])}
                        onChange={(e) => {
                          clearSubmitError();
                          setAnswers((prev) => ({ ...prev, [key]: e.target.checked }));
                        }}
                        className="accent-signal-cyan w-4 h-4 cursor-pointer"
                      />
                      <label htmlFor={field.id} className="cursor-pointer">
                        {Boolean(answers[key]) ? 'Enabled (true)' : 'Disabled (false)'}
                      </label>
                    </div>
                  )}
                </FormField>
              );
            }

            if (options.length > 0) {
              const safeKey = `${key.replace(/[^a-zA-Z0-9_-]/g, '_')}-${idx}`;
              const hintId = fieldHint ? `${cardId}-${safeKey}-hint` : undefined;
              const errorId = fieldError ? `${cardId}-${safeKey}-error` : undefined;
              const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined;
              const selectionHint = isMulti
                ? formatMultiSelectConstraintHint(schema.minItems, schema.maxItems)
                : undefined;

              return (
                <fieldset
                  key={key}
                  aria-describedby={describedBy}
                  className="space-y-1 border-0 p-0 m-0 min-w-0"
                >
                  <legend className="w-full flex items-center justify-between gap-2 text-xs text-ink-secondary">
                    <span>
                      {fieldLabel}
                      {isRequired && (
                        <span aria-hidden="true" className="text-signal-amber ml-1">
                          *
                        </span>
                      )}
                    </span>
                    {selectionHint && (
                      <span className="text-[11px] text-ink-muted font-normal">
                        {selectionHint}
                      </span>
                    )}
                  </legend>
                  {fieldHint && (
                    <p id={hintId} className="text-[11px] text-ink-muted">
                      {fieldHint}
                    </p>
                  )}
                  <div className="flex flex-wrap gap-1.5">
                    {isMulti
                      ? options.map((opt, optIdx) => {
                          const currentArr = Array.isArray(answers[key])
                            ? (answers[key] as string[])
                            : [];
                          const active = currentArr.includes(opt.value);
                          return (
                            <button
                              key={opt.value}
                              ref={
                                optIdx === 0
                                  ? (el) => {
                                      fieldControlRefs.current[key] = el;
                                    }
                                  : undefined
                              }
                              type="button"
                              aria-pressed={active}
                              onClick={() => {
                                clearSubmitError();
                                markTouched(key);
                                setAnswers((prev) => {
                                  const existing = Array.isArray(prev[key])
                                    ? (prev[key] as string[])
                                    : [];
                                  const nextSet = new Set(existing);
                                  if (nextSet.has(opt.value)) {
                                    nextSet.delete(opt.value);
                                  } else {
                                    nextSet.add(opt.value);
                                  }
                                  const ordered = options
                                    .map((o) => o.value)
                                    .filter((v) => nextSet.has(v));
                                  return { ...prev, [key]: ordered };
                                });
                              }}
                              className={`px-3 py-1.5 rounded-full text-xs border transition-colors ${
                                active
                                  ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                                  : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                              }`}
                            >
                              {opt.label}
                            </button>
                          );
                        })
                      : options.map((opt, optIdx) => {
                          const active = String(answers[key] ?? '') === opt.value;
                          return (
                            <button
                              key={opt.value}
                              ref={
                                optIdx === 0
                                  ? (el) => {
                                      fieldControlRefs.current[key] = el;
                                    }
                                  : undefined
                              }
                              type="button"
                              aria-pressed={active}
                              onClick={() => {
                                clearSubmitError();
                                markTouched(key);
                                setAnswers((prev) => ({
                                  ...prev,
                                  [key]: active && !required.has(key) ? '' : opt.value,
                                }));
                              }}
                              className={`px-3 py-1.5 rounded-full text-xs border transition-colors ${
                                active
                                  ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                                  : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                              }`}
                            >
                              {opt.label}
                            </button>
                          );
                        })}
                  </div>
                  {fieldError && (
                    <p
                      id={errorId}
                      role="alert"
                      className="text-[11px] font-mono text-signal-crimson leading-snug"
                    >
                      {fieldError}
                    </p>
                  )}
                </fieldset>
              );
            }

            const numericHint = isNumeric ? formatNumericConstraintHint(schema.type) : undefined;

            return (
              <FormField
                key={key}
                label={fieldLabel}
                required={isRequired}
                hint={fieldHint}
                error={fieldError}
                labelAction={
                  numericHint ? (
                    <span className="text-[11px] text-ink-muted">{numericHint}</span>
                  ) : undefined
                }
                className="space-y-1"
                labelClassName="block text-xs text-ink-secondary"
              >
                {(field) => (
                  <TextInput
                    {...field}
                    ref={(el) => {
                      fieldControlRefs.current[key] = el;
                    }}
                    invalid={Boolean(fieldError)}
                    type={isNumeric ? 'number' : 'text'}
                    step={schema.type === 'integer' ? '1' : 'any'}
                    value={String(answers[key] ?? '')}
                    onBlur={() => markTouched(key)}
                    onChange={(e) => {
                      clearSubmitError();
                      markTouched(key);
                      setAnswers((prev) => ({ ...prev, [key]: e.target.value }));
                    }}
                    placeholder={
                      schema.type === 'integer'
                        ? 'Enter a whole number…'
                        : isNumeric
                          ? 'Enter a number…'
                          : 'Type answer…'
                    }
                    className="w-full h-10 rounded-[10px] px-3 text-xs"
                  />
                )}
              </FormField>
            );
          })}
        </div>
      )}

      {submitError && (
        <div
          role="alert"
          className="rounded-lg bg-signal-crimson-dim/60 border border-signal-crimson/50 px-3 py-2 flex items-center justify-between gap-3"
        >
          <div className="flex items-center gap-2 min-w-0">
            <AlertCircle className="w-4 h-4 text-signal-crimson shrink-0" />
            <span className="text-xs text-signal-crimson break-words">{submitError}</span>
          </div>
          <button
            type="button"
            disabled={busy}
            onClick={() => void submit(lastFailedAction ?? 'accept')}
            className="shrink-0 h-7 px-3 rounded-full border border-signal-crimson/60 text-[11px] font-mono text-signal-crimson hover:bg-signal-crimson/10 transition-colors disabled:opacity-45"
          >
            Retry
          </button>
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
          disabled={busy}
          onClick={() => void submit('accept')}
          className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold disabled:opacity-40"
        >
          Submit Answer
        </button>
      </div>
    </div>
  );
}

interface PermissionErrorState {
  message: string;
  decision: 'allow_once' | 'allow_rule' | 'deny';
  optionId?: string | null;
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
  const [permErrors, setPermErrors] = useState<Record<string, PermissionErrorState>>({});
  const approvalPayloadIdPrefix = useId();

  if (permissions.length === 0 && questions.length === 0) return null;

  async function handleDecision(
    requestId: string,
    decision: 'allow_once' | 'allow_rule' | 'deny',
    optionId?: string | null
  ) {
    setPermErrors((prev) => {
      if (!prev[requestId]) return prev;
      const next = { ...prev };
      delete next[requestId];
      return next;
    });
    setBusyId(requestId);
    try {
      await onResolvePermission(requestId, decision, optionId);
    } catch (err) {
      setPermErrors((prev) => ({
        ...prev,
        [requestId]: {
          message: formatUserError(err, 'Failed to resolve permission.'),
          decision,
          optionId,
        },
      }));
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="px-3 sm:px-4 pt-2 pb-1 space-y-2 bg-chassis-void border-t border-hairline">
      {permissions.map((perm, idx) => {
        const rawInput = perm.tool_call?.rawInput ?? perm.tool_call?.raw_input;
        const payloadId = `${approvalPayloadIdPrefix}-payload-${idx}`;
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
                <DisclosureButton
                  expanded={isExpanded}
                  controlsId={payloadId}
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
                      Less <ChevronUp className="w-3.5 h-3.5" aria-hidden="true" />
                    </>
                  ) : (
                    <>
                      Details <ChevronDown className="w-3.5 h-3.5" aria-hidden="true" />
                    </>
                  )}
                </DisclosureButton>
              )}
            </div>

            {inputText && (
              <ScrollableRegion
                as="pre"
                id={payloadId}
                label={
                  perm.tool_call?.title
                    ? `Approval payload for ${perm.tool_call.title}`
                    : 'Approval payload'
                }
                className={`rounded-[10px] bg-stratum-well border border-hairline p-2.5 text-[11.5px] font-mono text-ink-secondary overflow-x-auto m-0 ${
                  isExpanded ? 'max-h-72' : 'max-h-24'
                }`}
              >
                {inputText}
              </ScrollableRegion>
            )}

            {permErrors[perm.request_id] && (
              <div
                role="alert"
                className="rounded-lg bg-signal-crimson-dim/60 border border-signal-crimson/50 px-3 py-2 flex items-center justify-between gap-3"
              >
                <div className="flex items-center gap-2 min-w-0">
                  <AlertCircle className="w-4 h-4 text-signal-crimson shrink-0" />
                  <span className="text-xs text-signal-crimson break-words">
                    {permErrors[perm.request_id].message}
                  </span>
                </div>
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => {
                    const failed = permErrors[perm.request_id];
                    if (failed) {
                      void handleDecision(perm.request_id, failed.decision, failed.optionId);
                    }
                  }}
                  className="shrink-0 h-7 px-3 rounded-full border border-signal-crimson/60 text-[11px] font-mono text-signal-crimson hover:bg-signal-crimson/10 transition-colors disabled:opacity-45"
                >
                  Retry
                </button>
              </div>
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
