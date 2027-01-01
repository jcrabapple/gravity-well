export interface GatewayErrorEnvelope {
  error: {
    code: string;
    message: string;
    status: number;
    details?: Record<string, unknown>;
  };
}

export interface HealthResponse {
  status: string;
  service: string;
  gateway_version: string;
  agy_version: string;
  protocol_version: number;
  auth_required: boolean;
  uptime_seconds: number;
}

export interface ConfigOptionChoice {
  value: string;
  name?: string;
  label?: string;
  description?: string;
}

export interface ConfigOption {
  id: string;
  name: string;
  category?: string;
  currentValue: string;
  options: ConfigOptionChoice[];
}

export interface GatewayCapabilities {
  load_session?: boolean;
  resume_session?: boolean;
  fork?: boolean;
  acp_rename?: boolean;
  gateway_title_override?: boolean;
  acp_delete?: boolean;
  set_additional_directories_live?: boolean;
  spawn_add_dir?: boolean;
  elicitation?: boolean;
  remote_control?: boolean;
  actions?: boolean;
  auto_review?: boolean;
  prompt_audio?: boolean;
  prompt_media?: boolean;
  [key: string]: boolean | undefined;
}

export interface InfoResponse {
  gateway_version: string;
  agy_version: string;
  acp_protocol_version: number;
  hostname: string;
  default_cwd: string;
  capabilities: GatewayCapabilities;
  default_config_options: ConfigOption[];
}

export interface WsTicketResponse {
  ticket: string;
  ttl_seconds: number;
  expires_at: string;
}

export interface PairingRedeemResponse {
  token: string;
  hostname: string;
  gateway_version: string;
  default_cwd: string;
}

export type SessionStatus =
  | 'starting'
  | 'idle'
  | 'running'
  | 'awaiting_approval'
  | 'awaiting_question'
  | 'closing'
  | 'closed'
  | 'archived'
  | 'error';

export interface SessionListItem {
  session_id: string;
  title: string;
  title_source?: 'acp' | 'gateway' | string;
  preview?: string;
  cwd: string;
  is_live: boolean;
  status: SessionStatus;
  step_count?: number;
  model_id?: string | null;
  thought_level?: string | null;
  mode_id?: string | null;
  pinned?: boolean;
  pinned_at?: string | null;
  archived?: boolean;
  updated_at?: string;
}

export interface SessionListResponse {
  items: SessionListItem[];
  total: number;
  limit: number;
  offset: number;
}

export interface UsageInfo {
  used: number;
  size: number;
}

export interface PermissionOption {
  optionId: string;
  name: string;
  kind: 'allow_once' | 'allow_always' | 'reject_once' | 'reject_always' | string;
}

export interface AutoReviewTrigger {
  type?: string;
  reason?: string;
  detail?: string;
  rule?: string;
  [key: string]: unknown;
}

export interface AutoReviewMetadata {
  decision?: string;
  mode?: string;
  trigger?: AutoReviewTrigger | string;
  reason?: string;
  [key: string]: unknown;
}

export interface PendingPermission {
  request_id: string;
  tool_call: {
    toolCallId?: string;
    tool_call_id?: string;
    title?: string;
    kind?: string;
    rawInput?: unknown;
    raw_input?: unknown;
    content?: unknown;
  };
  options: PermissionOption[];
  auto_review?: AutoReviewMetadata;
  created_at?: string;
}

export interface QuestionChoiceOptionSchema {
  const?: string;
  enum?: string[];
  title?: string;
  description?: string;
}

export interface QuestionPropertySchema {
  type?: string;
  title?: string;
  description?: string;
  enum?: string[];
  enumNames?: string[];
  oneOf?: QuestionChoiceOptionSchema[];
  anyOf?: QuestionChoiceOptionSchema[];
  default?: unknown;
  minItems?: number;
  maxItems?: number;
  items?: {
    type?: string;
    enum?: string[];
    enumNames?: string[];
    anyOf?: QuestionChoiceOptionSchema[];
    oneOf?: QuestionChoiceOptionSchema[];
  };
}

export interface PendingQuestion {
  request_id: string;
  mode?: string;
  message: string;
  requested_schema: {
    type?: string;
    properties?: Record<string, QuestionPropertySchema>;
    required?: string[];
  };
  created_at?: string;
}

export interface QueueItem {
  item_id: string;
  text: string;
  attachment_ids?: string[];
  position: number;
  created_at?: string;
}

export interface SlashCommandInfo {
  name: string;
  description?: string;
}

export interface AvailableModelInfo {
  model_id: string;
  name?: string;
  display_name?: string;
}

export interface SessionSnapshot {
  session_id: string;
  title: string;
  title_source?: 'acp' | 'gateway' | string;
  cwd: string;
  add_dirs?: string[];
  status: SessionStatus;
  is_live: boolean;
  agent?: string | null;
  sandbox?: boolean;
  pinned?: boolean;
  archived?: boolean;
  config_options?: ConfigOption[];
  available_models?: AvailableModelInfo[];
  available_commands?: SlashCommandInfo[];
  usage?: UsageInfo | null;
  pending_permissions?: PendingPermission[];
  pending_questions?: PendingQuestion[];
  queued_followups?: QueueItem[];
  queue_paused?: boolean;
  cursor?: number;
  seq?: number;
  updated_at?: string;
}

export interface GatewayEvent {
  frame?: 'event';
  cursor: number;
  seq: number;
  session_id: string | null;
  type: string;
  ts: string;
  payload: Record<string, unknown>;
}

export interface EventsReplayResponse {
  session_id: string;
  after: number;
  min_cursor_retained: number;
  latest_cursor: number;
  truncated: boolean;
  events: GatewayEvent[];
}

export interface AttachmentUploadResponse {
  attachment_id: string;
  filename: string;
  mime_type: string;
  size_bytes: number;
  sha256: string;
}

export interface WorkspaceFileItem {
  path: string;
  root?: string;
  size_bytes?: number;
}

export interface ArtifactItem {
  path: string;
  size_bytes: number;
  mime_type?: string;
  modified_at?: string;
}

export interface ArtifactPreviewResult {
  kind: 'text' | 'image' | 'binary';
  content: string;
  mimeType: string;
  sizeBytes: number;
  redacted?: boolean;
}

export interface SubagentItem {
  conversation_id: string;
  parent_id: string;
  title: string;
  agent_name: string;
  preview: string;
  status: string;
  step_count: number;
  last_modified_time: string;
}

export interface SubagentTranscriptEntry {
  index: number;
  role: string;
  text: string;
  ts: string;
}

export interface SubagentTranscriptResponse {
  parent_id: string;
  conversation_id: string;
  title: string;
  agent_name: string;
  status: string;
  entries: SubagentTranscriptEntry[];
}

export interface DirectoryEntry {
  name: string;
  path: string;
  is_git_repo?: boolean;
  is_git?: boolean;
}

export interface DirectoryListResponse {
  path: string;
  parent_path?: string | null;
  parent?: string | null;
  is_git_repo?: boolean;
  roots?: string[];
  shortcuts?: Array<{ name: string; path: string }>;
  items: DirectoryEntry[];
}

export interface GitChangeFile {
  path: string;
  status: string;
  staged?: boolean;
  unstaged?: boolean;
  diff?: string;
  additions?: number;
  deletions?: number;
}

export interface GitChangesResponse {
  is_git_repo?: boolean;
  branch?: string;
  scope?: string;
  base_ref?: string;
  ahead?: number;
  behind?: number;
  staged?: GitChangeFile[];
  unstaged?: GitChangeFile[];
  untracked?: GitChangeFile[];
  files?: GitChangeFile[];
  diff?: string;
}

export interface WorkspaceSearchHit {
  path: string;
  line: number;
  text: string;
}

export interface QuotaBucket {
  id: string;
  name: string;
  window?: string;
  remaining_fraction: number;
  remaining_percent: number;
  reset_time?: string | null;
}

export interface QuotaGroup {
  name: string;
  description?: string;
  buckets: QuotaBucket[];
}

export interface ObservatoryUsageResponse {
  status: string;
  description?: string;
  cached_at?: string;
  stale?: boolean;
  groups: QuotaGroup[];
  credits?: Record<string, unknown> | null;
  raw?: unknown;
}

export interface ObservatoryCreditsResponse {
  status: string;
  remaining_credits: number;
  upgrade_uri?: string;
  cached_at?: string;
  stale?: boolean;
}

export interface ExternalSession {
  session_id?: string;
  conversation_id?: string;
  title?: string;
  cwd?: string;
  supervised?: boolean;
  pid?: number;
}

export interface HostVitals {
  cpu_percent?: number;
  load_avg_1m?: number;
  load_avg_5m?: number;
  ram_used_mb?: number;
  ram_total_mb?: number;
  disk_used_gb?: number;
  disk_total_gb?: number;
}

export interface ObservatoryStatusResponse {
  checked_at?: string;
  host?: HostVitals;
  vitals?: HostVitals;
  external_sessions?: ExternalSession[];
  active_external_count?: number;
  stale_lock_count?: number;
  presence?: {
    external_sessions?: ExternalSession[];
    active_count?: number;
  };
  remote_control?: {
    active?: boolean;
    status_text?: string;
    instance_name?: string | null;
  };
  updater?: {
    agy_version?: string;
    success?: boolean;
    message?: string;
  };
}

export interface EcosystemModelItem {
  model_id: string;
  display_name?: string;
  family?: string;
  thought_level?: string;
  is_default?: boolean;
}

export interface EcosystemModelsResponse {
  default_model_id?: string;
  gateway_default_model?: string | null;
  gateway_default_thought_level?: string | null;
  items: EcosystemModelItem[];
}

export interface ObservatoryLogsResponse {
  source: string;
  file?: string;
  files?: string[];
  total_matched?: number;
  lines: string[];
}

export type AgentIconId =
  | 'robot'
  | 'rocket'
  | 'shield'
  | 'code'
  | 'search'
  | 'terminal'
  | 'sparkles'
  | 'book'
  | 'bug'
  | 'wrench'
  | 'analytics'
  | 'brain';

export type AgentColorId = 'cyan' | 'violet' | 'emerald' | 'amber' | 'crimson';

export interface AgentSummary {
  name: string;
  slug?: string;
  display_name?: string;
  description?: string;
  goal?: string;
  prompt?: string;
  icon?: AgentIconId | string;
  color?: AgentColorId | string;
  source?: string;
  scope?: 'personal' | 'team' | string;
  project_path?: string | null;
  workspace?: string | null;
  extra_dirs?: string[];
  skills?: string[];
  rules?: string[];
  mcp_servers?: string[];
  default_model?: string | null;
  default_thought_level?: string | null;
  default_sandbox?: boolean;
  editable?: boolean;
}

export interface GenerateAgentDraftResponse {
  display_name: string;
  slug: string;
  icon: AgentIconId | string;
  color: AgentColorId | string;
  description: string;
  goal: string;
  prompt: string;
  model_used?: string;
}

export interface SkillItem {
  slug: string;
  name?: string;
  description?: string;
  content?: string;
  source?: string;
  editable?: boolean;
}

export interface RuleItem {
  slug: string;
  filename?: string;
  scope?: string;
  name?: string;
  content?: string;
  source?: string;
  editable?: boolean;
}

export interface McpOAuthStatus {
  authenticated?: boolean;
  connected?: boolean;
  status?: string;
  expires_at?: string | null;
  has_refresh_token?: boolean;
  has_manual_client?: boolean;
  scope?: string | null;
  scopes?: string[];
  updated_at?: string | null;
  client_id_configured?: boolean;
}

export interface McpServerItem {
  name: string;
  type?: 'stdio' | 'http' | string;
  disabled?: boolean;
  enabled?: boolean;
  status?: string;
  command?: string | null;
  args?: string[];
  serverUrl?: string | null;
  server_url?: string | null;
  url?: string | null;
  env?: Record<string, string>;
  headers?: Record<string, string>;
  env_keys?: string[];
  header_keys?: string[];
  oauth_status?: McpOAuthStatus | string | null;
}

export interface McpOAuthStartResponse {
  flow_id: string;
  server_name?: string;
  authorization_url: string;
  redirect_uri?: string;
  registration_method?: string;
  scope?: string | null;
  state?: string;
  expires_at?: string;
}

export interface PluginItem {
  id?: string;
  name: string;
  display_name?: string;
  displayName?: string;
  description?: string;
  version?: string;
  enabled?: boolean;
  disabled?: boolean;
  status?: string;
  builtin?: boolean;
  source?: string;
}

export interface PluginValidateResponse {
  valid: boolean;
  target?: string;
  strict?: boolean;
  errors?: string[];
  warnings?: string[];
  report?: unknown;
  output?: string;
}

export interface PluginDiscoverItem {
  name: string;
  display_name: string;
  description: string;
  install_target: string;
  marketplace: string;
  installed: boolean;
}

export interface HookItem {
  event: string;
  matcher: string;
  type: string;
  command: string;
  source: string;
}

export interface ProjectItem {
  id: string;
  name: string;
  path: string;
  source: string;
}

export interface PermissionRuleItem {
  rule_id: string;
  workspace_root: string;
  tool_kind: string;
  command_prefix?: string | null;
  created_at?: string;
}

export interface EcosystemSettingsResponse {
  settings: {
    general: {
      previewFeatures?: boolean;
      enablePromptCompletion?: boolean;
    };
  };
  gateway_prefs: {
    model?: string | null;
    thought_level?: string | null;
  };
  allowlist: string[];
}

export interface CliSettingsMap {
  agentMode: string;
  toolPermission: string;
  artifactReviewPolicy: string;
  queuedMessages: string;
  verbosity: string;
  enableTerminalSandbox: boolean;
  allowNonWorkspaceAccess: boolean;
  useG1Credits: boolean;
  notifications: boolean;
  showTips: boolean;
  hideActiveItems: boolean;
}

export interface CliSettingsResponse {
  settings: CliSettingsMap;
  allowlist: string[];
}

// ── Proactive Actions ────────────────────────────────────────────────────────

export interface ActionSummary {
  actions_enabled: boolean;
  unread_inbox: number;
  attention_count: number;
  active_runs: number;
  awaiting_approval: number;
  issues_count: number;
  broken_jobs_count: number;
  unread_errors_count: number;
  enabled_jobs: number;
  total_jobs: number;
  latest_run_id: string | null;
  latest_run_at: string | null;
}

export interface ActionJob {
  job_id: string;
  name: string;
  description: string;
  enabled: boolean;
  trigger_type: 'cron' | 'once' | 'manual' | 'webhook' | string;
  cron_expr: string | null;
  timezone: string;
  run_at: string | null;
  misfire_policy: string;
  cwd: string;
  add_dirs: string[];
  prompt: string;
  agent: string | null;
  model: string;
  thought_level: string;
  session_mode: string;
  rolling_session_id?: string | null;
  permission_policy: string;
  allowed_commands: string[];
  approval_timeout_seconds: number;
  max_duration_seconds: number;
  max_tool_calls: number;
  quota_min_5h_percent: number;
  quota_min_weekly_percent: number;
  priority: string;
  gate_command: string[];
  notify_on: string;
  failure_streak: number;
  auto_paused_reason: string | null;
  next_run_at: string | null;
  last_run_at: string | null;
  last_run_status: string | null;
  created_at: string;
  updated_at: string;
  issue_reasons?: string[];
}

export interface ActionRun {
  run_id: string;
  job_id: string;
  job_name: string;
  trigger_source: string;
  status: string;
  attention_level: 'attention' | 'normal' | 'quiet' | 'error' | string;
  attention_reason: string | null;
  session_id: string | null;
  model: string | null;
  thought_level: string | null;
  gate_exit_code: number | null;
  summary: string;
  changed_from_previous: boolean;
  has_diff: boolean;
  error_code: string | null;
  error_message: string | null;
  tokens_used: number;
  tool_call_count: number;
  duration_ms: number;
  is_read: boolean;
  is_starred: boolean;
  is_archived: boolean;
  should_notify?: boolean;
  snoozed_until: string | null;
  started_at: string;
  finished_at: string | null;
  report_markdown?: string;
  diff_vs_previous?: string | null;
  gate_output_excerpt?: string | null;
}

export interface ActionRunsResponse {
  items: ActionRun[];
  total: number;
  limit: number;
  offset: number;
}

export interface ActionIssuesResponse {
  broken_jobs: ActionJob[];
  failed_runs: ActionRun[];
  total_issues: number;
}

export interface CronPreviewResponse {
  cron_expr: string;
  timezone: string;
  next_runs: string[];
}

// ── Workflow Bundles ─────────────────────────────────────────────────────────

export interface BundleAgentRef {
  slug: string;
  display_name: string;
  description: string;
  icon: string;
  color: string;
  installed: boolean;
}

export interface BundleSkillRef {
  slug: string;
  description: string;
  installed: boolean;
}

export interface BundleRuleRef {
  slug: string;
  installed: boolean;
}

export interface BundlePluginRef {
  name: string;
  target: string;
  description: string;
  installed: boolean;
}

export interface BundleJobRef {
  id: string;
  name: string;
  description: string;
  cron_expr?: string | null;
  agent?: string | null;
  installed: boolean;
}

export interface WorkflowBundle {
  id: string;
  name: string;
  tagline: string;
  description: string;
  category: string;
  icon: string;
  color: string;
  builtin: boolean;
  status: 'installed' | 'partial' | 'available' | string;
  installed_count: number;
  total_count: number;
  applied_at: string | null;
  agents: BundleAgentRef[];
  skills: BundleSkillRef[];
  rules: BundleRuleRef[];
  plugins: BundlePluginRef[];
  action_jobs: BundleJobRef[];
}

export interface BundlesListResponse {
  actions_enabled: boolean;
  items: WorkflowBundle[];
}

export interface BundleApplyResponse {
  bundle_id?: string;
  applied?: Array<Record<string, unknown> | string>;
  skipped?: Array<Record<string, unknown> | string>;
  errors?: string[];
  status?: string;
}

export interface BundleRemoveResponse {
  bundle_id?: string;
  removed?: Array<Record<string, unknown> | string>;
  errors?: string[];
}

export type StreamState =
  | 'disconnected'
  | 'connecting'
  | 'replaying'
  | 'live'
  | 'reconnecting'
  | 'resynced'
  | 'auth_failed';
