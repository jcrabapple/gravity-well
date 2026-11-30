import type {
  ActionIssuesResponse,
  ActionJob,
  ActionRun,
  ActionRunsResponse,
  ActionSummary,
  AgentSummary,
  ArtifactItem,
  ArtifactPreviewResult,
  AttachmentUploadResponse,
  BundleApplyResponse,
  BundleRemoveResponse,
  BundlesListResponse,
  CliSettingsMap,
  CliSettingsResponse,
  CronPreviewResponse,
  DirectoryListResponse,
  EcosystemModelsResponse,
  EcosystemSettingsResponse,
  EventsReplayResponse,
  GatewayErrorEnvelope,
  GenerateAgentDraftResponse,
  GitChangesResponse,
  HealthResponse,
  HookItem,
  InfoResponse,
  McpOAuthStartResponse,
  McpServerItem,
  ObservatoryCreditsResponse,
  ObservatoryLogsResponse,
  ObservatoryStatusResponse,
  ObservatoryUsageResponse,
  PermissionRuleItem,
  PluginDiscoverItem,
  PluginItem,
  PluginValidateResponse,
  ProjectItem,
  QueueItem,
  RuleItem,
  SessionListResponse,
  SessionSnapshot,
  SkillItem,
  SubagentItem,
  SubagentTranscriptResponse,
  WorkflowBundle,
  WorkspaceFileItem,
  WorkspaceSearchHit,
  WsTicketResponse,
} from './types';

export class GatewayApiError extends Error {
  status: number;
  code: string;
  details: Record<string, unknown>;

  constructor(status: number, code: string, message: string, details: Record<string, unknown> = {}) {
    super(message);
    this.name = 'GatewayApiError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

const TOKEN_STORAGE_KEY = 'gw_bearer_token';
const SESSION_TOKEN_KEY = 'gw_session_bearer_token';

export function getStoredToken(): string | null {
  try {
    return sessionStorage.getItem(SESSION_TOKEN_KEY) || localStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function storeToken(token: string, persist: boolean): void {
  try {
    sessionStorage.removeItem(SESSION_TOKEN_KEY);
    localStorage.removeItem(TOKEN_STORAGE_KEY);
    if (persist) {
      localStorage.setItem(TOKEN_STORAGE_KEY, token);
    } else {
      sessionStorage.setItem(SESSION_TOKEN_KEY, token);
    }
  } catch {
    // ignore storage quota errors
  }
}

export function clearStoredToken(): void {
  try {
    sessionStorage.removeItem(SESSION_TOKEN_KEY);
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // ignore
  }
}

export class GatewayClient {
  private token: string | null;
  private onUnauthorized?: () => void;

  constructor(token: string | null = null, onUnauthorized?: () => void) {
    this.token = token;
    this.onUnauthorized = onUnauthorized;
  }

  setToken(token: string | null): void {
    this.token = token;
  }

  getToken(): string | null {
    return this.token;
  }

  private async request<T>(
    path: string,
    options: RequestInit & { skipAuth?: boolean } = {}
  ): Promise<T> {
    const { skipAuth = false, headers: rawHeaders, ...rest } = options;
    const headers = new Headers(rawHeaders);

    if (!skipAuth && this.token) {
      headers.set('Authorization', `Bearer ${this.token}`);
    }
    if (rest.body && !(rest.body instanceof FormData) && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json');
    }

    const res = await fetch(path, { ...rest, headers });

    if (!res.ok) {
      let code = 'http_error';
      let message = `Request failed (${res.status})`;
      let details: Record<string, unknown> = {};
      try {
        const parsed = (await res.json()) as Partial<GatewayErrorEnvelope>;
        if (parsed?.error) {
          code = parsed.error.code || code;
          message = parsed.error.message || message;
          details = parsed.error.details || {};
        }
      } catch {
        // fallback to status text
        if (res.statusText) message = res.statusText;
      }
      if (res.status === 401 && !skipAuth && this.onUnauthorized) {
        this.onUnauthorized();
      }
      throw new GatewayApiError(res.status, code, message, details);
    }

    if (res.status === 204) {
      return undefined as T;
    }

    const contentType = res.headers.get('content-type') || '';
    if (contentType.includes('application/json')) {
      return (await res.json()) as T;
    }
    return (await res.text()) as unknown as T;
  }

  // ── Bootstrap & Auth ──────────────────────────────────────────────────────

  getHealth(): Promise<HealthResponse> {
    return this.request<HealthResponse>('/api/health', { skipAuth: true });
  }

  getInfo(): Promise<InfoResponse> {
    return this.request<InfoResponse>('/api/info');
  }

  mintWsTicket(): Promise<WsTicketResponse> {
    return this.request<WsTicketResponse>('/api/ws-ticket', { method: 'POST', body: '{}' });
  }

  // ── Sessions ──────────────────────────────────────────────────────────────

  listSessions(params: {
    status?: 'all' | 'live' | 'archived';
    q?: string;
    cwd?: string;
    limit?: number;
    offset?: number;
  } = {}): Promise<SessionListResponse> {
    const qs = new URLSearchParams();
    if (params.status) qs.set('status', params.status);
    if (params.q) qs.set('q', params.q);
    if (params.cwd) qs.set('cwd', params.cwd);
    if (params.limit != null) qs.set('limit', String(params.limit));
    if (params.offset != null) qs.set('offset', String(params.offset));
    const query = qs.toString();
    return this.request<SessionListResponse>(`/api/sessions${query ? `?${query}` : ''}`);
  }

  getSession(sessionId: string): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(`/api/sessions/${encodeURIComponent(sessionId)}`);
  }

  createSession(body: {
    cwd?: string;
    add_dirs?: string[];
    title?: string;
    model?: string;
    thought_level?: string;
    mode?: string;
    agent?: string | null;
    sandbox?: boolean;
    create_worktree?: boolean;
    worktree_branch?: string;
  }): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>('/api/sessions', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  resumeSession(
    sessionId: string,
    body: { cwd?: string; load_history?: boolean; add_dirs?: string[]; sandbox?: boolean } = {}
  ): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(`/api/sessions/${encodeURIComponent(sessionId)}/resume`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  forkSession(
    sessionId: string,
    body: { cwd?: string; title?: string } = {}
  ): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(`/api/sessions/${encodeURIComponent(sessionId)}/fork`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  updateSessionMeta(
    sessionId: string,
    body: { title?: string; pinned?: boolean; archived?: boolean }
  ): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(`/api/sessions/${encodeURIComponent(sessionId)}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    });
  }

  updateSessionConfig(
    sessionId: string,
    body: { model?: string; thought_level?: string; mode?: string }
  ): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(`/api/sessions/${encodeURIComponent(sessionId)}/config`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    });
  }

  closeSession(sessionId: string): Promise<{ session_id: string; status: string }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}`, { method: 'DELETE' });
  }

  deleteSessionPermanent(sessionId: string): Promise<{ session_id: string; deleted: boolean }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}?permanent=true`, {
      method: 'DELETE',
    });
  }

  submitPrompt(
    sessionId: string,
    body: {
      text?: string;
      attachment_ids?: string[];
      enqueue_if_busy?: boolean;
      auto_resume?: boolean;
      cwd?: string;
    }
  ): Promise<{ status: string; session_id: string; turn_id?: string; queue_item?: QueueItem }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/prompt`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  cancelTurn(sessionId: string): Promise<{ session_id: string; status: string }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/cancel`, {
      method: 'POST',
      body: '{}',
    });
  }

  getEvents(sessionId: string, after = 0, limit = 2000): Promise<EventsReplayResponse> {
    return this.request<EventsReplayResponse>(
      `/api/sessions/${encodeURIComponent(sessionId)}/events?after=${after}&limit=${limit}`
    );
  }

  // ── Queue, Permissions, Questions ─────────────────────────────────────────

  getQueue(sessionId: string): Promise<{ items: QueueItem[]; paused: boolean }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/queue`);
  }

  enqueueItem(
    sessionId: string,
    body: { text: string; attachment_ids?: string[] }
  ): Promise<QueueItem> {
    return this.request<QueueItem>(`/api/sessions/${encodeURIComponent(sessionId)}/queue`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  editQueueItem(sessionId: string, itemId: string, text: string): Promise<QueueItem> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/queue/${encodeURIComponent(itemId)}`, {
      method: 'PATCH',
      body: JSON.stringify({ text }),
    });
  }

  deleteQueueItem(sessionId: string, itemId: string): Promise<{ deleted: boolean }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/queue/${encodeURIComponent(itemId)}`, {
      method: 'DELETE',
    });
  }

  sendQueueItemNow(sessionId: string, itemId: string, interrupt = true): Promise<unknown> {
    return this.request(
      `/api/sessions/${encodeURIComponent(sessionId)}/queue/${encodeURIComponent(itemId)}/send-now`,
      { method: 'POST', body: JSON.stringify({ interrupt }) }
    );
  }

  resolvePermission(
    sessionId: string,
    requestId: string,
    decision: 'allow_once' | 'allow_rule' | 'deny',
    optionId?: string | null
  ): Promise<{ request_id: string; resolved: boolean; option_id?: string; rule_id?: string | null }> {
    return this.request(
      `/api/sessions/${encodeURIComponent(sessionId)}/permissions/${encodeURIComponent(requestId)}`,
      {
        method: 'POST',
        body: JSON.stringify({ decision, option_id: optionId ?? null }),
      }
    );
  }

  resolveQuestion(
    sessionId: string,
    requestId: string,
    action: 'accept' | 'decline' | 'cancel',
    answers: Record<string, unknown> = {}
  ): Promise<{ request_id: string; resolved: boolean; action: string }> {
    return this.request(
      `/api/sessions/${encodeURIComponent(sessionId)}/questions/${encodeURIComponent(requestId)}`,
      {
        method: 'POST',
        body: JSON.stringify({ action, answers }),
      }
    );
  }

  // ── Files, Attachments, Artifacts, Git, Search, /btw ──────────────────────

  uploadAttachment(sessionId: string, file: File): Promise<AttachmentUploadResponse> {
    const form = new FormData();
    form.append('file', file);
    return this.request<AttachmentUploadResponse>(
      `/api/sessions/${encodeURIComponent(sessionId)}/attachments`,
      { method: 'POST', body: form }
    );
  }

  searchFiles(sessionId: string, q: string, limit = 25): Promise<{ items: WorkspaceFileItem[] }> {
    const qs = new URLSearchParams({ q, limit: String(limit) });
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/files?${qs}`);
  }

  searchWorkspaceCode(
    sessionId: string,
    q: string,
    limit = 100
  ): Promise<{ items?: WorkspaceSearchHit[]; matches?: WorkspaceSearchHit[]; truncated?: boolean }> {
    const qs = new URLSearchParams({ q, limit: String(limit) });
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/search?${qs}`);
  }

  getGitChanges(
    sessionId: string,
    scope: 'uncommitted' | 'branch' = 'uncommitted'
  ): Promise<GitChangesResponse> {
    return this.request(
      `/api/sessions/${encodeURIComponent(sessionId)}/changes?scope=${encodeURIComponent(scope)}`
    );
  }

  stageGitPath(sessionId: string, path: string): Promise<unknown> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/changes/stage`, {
      method: 'POST',
      body: JSON.stringify({ path }),
    });
  }

  unstageGitPath(sessionId: string, path: string): Promise<unknown> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/changes/unstage`, {
      method: 'POST',
      body: JSON.stringify({ path }),
    });
  }

  discardGitPath(sessionId: string, path: string): Promise<unknown> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/changes/discard`, {
      method: 'POST',
      body: JSON.stringify({ path }),
    });
  }

  commitGitChanges(sessionId: string, message: string, amend = false): Promise<unknown> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/changes/commit`, {
      method: 'POST',
      body: JSON.stringify({ message, amend }),
    });
  }

  pushGitChanges(sessionId: string): Promise<unknown> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/changes/push`, {
      method: 'POST',
      body: '{}',
    });
  }

  askBtw(
    sessionId: string,
    question: string,
    model?: string | null
  ): Promise<{ answer?: string; text?: string; output?: string; model?: string }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/btw`, {
      method: 'POST',
      body: JSON.stringify(model ? { question, model } : { question }),
    });
  }

  listArtifacts(sessionId: string): Promise<{ session_id: string; items: ArtifactItem[] }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/artifacts`);
  }

  async getArtifactPreview(
    sessionId: string,
    artifactPath: string,
    opts: { raw?: boolean } = {}
  ): Promise<ArtifactPreviewResult> {
    const encodedPath = artifactPath.split('/').map(encodeURIComponent).join('/');
    const url = `/api/sessions/${encodeURIComponent(sessionId)}/artifacts/${encodedPath}${
      opts.raw ? '?raw=1' : ''
    }`;
    const headers = new Headers();
    if (this.token) headers.set('Authorization', `Bearer ${this.token}`);
    const res = await fetch(url, { headers });
    if (!res.ok) {
      if (res.status === 401 && this.onUnauthorized) this.onUnauthorized();
      let msg = `Failed to fetch artifact (${res.status})`;
      try {
        const err = (await res.json()) as Partial<GatewayErrorEnvelope>;
        if (err.error?.message) msg = err.error.message;
      } catch {
        // ignore
      }
      throw new GatewayApiError(res.status, 'artifact_error', msg);
    }

    const mimeType = (res.headers.get('content-type') || 'application/octet-stream')
      .split(';')[0]
      .trim()
      .toLowerCase();
    const redactedHeader = res.headers.get('x-gravity-well-redacted');
    let redacted = redactedHeader === 'true' || redactedHeader === '1';

    if (mimeType.startsWith('image/')) {
      const blob = await res.blob();
      return {
        kind: 'image',
        content: URL.createObjectURL(blob),
        mimeType,
        sizeBytes: blob.size,
        redacted,
      };
    }

    if (
      mimeType.startsWith('text/') ||
      mimeType === 'application/json' ||
      mimeType === 'application/x-ndjson' ||
      mimeType === 'application/yaml' ||
      mimeType === 'application/x-yaml' ||
      mimeType === 'application/toml' ||
      mimeType === 'application/xml' ||
      mimeType === 'application/sql'
    ) {
      const rawText = await res.text();
      if (rawText.includes('[REDACTED]')) redacted = true;
      if (mimeType === 'application/json') {
        try {
          const parsed = JSON.parse(rawText) as unknown;
          if (
            parsed &&
            typeof parsed === 'object' &&
            'content' in parsed &&
            typeof (parsed as Record<string, unknown>).content === 'string' &&
            ('redacted' in parsed || 'mime_type' in parsed || 'path' in parsed)
          ) {
            const obj = parsed as Record<string, unknown>;
            const innerContent = String(obj.content);
            return {
              kind: 'text',
              content: innerContent,
              mimeType: typeof obj.mime_type === 'string' ? obj.mime_type : mimeType,
              sizeBytes: typeof obj.size_bytes === 'number' ? obj.size_bytes : innerContent.length,
              redacted: Boolean(obj.redacted) || redacted || innerContent.includes('[REDACTED]'),
            };
          }
          const pretty = JSON.stringify(parsed, null, 2);
          return { kind: 'text', content: pretty, mimeType, sizeBytes: rawText.length, redacted };
        } catch {
          return { kind: 'text', content: rawText, mimeType, sizeBytes: rawText.length, redacted };
        }
      }
      return { kind: 'text', content: rawText, mimeType, sizeBytes: rawText.length, redacted };
    }

    const blob = await res.blob();
    return {
      kind: 'binary',
      content: `Binary artifact (${mimeType}, ${blob.size} bytes)`,
      mimeType,
      sizeBytes: blob.size,
      redacted,
    };
  }

  listSubagents(sessionId: string): Promise<{ session_id: string; items: SubagentItem[] }> {
    return this.request(`/api/sessions/${encodeURIComponent(sessionId)}/subagents`);
  }

  getSubagentTranscript(
    sessionId: string,
    childId: string,
    limit = 80
  ): Promise<SubagentTranscriptResponse> {
    return this.request(
      `/api/sessions/${encodeURIComponent(sessionId)}/subagents/${encodeURIComponent(
        childId
      )}/transcript?limit=${limit}`
    );
  }

  listDirectories(path?: string, showHidden = false): Promise<DirectoryListResponse> {
    const qs = new URLSearchParams();
    if (path) qs.set('path', path);
    if (showHidden) qs.set('show_hidden', 'true');
    const query = qs.toString();
    return this.request<DirectoryListResponse>(`/api/storage/directories${query ? `?${query}` : ''}`);
  }

  // ── Observatory & Ecosystem ───────────────────────────────────────────────

  getUsage(refresh = false): Promise<ObservatoryUsageResponse> {
    return this.request<ObservatoryUsageResponse>(`/api/observatory/usage?refresh=${refresh}`);
  }

  getCredits(refresh = false): Promise<ObservatoryCreditsResponse> {
    return this.request<ObservatoryCreditsResponse>(`/api/observatory/credits?refresh=${refresh}`);
  }

  getObservatoryStatus(): Promise<ObservatoryStatusResponse> {
    return this.request<ObservatoryStatusResponse>('/api/observatory/status');
  }

  getRemoteControl(): Promise<{ active?: boolean; status_text?: string; instance_name?: string | null }> {
    return this.request('/api/observatory/remote-control');
  }

  startRemoteControl(name?: string, sessionScoped = false): Promise<Record<string, unknown>> {
    return this.request('/api/observatory/remote-control/start', {
      method: 'POST',
      body: JSON.stringify({ name: name || null, session_scoped: sessionScoped }),
    });
  }

  stopRemoteControl(): Promise<Record<string, unknown>> {
    return this.request('/api/observatory/remote-control/stop', {
      method: 'POST',
      body: '{}',
    });
  }

  listModels(): Promise<EcosystemModelsResponse> {
    return this.request<EcosystemModelsResponse>('/api/ecosystem/models');
  }

  getObservatoryLogs(
    source: 'cli' | 'crashes' = 'cli',
    tail = 200,
    q = '',
    file?: string
  ): Promise<ObservatoryLogsResponse> {
    const qs = new URLSearchParams({ source, tail: String(tail) });
    if (q) qs.set('q', q);
    if (file) qs.set('file', file);
    return this.request<ObservatoryLogsResponse>(`/api/observatory/logs?${qs}`);
  }

  runAgyUpdate(): Promise<{
    updated: boolean;
    version_before?: string;
    version_after?: string;
    output?: string;
  }> {
    return this.request('/api/observatory/update', {
      method: 'POST',
      body: JSON.stringify({ confirm: true }),
    });
  }

  listAgents(workspace?: string): Promise<{ items: AgentSummary[] }> {
    const qs = workspace ? `?workspace=${encodeURIComponent(workspace)}` : '';
    return this.request(`/api/ecosystem/agents${qs}`);
  }

  upsertAgent(body: {
    name: string;
    display_name?: string;
    description?: string;
    goal?: string;
    prompt: string;
    icon?: string;
    color?: string;
    scope?: 'personal' | 'team';
    project_path?: string | null;
    workspace?: string | null;
    extra_dirs?: string[];
    skills?: string[];
    rules?: string[];
    mcp_servers?: string[];
    default_model?: string | null;
    default_thought_level?: string | null;
    default_sandbox?: boolean;
  }): Promise<AgentSummary> {
    return this.request<AgentSummary>('/api/ecosystem/agents', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  generateAgentDraft(body: {
    goal: string;
    display_name?: string;
    scope?: string;
    workspace?: string | null;
    skills?: string[];
    rules?: string[];
    mcp_servers?: string[];
    model?: string | null;
  }): Promise<GenerateAgentDraftResponse> {
    return this.request<GenerateAgentDraftResponse>('/api/ecosystem/agents/generate', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  deleteAgent(name: string, scope: 'personal' | 'team' = 'personal', projectPath?: string): Promise<unknown> {
    const qs = new URLSearchParams({ scope });
    if (projectPath) qs.set('project_path', projectPath);
    return this.request(`/api/ecosystem/agents/${encodeURIComponent(name)}?${qs}`, {
      method: 'DELETE',
    });
  }

  listSkills(): Promise<{ items: SkillItem[] }> {
    return this.request('/api/ecosystem/skills');
  }

  upsertSkill(body: { slug: string; description?: string; content: string }): Promise<SkillItem> {
    return this.request<SkillItem>('/api/ecosystem/skills', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  deleteSkill(slug: string): Promise<{ deleted: boolean }> {
    return this.request(`/api/ecosystem/skills/${encodeURIComponent(slug)}`, { method: 'DELETE' });
  }

  listRules(): Promise<{ items: RuleItem[] }> {
    return this.request('/api/ecosystem/rules');
  }

  upsertRule(body: { slug: string; content: string }): Promise<RuleItem> {
    return this.request<RuleItem>('/api/ecosystem/rules', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  deleteRule(slug: string): Promise<{ deleted: boolean }> {
    return this.request(`/api/ecosystem/rules/${encodeURIComponent(slug)}`, { method: 'DELETE' });
  }

  listMcpServers(): Promise<{ items: McpServerItem[] }> {
    return this.request('/api/ecosystem/mcp');
  }

  addMcpServer(body: {
    name: string;
    type: 'stdio' | 'http';
    target: string;
    args?: string[];
    env?: Record<string, string>;
    headers?: Record<string, string>;
    oauth_client_id?: string | null;
    oauth_client_secret?: string | null;
  }): Promise<McpServerItem> {
    return this.request<McpServerItem>('/api/ecosystem/mcp', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  enableMcpServer(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}/enable`, {
      method: 'POST',
      body: '{}',
    });
  }

  disableMcpServer(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}/disable`, {
      method: 'POST',
      body: '{}',
    });
  }

  removeMcpServer(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}`, { method: 'DELETE' });
  }

  startMcpOAuth(
    name: string,
    body: { client_id?: string | null; client_secret?: string | null; scopes?: string[] } = {}
  ): Promise<McpOAuthStartResponse> {
    return this.request<McpOAuthStartResponse>(
      `/api/ecosystem/mcp/${encodeURIComponent(name)}/oauth/start`,
      { method: 'POST', body: JSON.stringify(body) }
    );
  }

  completeMcpOAuth(name: string, flowId: string, code: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}/oauth/complete`, {
      method: 'POST',
      body: JSON.stringify({ flow_id: flowId, code }),
    });
  }

  refreshMcpOAuth(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}/oauth/refresh`, {
      method: 'POST',
      body: '{}',
    });
  }

  signOutMcpOAuth(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/mcp/${encodeURIComponent(name)}/oauth`, {
      method: 'DELETE',
    });
  }

  listPlugins(): Promise<{ items: PluginItem[]; builtins?: PluginItem[] }> {
    return this.request('/api/ecosystem/plugins');
  }

  discoverPlugins(): Promise<{ items: PluginDiscoverItem[] }> {
    return this.request('/api/ecosystem/plugins/discover');
  }

  installPlugin(target: string): Promise<{ installed?: boolean; target?: string; output?: string }> {
    return this.request('/api/ecosystem/plugins/install', {
      method: 'POST',
      body: JSON.stringify({ target }),
    });
  }

  validatePlugin(target: string, strict = false): Promise<PluginValidateResponse> {
    return this.request<PluginValidateResponse>('/api/ecosystem/plugins/validate', {
      method: 'POST',
      body: JSON.stringify({ target, strict }),
    });
  }

  enablePlugin(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/plugins/${encodeURIComponent(name)}/enable`, {
      method: 'POST',
      body: '{}',
    });
  }

  disablePlugin(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/plugins/${encodeURIComponent(name)}/disable`, {
      method: 'POST',
      body: '{}',
    });
  }

  uninstallPlugin(name: string): Promise<unknown> {
    return this.request(`/api/ecosystem/plugins/${encodeURIComponent(name)}`, { method: 'DELETE' });
  }

  listHooks(): Promise<{ items: HookItem[] }> {
    return this.request('/api/ecosystem/hooks');
  }

  listProjects(): Promise<{ items: ProjectItem[] }> {
    return this.request('/api/ecosystem/projects');
  }

  listPermissionRules(workspace?: string): Promise<{ items: PermissionRuleItem[] }> {
    const qs = workspace ? `?workspace=${encodeURIComponent(workspace)}` : '';
    return this.request(`/api/permissions/rules${qs}`);
  }

  revokePermissionRule(ruleId: string): Promise<{ revoked: boolean }> {
    return this.request(`/api/permissions/rules/${encodeURIComponent(ruleId)}`, {
      method: 'DELETE',
    });
  }

  getSettings(): Promise<EcosystemSettingsResponse> {
    return this.request('/api/ecosystem/settings');
  }

  patchSettings(body: { general: Record<string, boolean> }): Promise<EcosystemSettingsResponse> {
    return this.request('/api/ecosystem/settings', {
      method: 'PATCH',
      body: JSON.stringify(body),
    });
  }

  getCliSettings(): Promise<CliSettingsResponse> {
    return this.request('/api/ecosystem/cli-settings');
  }

  patchCliSettings(body: Partial<CliSettingsMap>): Promise<CliSettingsResponse> {
    return this.request('/api/ecosystem/cli-settings', {
      method: 'PATCH',
      body: JSON.stringify(body),
    });
  }

  setDefaultModel(model: string, thoughtLevel?: string | null): Promise<unknown> {
    return this.request('/api/ecosystem/models/default', {
      method: 'PUT',
      body: JSON.stringify({ model, thought_level: thoughtLevel || null }),
    });
  }

  // ── Proactive Actions ─────────────────────────────────────────────────────

  getActionSummary(): Promise<ActionSummary> {
    return this.request<ActionSummary>('/api/actions/summary');
  }

  previewCron(cronExpr: string, timezone = 'America/New_York', count = 3): Promise<CronPreviewResponse> {
    return this.request<CronPreviewResponse>('/api/actions/cron/preview', {
      method: 'POST',
      body: JSON.stringify({ cron_expr: cronExpr, timezone, count }),
    });
  }

  listActionJobs(): Promise<{ actions_enabled: boolean; items: ActionJob[] }> {
    return this.request('/api/actions/jobs');
  }

  createActionJob(body: Record<string, unknown>): Promise<ActionJob> {
    return this.request<ActionJob>('/api/actions/jobs', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  getActionJob(jobId: string, limit = 20): Promise<{ job: ActionJob; runs: ActionRun[]; next_runs?: string[] }> {
    return this.request(`/api/actions/jobs/${encodeURIComponent(jobId)}?limit=${limit}`);
  }

  updateActionJob(jobId: string, patch: Record<string, unknown>): Promise<ActionJob> {
    return this.request<ActionJob>(`/api/actions/jobs/${encodeURIComponent(jobId)}`, {
      method: 'PATCH',
      body: JSON.stringify(patch),
    });
  }

  deleteActionJob(jobId: string): Promise<{ deleted: boolean }> {
    return this.request(`/api/actions/jobs/${encodeURIComponent(jobId)}`, {
      method: 'DELETE',
    });
  }

  triggerActionJob(
    jobId: string,
    opts: { bypass_gate?: boolean; bypass_quota?: boolean; payload?: string } = {}
  ): Promise<ActionRun> {
    return this.request<ActionRun>(`/api/actions/jobs/${encodeURIComponent(jobId)}/run`, {
      method: 'POST',
      body: JSON.stringify({ trigger_source: 'manual', ...opts }),
    });
  }

  listActionRuns(params: {
    view?: string;
    job_id?: string;
    q?: string;
    limit?: number;
    offset?: number;
  } = {}): Promise<ActionRunsResponse> {
    const qs = new URLSearchParams();
    if (params.view) qs.set('view', params.view);
    if (params.job_id) qs.set('job_id', params.job_id);
    if (params.q) qs.set('q', params.q);
    if (params.limit != null) qs.set('limit', String(params.limit));
    if (params.offset != null) qs.set('offset', String(params.offset));
    const query = qs.toString();
    return this.request<ActionRunsResponse>(`/api/actions/runs${query ? `?${query}` : ''}`);
  }

  getActionRun(runId: string): Promise<ActionRun> {
    return this.request<ActionRun>(`/api/actions/runs/${encodeURIComponent(runId)}`);
  }

  updateActionRun(
    runId: string,
    patch: { is_read?: boolean; is_starred?: boolean; is_archived?: boolean; snoozed_until?: string | null }
  ): Promise<ActionRun> {
    return this.request<ActionRun>(`/api/actions/runs/${encodeURIComponent(runId)}`, {
      method: 'PATCH',
      body: JSON.stringify(patch),
    });
  }

  cancelActionRun(runId: string): Promise<ActionRun> {
    return this.request<ActionRun>(`/api/actions/runs/${encodeURIComponent(runId)}/cancel`, {
      method: 'POST',
      body: '{}',
    });
  }

  retryActionRun(runId: string): Promise<ActionRun> {
    return this.request<ActionRun>(`/api/actions/runs/${encodeURIComponent(runId)}/retry`, {
      method: 'POST',
      body: '{}',
    });
  }

  continueRunInChat(runId: string): Promise<SessionSnapshot> {
    return this.request<SessionSnapshot>(
      `/api/actions/runs/${encodeURIComponent(runId)}/continue-in-chat`,
      { method: 'POST', body: '{}' }
    );
  }

  getActionIssues(): Promise<ActionIssuesResponse> {
    return this.request<ActionIssuesResponse>('/api/actions/issues');
  }

  // ── Workflow Bundles ──────────────────────────────────────────────────────

  listBundles(): Promise<BundlesListResponse> {
    return this.request<BundlesListResponse>('/api/ecosystem/bundles');
  }

  applyBundle(
    bundleId: string,
    body: {
      include_agents?: string[] | null;
      include_skills?: string[] | null;
      include_rules?: string[] | null;
      include_plugins?: string[] | null;
      include_action_jobs?: string[] | null;
      enable_action_jobs?: boolean;
      overwrite_existing?: boolean;
      workspace?: string | null;
    } = {}
  ): Promise<BundleApplyResponse> {
    return this.request<BundleApplyResponse>(
      `/api/ecosystem/bundles/${encodeURIComponent(bundleId)}/apply`,
      {
        method: 'POST',
        body: JSON.stringify(body),
      }
    );
  }

  removeBundle(bundleId: string): Promise<BundleRemoveResponse> {
    return this.request<BundleRemoveResponse>(
      `/api/ecosystem/bundles/${encodeURIComponent(bundleId)}/remove`,
      {
        method: 'POST',
        body: '{}',
      }
    );
  }

  packCustomBundle(body: {
    id: string;
    name: string;
    tagline?: string;
    description?: string;
    category?: string;
    icon?: string;
    color?: string;
    agent_slugs?: string[];
    skill_slugs?: string[];
    rule_slugs?: string[];
    plugin_names?: string[];
    action_job_ids?: string[];
  }): Promise<WorkflowBundle> {
    return this.request<WorkflowBundle>('/api/ecosystem/bundles/pack', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  deleteCustomBundle(bundleId: string): Promise<{ deleted: boolean; id: string }> {
    return this.request(`/api/ecosystem/bundles/${encodeURIComponent(bundleId)}`, {
      method: 'DELETE',
    });
  }

  exportBundlePlugin(
    bundleId: string,
    targetParentDir?: string
  ): Promise<{ exported: boolean; id: string; plugin_path: string; files: string[] }> {
    return this.request(`/api/ecosystem/bundles/${encodeURIComponent(bundleId)}/export-plugin`, {
      method: 'POST',
      body: JSON.stringify({ target_parent_dir: targetParentDir || null }),
    });
  }
}
