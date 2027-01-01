export interface LabeledOption<T extends string = string> {
  value: T;
  label: string;
  detail?: string;
  description?: string;
}

export interface SettingLabelMeta {
  label: string;
  description: string;
}

/**
 * Converts unknown backend enum or schema values (snake_case, kebab-case,
 * dotted keys, or camelCase) into a readable spaced label.
 */
export function humanizeEnumValue(value?: string | null): string {
  const raw = (value ?? '').trim();
  if (!raw) return '';
  const spaced = raw
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
    .replace(/[_.-]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!spaced) return '';
  return spaced.charAt(0).toUpperCase() + spaced.slice(1).toLowerCase();
}

export function formatOptionWithDetail(option: LabeledOption): string {
  return option.detail ? `${option.label} (${option.detail})` : option.label;
}

// ── General Settings ─────────────────────────────────────────────────────────

export const GENERAL_SETTING_LABELS: Record<string, SettingLabelMeta> = {
  previewFeatures: {
    label: 'Preview features',
    description: 'Enable experimental Gemini features',
  },
  enablePromptCompletion: {
    label: 'Prompt autocomplete',
    description: 'Suggest prompt completions as you type',
  },
};

export function getGeneralSettingLabel(key?: string | null): string {
  if (!key) return '';
  const normalized = key.startsWith('general.') ? key.slice('general.'.length) : key;
  return GENERAL_SETTING_LABELS[normalized]?.label ?? humanizeEnumValue(normalized);
}

// ── Antigravity CLI Settings ─────────────────────────────────────────────────

export const CLI_SETTING_LABELS: Record<string, SettingLabelMeta> = {
  agentMode: {
    label: 'Agent mode',
    description: 'How the agent handles edits and approvals',
  },
  toolPermission: {
    label: 'Tool permissions',
    description: 'When to ask before running tools',
  },
  artifactReviewPolicy: {
    label: 'Artifact review',
    description: 'When to pause for artifact review',
  },
  queuedMessages: {
    label: 'Follow-up messages',
    description: 'How messages sent during a reply are handled',
  },
  verbosity: {
    label: 'Output detail',
    description: 'How much detail the agent includes in responses',
  },
  enableTerminalSandbox: {
    label: 'Terminal sandbox',
    description: 'Isolate terminal commands inside a sandbox',
  },
  allowNonWorkspaceAccess: {
    label: 'Allow access outside workspace',
    description: 'Permit reading or editing files outside the project folder',
  },
  useG1Credits: {
    label: 'Use Google One AI credits',
    description: 'Allow paid credits when standard quota is reached',
  },
  notifications: {
    label: 'CLI notifications',
    description: 'Show notifications when tasks finish or need input',
  },
};

export function getCliSettingLabel(key?: string | null): string {
  if (!key) return '';
  return CLI_SETTING_LABELS[key]?.label ?? humanizeEnumValue(key);
}

export const AGENT_MODE_OPTIONS: readonly LabeledOption[] = [
  { value: '', label: 'Ask', detail: 'default' },
  { value: 'accept-edits', label: 'Accept edits' },
  { value: 'auto', label: 'Auto', detail: 'high risk' },
  { value: 'plan', label: 'Plan' },
];

export function getAgentModeLabel(value?: string | null): string {
  if (value == null) return '';
  if (value === '' || value === 'default') return 'Ask';
  const match = AGENT_MODE_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export const TOOL_PERMISSION_OPTIONS: readonly LabeledOption[] = [
  { value: 'request-review', label: 'Ask for review' },
  { value: 'proceed-in-sandbox', label: 'Auto-run in sandbox' },
  { value: 'always-proceed', label: 'Always allow', detail: 'high risk' },
  { value: 'strict', label: 'Strict', detail: 'ask for everything' },
];

export function getToolPermissionLabel(value?: string | null): string {
  if (!value) return '';
  const match = TOOL_PERMISSION_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export const ARTIFACT_REVIEW_POLICY_OPTIONS: readonly LabeledOption[] = [
  { value: 'asks-for-review', label: 'Ask for review' },
  { value: 'agent-decides', label: 'Let agent decide' },
  { value: 'always-proceed', label: 'Auto-approve' },
];

export function getArtifactReviewPolicyLabel(value?: string | null): string {
  if (!value) return '';
  const match = ARTIFACT_REVIEW_POLICY_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export const QUEUED_MESSAGES_OPTIONS: readonly LabeledOption[] = [
  { value: 'queue', label: 'Queue until reply finishes' },
  { value: 'send-immediately', label: 'Send immediately' },
];

export function getQueuedMessagesLabel(value?: string | null): string {
  if (!value) return '';
  const match = QUEUED_MESSAGES_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export const VERBOSITY_OPTIONS: readonly LabeledOption[] = [
  { value: 'low', label: 'Low' },
  { value: 'medium', label: 'Medium' },
  { value: 'high', label: 'High' },
];

export function getVerbosityLabel(value?: string | null): string {
  if (!value) return '';
  const match = VERBOSITY_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

// ── Actions Enums & Filters ──────────────────────────────────────────────────

export const PERMISSION_POLICY_OPTIONS: readonly LabeledOption[] = [
  { value: 'auto_sandbox', label: 'Sandboxed auto-run', detail: 'recommended' },
  { value: 'read_only', label: 'Read-only', detail: 'no writes or shell' },
  { value: 'ask_with_timeout', label: 'Ask before running', detail: 'with timeout' },
  { value: 'allowlist_only', label: 'Allowed commands only' },
  { value: 'unrestricted', label: 'Unrestricted', detail: 'high risk — full host access' },
];

export function getPermissionPolicyLabel(value?: string | null, withDetail = false): string {
  if (!value) return '';
  const match = PERMISSION_POLICY_OPTIONS.find((opt) => opt.value === value);
  if (!match) return humanizeEnumValue(value);
  return withDetail ? formatOptionWithDetail(match) : match.label;
}

export const NOTIFY_ON_OPTIONS: readonly LabeledOption[] = [
  { value: 'attention_and_errors', label: 'Attention & errors only' },
  { value: 'always', label: 'Every run' },
  { value: 'never', label: 'Never' },
];

export function getNotifyOnLabel(value?: string | null): string {
  if (!value) return '';
  const match = NOTIFY_ON_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export const SESSION_MODE_OPTIONS: readonly LabeledOption<'ephemeral' | 'rolling'>[] = [
  {
    value: 'ephemeral',
    label: 'Fresh session',
    description: 'Starts a clean session on every run',
  },
  {
    value: 'rolling',
    label: 'Rolling session',
    description: 'Continues a persistent session across runs',
  },
];

export function getSessionModeLabel(value?: string | null): string {
  if (!value) return '';
  const match = SESSION_MODE_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

export type InboxFilterValue =
  | 'inbox'
  | 'attention'
  | 'reports'
  | 'errors'
  | 'starred'
  | 'quiet'
  | 'archive'
  | 'all';

export const INBOX_FILTER_OPTIONS: readonly LabeledOption<InboxFilterValue>[] = [
  { value: 'inbox', label: 'Inbox' },
  { value: 'attention', label: 'Attention' },
  { value: 'reports', label: 'Reports' },
  { value: 'errors', label: 'Errors' },
  { value: 'starred', label: 'Starred' },
  { value: 'quiet', label: 'Quiet runs' },
  { value: 'archive', label: 'Archive' },
  { value: 'all', label: 'All' },
];

export function getInboxFilterLabel(value?: string | null): string {
  if (!value) return '';
  const match = INBOX_FILTER_OPTIONS.find((opt) => opt.value === value);
  return match ? match.label : humanizeEnumValue(value);
}

// ── Plain-Language Validation Messages ───────────────────────────────────────

export const VALIDATION_MESSAGES = {
  mcpServerName:
    'Server name must be 1–64 characters, start with a letter or number, and use only letters, numbers, periods, hyphens, or underscores.',
  skillSlug:
    'Skill name must be 1–64 characters, start with a lowercase letter or number, and use only lowercase letters, numbers, hyphens, or underscores.',
  ruleSlug:
    'Rule name must be 1–64 characters, start with a lowercase letter or number, and use only lowercase letters, numbers, hyphens, or underscores.',
} as const;
