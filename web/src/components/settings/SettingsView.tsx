import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { FormField } from '../ui/FormField';
import { ScrollableRegion } from '../ScrollableRegion';
import {
  AlertTriangle,
  Bell,
  BookOpen,
  Check,
  CheckCircle2,
  Edit3,
  ExternalLink,
  Eye,
  EyeOff,
  FolderGit2,
  KeyRound,
  Loader2,
  LogOut,
  MessageSquare,
  Plug,
  Plus,
  Puzzle,
  RefreshCw,
  ShieldCheck,
  Sliders,
  Trash2,
  Webhook,
  X,
  XCircle,
} from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import { formatUserError } from '../../utils/errors';
import { formatModelFamilyLabel } from '../../utils/format';
import {
  AGENT_MODE_OPTIONS,
  ARTIFACT_REVIEW_POLICY_OPTIONS,
  formatOptionWithDetail,
  getCliSettingLabel,
  getGeneralSettingLabel,
  QUEUED_MESSAGES_OPTIONS,
  TOOL_PERMISSION_OPTIONS,
  VALIDATION_MESSAGES,
  VERBOSITY_OPTIONS,
} from '../../utils/uiLabels';
import type {
  CliSettingsMap,
  EcosystemModelItem,
  EcosystemSettingsResponse,
  HookItem,
  InfoResponse,
  McpOAuthStartResponse,
  McpServerItem,
  PermissionRuleItem,
  PluginDiscoverItem,
  PluginItem,
  PluginValidateResponse,
  ProjectItem,
  RuleItem,
  SkillItem,
} from '../../api/types';
import { useConfirmDialog } from '../ConfirmDialog';
import { IconButton } from '../IconButton';
import { getTabId, getTabPanelId, TabBar } from '../ui/TabBar';
import { APP_THEMES, type AppThemeId } from '../../utils/theme';

type DeckTab = 'general' | 'mcp' | 'plugins' | 'skills-rules' | 'hooks-projects' | 'permissions';

interface SettingsViewProps {
  client: GatewayClient;
  info: InfoResponse;
  appTheme?: AppThemeId;
  onSelectTheme?: (theme: AppThemeId) => void;
  compactDensity?: boolean;
  onToggleCompactDensity?: () => void;
  onDisconnect: () => void;
  onStartChatInProject?: (path: string) => void;
}

const SLUG_RE = /^[a-z0-9][a-z0-9_-]{0,63}$/;
const MCP_NAME_RE = /^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$/;
const ENV_KEY_RE = /^[A-Za-z_][A-Za-z0-9_]*$/;

function parseKeyValLines(raw: string, sep: '=' | ':'): { map: Record<string, string>; error?: string } {
  const map: Record<string, string> = {};
  for (const line of raw.split('\n')) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const idx = trimmed.indexOf(sep);
    if (idx <= 0) {
      return { map, error: `Invalid line "${trimmed}" (expected KEY${sep}value)` };
    }
    const key = trimmed.slice(0, idx).trim();
    const val = trimmed.slice(idx + 1).trim();
    if (sep === '=' && !ENV_KEY_RE.test(key)) {
      return { map, error: `Invalid env key "${key}"` };
    }
    map[key] = val;
  }
  return { map };
}

function normalizePluginItem(raw: unknown): PluginItem | null {
  if (typeof raw === 'string') {
    return { name: raw, display_name: raw, enabled: true };
  }
  if (!raw || typeof raw !== 'object') return null;
  const obj = raw as PluginItem;
  const name = obj.name || obj.id || '';
  if (!name) return null;
  const disabled = Boolean(obj.disabled) || obj.enabled === false || obj.status === 'disabled';
  return {
    ...obj,
    name,
    display_name: obj.display_name || obj.displayName || name,
    disabled,
    enabled: !disabled,
  };
}

export function SettingsView({
  client,
  info,
  appTheme = 'obsidian',
  onSelectTheme,
  compactDensity = false,
  onToggleCompactDensity,
  onDisconnect,
  onStartChatInProject,
}: SettingsViewProps) {
  const [tab, setTab] = useState<DeckTab>('general');
  const [toast, setToast] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [reverifyBusy, setReverifyBusy] = useState(false);
  const [notifPerm, setNotifPerm] = useState<string>(() =>
    typeof Notification !== 'undefined' ? Notification.permission : 'unsupported'
  );
  const { confirm, dialog: confirmDialog } = useConfirmDialog();

  // General & CLI settings
  const [ecoSettings, setEcoSettings] = useState<EcosystemSettingsResponse | null>(null);
  const [cliSettings, setCliSettings] = useState<CliSettingsMap | null>(null);
  const [modelsCatalog, setModelsCatalog] = useState<EcosystemModelItem[]>([]);
  const [cliDefaultModelId, setCliDefaultModelId] = useState<string>('');
  const [defaultModel, setDefaultModel] = useState('');
  const [defaultThought, setDefaultThought] = useState('');

  // MCP
  const [mcpServers, setMcpServers] = useState<McpServerItem[]>([]);
  const [mcpFormOpen, setMcpFormOpen] = useState(false);
  const [mcpName, setMcpName] = useState('');
  const [mcpType, setMcpType] = useState<'stdio' | 'http'>('http');
  const [mcpTarget, setMcpTarget] = useState('');
  const [mcpArgs, setMcpArgs] = useState('');
  const [mcpEnvText, setMcpEnvText] = useState('');
  const [mcpHeadersText, setMcpHeadersText] = useState('');
  const [mcpOauthClientId, setMcpOauthClientId] = useState('');
  const [mcpOauthClientSecret, setMcpOauthClientSecret] = useState('');
  const [showMcpSecrets, setShowMcpSecrets] = useState(false);
  const [oauthFlow, setOauthFlow] = useState<{
    server: string;
    data: McpOAuthStartResponse | null;
    error?: string | null;
    manualClientId: string;
    manualClientSecret: string;
  } | null>(null);
  const [oauthCode, setOauthCode] = useState('');

  // Plugins
  const [plugins, setPlugins] = useState<PluginItem[]>([]);
  const [builtins, setBuiltins] = useState<PluginItem[]>([]);
  const [discover, setDiscover] = useState<PluginDiscoverItem[]>([]);
  const [pluginTarget, setPluginTarget] = useState('');
  const [validateStrict, setValidateStrict] = useState(false);
  const [validatingPlugin, setValidatingPlugin] = useState(false);
  const [validateResult, setValidateResult] = useState<PluginValidateResponse | null>(null);

  // Skills & Rules
  const [skills, setSkills] = useState<SkillItem[]>([]);
  const [rules, setRules] = useState<RuleItem[]>([]);
  const [editingSkillSlug, setEditingSkillSlug] = useState<string | null>(null);
  const [newSkillSlug, setNewSkillSlug] = useState('');
  const [newSkillDesc, setNewSkillDesc] = useState('');
  const [newSkillBody, setNewSkillBody] = useState('');
  const [editingRuleSlug, setEditingRuleSlug] = useState<string | null>(null);
  const [newRuleSlug, setNewRuleSlug] = useState('');
  const [newRuleBody, setNewRuleBody] = useState('');

  // Hooks & Projects
  const [hooks, setHooks] = useState<HookItem[]>([]);
  const [projects, setProjects] = useState<ProjectItem[]>([]);

  // Permission Rules
  const [permRules, setPermRules] = useState<PermissionRuleItem[]>([]);
  const [loadError, setLoadError] = useState<{ sections: string[]; detail?: string } | null>(null);
  const loadTabSeqRef = useRef(0);

  const loadTab = useCallback(
    async (targetTab: DeckTab) => {
      const seq = ++loadTabSeqRef.current;
      setLoading(true);
      setLoadError(null);
      const failedSections: string[] = [];
      let firstErrorDetail: string | undefined;
      const recordRejection = (section: string, reason: unknown) => {
        failedSections.push(section);
        if (!firstErrorDetail) {
          firstErrorDetail = formatUserError(reason, `Failed to load ${section.toLowerCase()}.`);
        }
      };

      try {
        if (targetTab === 'general') {
          const [es, cs, mod] = await Promise.allSettled([
            client.getSettings(),
            client.getCliSettings(),
            client.listModels(),
          ]);
          if (seq !== loadTabSeqRef.current) return;
          if (es.status === 'fulfilled') {
            setEcoSettings(es.value);
            setDefaultModel(es.value.gateway_prefs?.model || '');
            setDefaultThought(es.value.gateway_prefs?.thought_level || '');
          } else {
            recordRejection('Gateway settings', es.reason);
          }
          if (cs.status === 'fulfilled') {
            setCliSettings(cs.value.settings);
          } else {
            recordRejection('CLI settings', cs.reason);
          }
          if (mod.status === 'fulfilled') {
            setModelsCatalog(mod.value.items || []);
            setCliDefaultModelId(mod.value.default_model_id || '');
            if (mod.value.gateway_default_model) setDefaultModel(mod.value.gateway_default_model);
            if (mod.value.gateway_default_thought_level) {
              setDefaultThought(mod.value.gateway_default_thought_level);
            }
          } else {
            recordRejection('Models catalog', mod.reason);
          }
        } else if (targetTab === 'mcp') {
          const res = await client.listMcpServers();
          if (seq !== loadTabSeqRef.current) return;
          setMcpServers(res.items || []);
        } else if (targetTab === 'plugins') {
          const [pl, disc] = await Promise.allSettled([
            client.listPlugins(),
            client.discoverPlugins(),
          ]);
          if (seq !== loadTabSeqRef.current) return;
          if (pl.status === 'fulfilled') {
            setPlugins(
              (pl.value.items || [])
                .map(normalizePluginItem)
                .filter((x): x is PluginItem => Boolean(x))
            );
            setBuiltins(
              (pl.value.builtins || [])
                .map(normalizePluginItem)
                .filter((x): x is PluginItem => Boolean(x))
            );
          } else {
            recordRejection('Installed plugins', pl.reason);
          }
          if (disc.status === 'fulfilled') {
            setDiscover(disc.value.items || []);
          } else {
            recordRejection('Plugin discovery', disc.reason);
          }
        } else if (targetTab === 'skills-rules') {
          const [sk, rl] = await Promise.allSettled([client.listSkills(), client.listRules()]);
          if (seq !== loadTabSeqRef.current) return;
          if (sk.status === 'fulfilled') {
            setSkills(sk.value.items || []);
          } else {
            recordRejection('Skills', sk.reason);
          }
          if (rl.status === 'fulfilled') {
            setRules(rl.value.items || []);
          } else {
            recordRejection('Rules', rl.reason);
          }
        } else if (targetTab === 'hooks-projects') {
          const [hk, pr] = await Promise.allSettled([client.listHooks(), client.listProjects()]);
          if (seq !== loadTabSeqRef.current) return;
          if (hk.status === 'fulfilled') {
            setHooks(hk.value.items || []);
          } else {
            recordRejection('Hooks', hk.reason);
          }
          if (pr.status === 'fulfilled') {
            setProjects(pr.value.items || []);
          } else {
            recordRejection('Projects', pr.reason);
          }
        } else if (targetTab === 'permissions') {
          const res = await client.listPermissionRules();
          if (seq !== loadTabSeqRef.current) return;
          setPermRules(res.items || []);
        }

        if (seq === loadTabSeqRef.current && failedSections.length > 0) {
          setLoadError({ sections: failedSections, detail: firstErrorDetail });
        }
      } catch (err) {
        if (seq !== loadTabSeqRef.current) return;
        const sectionLabel =
          targetTab === 'mcp'
            ? 'MCP servers'
            : targetTab === 'permissions'
              ? 'Permission rules'
              : 'Settings';
        setLoadError({
          sections: [sectionLabel],
          detail: formatUserError(err, 'Failed to load settings'),
        });
      } finally {
        if (seq === loadTabSeqRef.current) {
          setLoading(false);
        }
      }
    },
    [client]
  );

  useEffect(() => {
    void loadTab(tab);
  }, [tab, loadTab]);

  async function runAction(fn: () => Promise<unknown>, okMsg: string, reload = true) {
    setToast(null);
    try {
      await fn();
      setToast(okMsg);
      if (reload) await loadTab(tab);
    } catch (err) {
      setToast(`Error: ${err instanceof Error ? err.message : 'action failed'}`);
    }
  }

  async function handleReverifyConnection() {
    setReverifyBusy(true);
    setToast(null);
    try {
      const t0 = performance.now();
      const [h, i] = await Promise.all([client.getHealth(), client.getInfo()]);
      const ms = Math.round(performance.now() - t0);
      setToast(`Verified ${i.hostname} (proto v${h.protocol_version}, agy ${i.agy_version}) in ${ms} ms.`);
    } catch (err) {
      setToast(`Re-verify failed: ${err instanceof Error ? err.message : 'error'}`);
    } finally {
      setReverifyBusy(false);
    }
  }

  function applyCliSettingWithGuard(patch: Partial<CliSettingsMap>, label: string) {
    const isRisky =
      patch.enableTerminalSandbox === false ||
      patch.allowNonWorkspaceAccess === true ||
      patch.useG1Credits === true ||
      patch.toolPermission === 'always-proceed' ||
      patch.agentMode === 'auto';

    if (isRisky) {
      confirm({
        title: `Confirm Risky CLI Setting (${label})`,
        message: `Changing "${label}" reduces host safety guardrails or enables paid credits on "${info.hostname}". Continue?`,
        confirmLabel: 'Apply Setting',
        destructive: true,
        onConfirm: () => {
          void runAction(() => client.patchCliSettings(patch), `Updated ${label}`);
        },
      });
      return;
    }

    void runAction(() => client.patchCliSettings(patch), `Updated ${label}`);
  }

  async function handleStartOAuth(
    name: string,
    manualClientId = '',
    manualClientSecret = ''
  ) {
    setToast(null);
    try {
      const res = await client.startMcpOAuth(name, {
        client_id: manualClientId.trim() || null,
        client_secret: manualClientSecret.trim() || null,
      });
      if (!res.authorization_url || !/^https?:\/\//i.test(res.authorization_url)) {
        throw new Error('Gateway returned a non-HTTP authorization URL.');
      }
      setOauthFlow({
        server: name,
        data: res,
        error: null,
        manualClientId,
        manualClientSecret,
      });
      setOauthCode('');
      window.open(res.authorization_url, '_blank', 'noopener,noreferrer');
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'OAuth discovery failed';
      setOauthFlow({
        server: name,
        data: null,
        error: msg,
        manualClientId,
        manualClientSecret,
      });
    }
  }

  async function handleCompleteOAuth(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!oauthFlow?.data || !oauthCode.trim()) return;
    await runAction(
      async () => {
        await client.completeMcpOAuth(oauthFlow.server, oauthFlow.data!.flow_id, oauthCode.trim());
        setOauthFlow(null);
        setOauthCode('');
      },
      `OAuth connected for ${oauthFlow.server}`
    );
  }

  async function submitMcpServer(launchOAuthAfter: boolean) {
    const cleanName = mcpName.trim();
    const cleanTarget = mcpTarget.trim();
    if (!MCP_NAME_RE.test(cleanName)) {
      setToast(`Error: ${VALIDATION_MESSAGES.mcpServerName}`);
      return;
    }
    if (!cleanTarget || cleanTarget.startsWith('-')) {
      setToast('Error: Target command/URL cannot be empty or start with "-"');
      return;
    }
    if (mcpType === 'http' && !/^https?:\/\//i.test(cleanTarget)) {
      setToast('Error: HTTP MCP server target must start with http:// or https://');
      return;
    }
    const envParsed = parseKeyValLines(mcpEnvText, '=');
    if (envParsed.error) {
      setToast(`Error: ${envParsed.error}`);
      return;
    }
    const hdrParsed = parseKeyValLines(mcpHeadersText, ':');
    if (hdrParsed.error) {
      setToast(`Error: ${hdrParsed.error}`);
      return;
    }

    await runAction(async () => {
      await client.addMcpServer({
        name: cleanName,
        type: mcpType,
        target: cleanTarget,
        args: mcpArgs.trim() ? mcpArgs.trim().split(/\s+/) : [],
        env: Object.keys(envParsed.map).length > 0 ? envParsed.map : undefined,
        headers: Object.keys(hdrParsed.map).length > 0 ? hdrParsed.map : undefined,
        oauth_client_id: mcpOauthClientId.trim() || null,
        oauth_client_secret: mcpOauthClientSecret.trim() || null,
      });
      const cid = mcpOauthClientId.trim();
      const csec = mcpOauthClientSecret.trim();
      setMcpName('');
      setMcpTarget('');
      setMcpArgs('');
      setMcpEnvText('');
      setMcpHeadersText('');
      setMcpOauthClientId('');
      setMcpOauthClientSecret('');
      setMcpFormOpen(false);
      if (launchOAuthAfter && mcpType === 'http') {
        await handleStartOAuth(cleanName, cid, csec);
      }
    }, `Added MCP server "${cleanName}"`);
  }

  async function handleValidatePlugin() {
    if (!pluginTarget.trim() || validatingPlugin) return;
    setValidatingPlugin(true);
    setValidateResult(null);
    setToast(null);
    try {
      const res = await client.validatePlugin(pluginTarget.trim(), validateStrict);
      setValidateResult(res);
    } catch (err) {
      setToast(`Validation error: ${err instanceof Error ? err.message : 'failed'}`);
    } finally {
      setValidatingPlugin(false);
    }
  }

  const uniqueModelFamilies = useMemo(
    () =>
      Array.from(
        new Map(
          modelsCatalog.map((m) => {
            const id = m.family || m.model_id;
            return [id, formatModelFamilyLabel(m.display_name, id)];
          })
        ).entries()
      ),
    [modelsCatalog]
  );

  const tabs: Array<{ id: DeckTab; label: string; icon: typeof Sliders }> = [
    { id: 'general', label: 'General', icon: Sliders },
    { id: 'mcp', label: 'MCP', icon: Plug },
    { id: 'plugins', label: 'Plugins', icon: Puzzle },
    { id: 'skills-rules', label: 'Skills & Rules', icon: BookOpen },
    { id: 'hooks-projects', label: 'Hooks & Projects', icon: Webhook },
    { id: 'permissions', label: 'Permissions', icon: ShieldCheck },
  ];

  const effectiveDefaultModel = defaultModel || cliDefaultModelId;
  const tabIdPrefix = useId();
  const mcpFormId = useId();

  return (
    <div className="h-full flex flex-col bg-chassis-void overflow-hidden">
      {/* Header Sub-Tabs */}
      <div className="shrink-0 px-4 sm:px-6 py-3 bg-stratum-base border-b border-hairline flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 overflow-x-auto">
          <TabBar
            idPrefix={tabIdPrefix}
            ariaLabel="Settings sections"
            activeId={tab}
            onChange={setTab}
            tabClassName="px-2.5 py-1.5 rounded-[6px] text-xs font-mono inline-flex items-center gap-1.5 shrink-0"
            items={tabs.map(({ id, label, icon: Icon }) => ({
              id,
              label,
              icon: <Icon className="w-3.5 h-3.5" aria-hidden="true" />,
            }))}
          />
        </div>
        <IconButton
          size="sm"
          onClick={() => void loadTab(tab)}
          className="h-8 w-8 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
          label="Refresh settings"
          tooltip="Refresh"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin text-signal-cyan' : ''}`} />
        </IconButton>
      </div>

      {/* Body */}
      <div className="flex-1 overflow-y-auto p-4 sm:p-6">
        <div className="max-w-5xl mx-auto space-y-5">
          {loadError && (
            <div
              role="alert"
              className="rounded-xl bg-signal-crimson-dim/85 border border-signal-crimson/40 px-4 py-3 flex flex-wrap items-center justify-between gap-3 text-xs text-signal-crimson"
            >
              <div className="flex items-start gap-2.5 min-w-0">
                <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                <div className="space-y-0.5 min-w-0">
                  <div className="font-semibold text-ink-primary">
                    Failed to load: {loadError.sections.join(', ')}
                  </div>
                  {loadError.detail && (
                    <div className="text-signal-crimson/90">{loadError.detail}</div>
                  )}
                </div>
              </div>
              <button
                type="button"
                disabled={loading}
                onClick={() => void loadTab(tab)}
                className="shrink-0 h-8 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-50"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
                Retry
              </button>
            </div>
          )}

          {toast && (
            <div className="rounded-xl bg-stratum-base border border-signal-cyan/40 px-4 py-2.5 text-xs font-mono text-signal-cyan flex items-center justify-between gap-2">
              <span className="whitespace-pre-wrap">{toast}</span>
              <IconButton
                size="compact"
                onClick={() => setToast(null)}
                label="Dismiss notification"
                className="-mr-1 rounded-full hover:bg-stratum-raised"
              >
                <X className="w-3.5 h-3.5" />
              </IconButton>
            </div>
          )}

          {/* ── GENERAL & CLI SETTINGS ────────────────────────────────── */}
          {tab === 'general' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'general')}
              aria-labelledby={getTabId(tabIdPrefix, 'general')}
              className="grid grid-cols-1 md:grid-cols-2 gap-4"
            >
              {/* Connected Host */}
              <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
                <div className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Connected Gateway
                </div>
                <div className="text-xs font-mono space-y-1.5 text-ink-secondary">
                  <div>
                    Host: <span className="text-ink-primary">{info.hostname}</span>
                  </div>
                  <div>
                    Origin: <span className="text-ink-primary">{window.location.origin}</span>
                  </div>
                  <div>
                    Default cwd: <span className="text-ink-primary">{info.default_cwd}</span>
                  </div>
                  <div>
                    Versions:{' '}
                    <span className="text-ink-primary">
                      agy {info.agy_version} · gw {info.gateway_version}
                    </span>
                  </div>
                </div>

                {/* Web Display & Notifications */}
                <div className="pt-2 border-t border-hairline space-y-2.5">
                  {onSelectTheme && (
                    <div className="space-y-1.5">
                      <div className="flex items-center justify-between text-xs font-mono">
                        <span className="text-ink-secondary">Theme</span>
                        <span className="text-[11px] text-ink-muted">
                          {APP_THEMES.find((t) => t.id === appTheme)?.label ?? 'Obsidian'}
                        </span>
                      </div>
                      <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="App theme">
                        {APP_THEMES.map((opt) => {
                          const selected = opt.id === appTheme;
                          return (
                            <button
                              key={opt.id}
                              type="button"
                              role="radio"
                              aria-checked={selected}
                              onClick={() => onSelectTheme(opt.id)}
                              className={`flex flex-col gap-2 p-2 rounded-2xl text-left transition-colors ${
                                selected
                                  ? 'bg-signal-cyan-dim ring-2 ring-signal-cyan text-signal-cyan'
                                  : 'bg-stratum-raised text-ink-primary hover:bg-stratum-elevated'
                              }`}
                            >
                              <span
                                className="flex flex-col justify-between w-full h-11 p-2 rounded-xl"
                                style={{ backgroundColor: opt.swatches[0], forcedColorAdjust: 'none' }}
                                aria-hidden="true"
                              >
                                <span
                                  className="w-5 h-1.5 rounded-full"
                                  style={{ backgroundColor: opt.swatches[2] }}
                                />
                                <span className="flex flex-col gap-1">
                                  <span
                                    className="w-4/5 h-1.5 rounded-full"
                                    style={{ backgroundColor: opt.swatches[1] }}
                                  />
                                  <span
                                    className="w-3/5 h-1.5 rounded-full"
                                    style={{ backgroundColor: opt.swatches[1] }}
                                  />
                                </span>
                              </span>
                              <span className="flex items-center justify-between gap-1 px-0.5 w-full">
                                <span className="text-xs font-medium truncate">{opt.label}</span>
                                {selected && <Check className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}
                  {onToggleCompactDensity && (
                    <div className="flex items-center justify-between text-xs font-mono">
                      <span className="text-ink-secondary">Chat List Density</span>
                      <button
                        type="button"
                        onClick={onToggleCompactDensity}
                        className="px-2.5 py-1 rounded-full bg-stratum-raised border border-hairline text-ink-primary"
                      >
                        {compactDensity ? 'Compact' : 'Comfortable'}
                      </button>
                    </div>
                  )}
                  <div className="flex items-center justify-between text-xs font-mono">
                    <span className="text-ink-secondary inline-flex items-center gap-1.5">
                      <Bell className="w-3.5 h-3.5" /> Browser Notifications
                    </span>
                    {notifPerm === 'granted' ? (
                      <span className="text-signal-emerald">GRANTED</span>
                    ) : notifPerm === 'denied' ? (
                      <span className="text-signal-crimson">BLOCKED</span>
                    ) : notifPerm === 'default' ? (
                      <button
                        type="button"
                        onClick={async () => {
                          const res = await Notification.requestPermission();
                          setNotifPerm(res);
                        }}
                        className="px-2.5 py-1 rounded-full bg-signal-cyan-dim text-signal-cyan"
                      >
                        Enable
                      </button>
                    ) : (
                      <span className="text-ink-muted">UNSUPPORTED</span>
                    )}
                  </div>
                </div>

                <div className="flex flex-wrap gap-2 pt-1">
                  <button
                    type="button"
                    disabled={reverifyBusy}
                    onClick={() => void handleReverifyConnection()}
                    className="h-9 px-3.5 rounded-full bg-stratum-raised border border-hairline text-xs font-mono text-ink-primary inline-flex items-center gap-1.5"
                  >
                    {reverifyBusy ? (
                      <Loader2 className="w-3.5 h-3.5 animate-spin text-signal-cyan" />
                    ) : (
                      <ShieldCheck className="w-3.5 h-3.5 text-signal-cyan" />
                    )}
                    Re-verify
                  </button>
                  <button
                    type="button"
                    onClick={onDisconnect}
                    className="h-9 px-4 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-xs font-medium inline-flex items-center gap-1.5"
                  >
                    <LogOut className="w-3.5 h-3.5" /> Disconnect &amp; Clear Token
                  </button>
                </div>
              </div>

              {/* Gateway Default Model Catalog */}
              <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                    Default Model Preference
                  </span>
                  {cliDefaultModelId && (
                    <span className="text-[10.5px] font-mono text-ink-muted">
                      CLI: {cliDefaultModelId}
                    </span>
                  )}
                </div>

                {uniqueModelFamilies.length > 0 && (
                  <div
                    role="group"
                    aria-label="Default model family"
                    className="grid grid-cols-1 sm:grid-cols-2 gap-1.5"
                  >
                    {uniqueModelFamilies.map(([id, label]) => {
                      const active = effectiveDefaultModel === id;
                      return (
                        <button
                          key={id}
                          type="button"
                          aria-pressed={active}
                          onClick={() => {
                            setDefaultModel(id);
                            void runAction(
                              () => client.setDefaultModel(id, defaultThought || null),
                              `Default model set to ${label}`
                            );
                          }}
                          className={`px-3 py-2 rounded-xl border text-left text-xs font-mono transition-colors ${
                            active
                              ? 'bg-signal-cyan-dim border-signal-cyan/60 text-signal-cyan'
                              : 'bg-stratum-well border-hairline text-ink-secondary hover:text-ink-primary'
                          }`}
                        >
                          <div className="font-semibold truncate">{label}</div>
                          <div className="text-[10px] text-ink-muted truncate">{id}</div>
                        </button>
                      );
                    })}
                  </div>
                )}

                <div className="space-y-1.5">
                  <div className="text-[10.5px] font-mono text-ink-muted">Thinking Effort</div>
                  <div
                    role="group"
                    aria-label="Thinking effort"
                    className="grid grid-cols-4 gap-1.5"
                  >
                    {(['low', 'medium', 'high', 'xhigh'] as const).map((lvl) => (
                      <button
                        key={lvl}
                        type="button"
                        aria-pressed={defaultThought === lvl}
                        onClick={() => {
                          setDefaultThought(lvl);
                          if (effectiveDefaultModel) {
                            void runAction(
                              () => client.setDefaultModel(effectiveDefaultModel, lvl),
                              `Default thought level set to ${lvl}`
                            );
                          }
                        }}
                        className={`h-8 rounded-lg border text-xs font-mono capitalize ${
                          defaultThought === lvl
                            ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                            : 'bg-stratum-well border-hairline text-ink-secondary hover:text-ink-primary'
                        }`}
                      >
                        {lvl}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="flex gap-2">
                  <FormField label="Custom model ID" hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={defaultModel}
                        onChange={(e) => setDefaultModel(e.target.value)}
                        placeholder="Custom model ID…"
                        className="flex-1 h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                      />
                    )}
                  </FormField>
                  <button
                    type="button"
                    disabled={!defaultModel.trim()}
                    onClick={() =>
                      void runAction(
                        () => client.setDefaultModel(defaultModel.trim(), defaultThought || null),
                        'Saved default model preference'
                      )
                    }
                    className="h-9 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold disabled:opacity-40"
                  >
                    Save
                  </button>
                </div>
              </div>

              {/* Allowlisted Gemini Settings */}
              <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
                <div className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Allowlisted Gemini Settings
                </div>
                {(['previewFeatures', 'enablePromptCompletion'] as const).map((key) => {
                  const val = Boolean(ecoSettings?.settings?.general?.[key]);
                  const label = getGeneralSettingLabel(key);
                  return (
                    <label
                      key={key}
                      title={`general.${key}`}
                      className="flex items-center justify-between gap-2 text-xs text-ink-primary cursor-pointer"
                    >
                      <span>{label}</span>
                      <input
                        type="checkbox"
                        checked={val}
                        onChange={(e) =>
                          void runAction(
                            () => client.patchSettings({ general: { [key]: e.target.checked } }),
                            `Updated ${label}`
                          )
                        }
                        className="accent-signal-cyan w-4 h-4"
                      />
                    </label>
                  );
                })}
                <div className="pt-2 border-t border-hairline text-[11px] font-mono text-ink-muted space-y-1">
                  <div className="text-ink-secondary">Keyboard Shortcuts</div>
                  <div>Ctrl/Cmd + K · Focus session search</div>
                  <div>Ctrl/Cmd + N · New chat session</div>
                  <div>Ctrl/Cmd + J · Toggle Quick Notes</div>
                </div>
              </div>

              {/* Antigravity CLI Settings (All 5 enums + 4 booleans + risky interlocks) */}
              {cliSettings && (
                <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
                  <div className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                    Antigravity CLI Settings
                  </div>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    <FormField
                      label={getCliSettingLabel('agentMode')}
                      className="space-y-1"
                      labelClassName="block text-[10.5px] font-mono text-ink-muted"
                    >
                      {(field) => (
                        <select
                          {...field}
                          title="agentMode"
                          value={cliSettings.agentMode || ''}
                          onChange={(e) =>
                            applyCliSettingWithGuard(
                              { agentMode: e.target.value },
                              getCliSettingLabel('agentMode')
                            )
                          }
                          className="w-full h-8 rounded-[8px] bg-stratum-well border border-hairline px-2 font-mono text-xs text-ink-primary"
                        >
                          {AGENT_MODE_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {formatOptionWithDetail(opt)}
                            </option>
                          ))}
                        </select>
                      )}
                    </FormField>
                    <FormField
                      label={getCliSettingLabel('toolPermission')}
                      className="space-y-1"
                      labelClassName="block text-[10.5px] font-mono text-ink-muted"
                    >
                      {(field) => (
                        <select
                          {...field}
                          title="toolPermission"
                          value={cliSettings.toolPermission}
                          onChange={(e) =>
                            applyCliSettingWithGuard(
                              { toolPermission: e.target.value },
                              getCliSettingLabel('toolPermission')
                            )
                          }
                          className="w-full h-8 rounded-[8px] bg-stratum-well border border-hairline px-2 font-mono text-xs text-ink-primary"
                        >
                          {TOOL_PERMISSION_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {formatOptionWithDetail(opt)}
                            </option>
                          ))}
                        </select>
                      )}
                    </FormField>
                    <FormField
                      label={getCliSettingLabel('artifactReviewPolicy')}
                      className="space-y-1"
                      labelClassName="block text-[10.5px] font-mono text-ink-muted"
                    >
                      {(field) => (
                        <select
                          {...field}
                          title="artifactReviewPolicy"
                          value={cliSettings.artifactReviewPolicy || 'asks-for-review'}
                          onChange={(e) =>
                            applyCliSettingWithGuard(
                              { artifactReviewPolicy: e.target.value },
                              getCliSettingLabel('artifactReviewPolicy')
                            )
                          }
                          className="w-full h-8 rounded-[8px] bg-stratum-well border border-hairline px-2 font-mono text-xs text-ink-primary"
                        >
                          {ARTIFACT_REVIEW_POLICY_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {formatOptionWithDetail(opt)}
                            </option>
                          ))}
                        </select>
                      )}
                    </FormField>
                    <FormField
                      label={getCliSettingLabel('queuedMessages')}
                      className="space-y-1"
                      labelClassName="block text-[10.5px] font-mono text-ink-muted"
                    >
                      {(field) => (
                        <select
                          {...field}
                          title="queuedMessages"
                          value={cliSettings.queuedMessages || 'queue'}
                          onChange={(e) =>
                            applyCliSettingWithGuard(
                              { queuedMessages: e.target.value },
                              getCliSettingLabel('queuedMessages')
                            )
                          }
                          className="w-full h-8 rounded-[8px] bg-stratum-well border border-hairline px-2 font-mono text-xs text-ink-primary"
                        >
                          {QUEUED_MESSAGES_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {formatOptionWithDetail(opt)}
                            </option>
                          ))}
                        </select>
                      )}
                    </FormField>
                    <FormField
                      label={getCliSettingLabel('verbosity')}
                      className="space-y-1 sm:col-span-2"
                      labelClassName="block text-[10.5px] font-mono text-ink-muted"
                    >
                      {(field) => (
                        <select
                          {...field}
                          title="verbosity"
                          value={cliSettings.verbosity}
                          onChange={(e) =>
                            applyCliSettingWithGuard(
                              { verbosity: e.target.value },
                              getCliSettingLabel('verbosity')
                            )
                          }
                          className="w-full h-8 rounded-[8px] bg-stratum-well border border-hairline px-2 font-mono text-xs text-ink-primary"
                        >
                          {VERBOSITY_OPTIONS.map((opt) => (
                            <option key={opt.value} value={opt.value}>
                              {formatOptionWithDetail(opt)}
                            </option>
                          ))}
                        </select>
                      )}
                    </FormField>
                  </div>
                  <div className="space-y-2 pt-1">
                    {(
                      [
                        'enableTerminalSandbox',
                        'allowNonWorkspaceAccess',
                        'useG1Credits',
                        'notifications',
                      ] as const
                    ).map((k) => {
                      const label = getCliSettingLabel(k);
                      return (
                        <label
                          key={k}
                          title={k}
                          className="flex items-center justify-between text-xs text-ink-primary cursor-pointer"
                        >
                          <span>{label}</span>
                          <input
                            type="checkbox"
                            checked={Boolean(cliSettings[k])}
                            onChange={(e) =>
                              applyCliSettingWithGuard({ [k]: e.target.checked }, label)
                            }
                            className="accent-signal-cyan w-4 h-4"
                          />
                        </label>
                      );
                    })}
                  </div>
                </div>
              )}
            </div>
          )}

          {/* ── MCP SERVERS + OAUTH PKCE ──────────────────────────────── */}
          {tab === 'mcp' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'mcp')}
              aria-labelledby={getTabId(tabIdPrefix, 'mcp')}
              className="space-y-4"
            >
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-semibold text-ink-primary">
                  MCP Servers ({mcpServers.length})
                </h2>
                <button
                  type="button"
                  aria-expanded={mcpFormOpen}
                  aria-controls={mcpFormId}
                  onClick={() => setMcpFormOpen((v) => !v)}
                  className="h-9 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1"
                >
                  <Plus className="w-3.5 h-3.5" /> Add MCP Server
                </button>
              </div>

              {mcpFormOpen && (
                <form
                  id={mcpFormId}
                  onSubmit={(e) => {
                    e.preventDefault();
                    void submitMcpServer(false);
                  }}
                  className="rounded-2xl bg-stratum-base border border-hairline-strong p-4 space-y-3"
                >
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                    <FormField label="Server name" required hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          required
                          value={mcpName}
                          onChange={(e) => setMcpName(e.target.value)}
                          placeholder="Server name (e.g. linear)"
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                    <FormField label="Server transport type" hideLabel>
                      {(field) => (
                        <select
                          {...field}
                          value={mcpType}
                          onChange={(e) => setMcpType(e.target.value as 'stdio' | 'http')}
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                        >
                          <option value="http">http</option>
                          <option value="stdio">stdio</option>
                        </select>
                      )}
                    </FormField>
                    <FormField label={mcpType === 'http' ? 'Server URL' : 'Server command'} required hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          required
                          value={mcpTarget}
                          onChange={(e) => setMcpTarget(e.target.value)}
                          placeholder={mcpType === 'http' ? 'https://mcp.example.com' : 'npx / binary'}
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                  </div>

                  {mcpType === 'stdio' && (
                    <FormField label="Space-separated arguments" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          value={mcpArgs}
                          onChange={(e) => setMcpArgs(e.target.value)}
                          placeholder="Optional space-separated args"
                          className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                  )}

                  <div className="flex items-center justify-between">
                    <span className="text-[11px] font-mono text-ink-muted">
                      Secrets &amp; Auth (optional)
                    </span>
                    <button
                      type="button"
                      onClick={() => setShowMcpSecrets((v) => !v)}
                      className="text-[11px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
                    >
                      {showMcpSecrets ? (
                        <>
                          <EyeOff className="w-3 h-3" /> Hide values
                        </>
                      ) : (
                        <>
                          <Eye className="w-3 h-3" /> Show values
                        </>
                      )}
                    </button>
                  </div>

                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    <FormField label="Environment variables" hideLabel>
                      {(field) => (
                        <textarea
                          {...field}
                          rows={2}
                          value={mcpEnvText}
                          onChange={(e) => setMcpEnvText(e.target.value)}
                          placeholder={'Env vars (NAME=value per line)'}
                          className="w-full rounded-[8px] bg-stratum-well border border-hairline p-2.5 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                    {mcpType === 'http' && (
                      <FormField label="HTTP headers" hideLabel>
                        {(field) => (
                          <textarea
                            {...field}
                            rows={2}
                            value={mcpHeadersText}
                            onChange={(e) => setMcpHeadersText(e.target.value)}
                            placeholder={'HTTP Headers (Header: value per line)'}
                            className="w-full rounded-[8px] bg-stratum-well border border-hairline p-2.5 font-mono text-xs text-ink-primary"
                          />
                        )}
                      </FormField>
                    )}
                  </div>

                  {mcpType === 'http' && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                      <FormField label="OAuth Client ID" hideLabel>
                        {(field) => (
                          <input
                            {...field}
                            type="text"
                            value={mcpOauthClientId}
                            onChange={(e) => setMcpOauthClientId(e.target.value)}
                            placeholder="Optional OAuth Client ID"
                            className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                          />
                        )}
                      </FormField>
                      <FormField label="OAuth Client Secret" hideLabel>
                        {(field) => (
                          <input
                            {...field}
                            type={showMcpSecrets ? 'text' : 'password'}
                            value={mcpOauthClientSecret}
                            onChange={(e) => setMcpOauthClientSecret(e.target.value)}
                            placeholder="Optional OAuth Client Secret"
                            className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                          />
                        )}
                      </FormField>
                    </div>
                  )}

                  <div className="flex flex-wrap justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => setMcpFormOpen(false)}
                      className="h-8 px-3 rounded-full bg-stratum-raised text-xs text-ink-secondary"
                    >
                      Cancel
                    </button>
                    {mcpType === 'http' && (
                      <button
                        type="button"
                        onClick={() => void submitMcpServer(true)}
                        className="h-8 px-3.5 rounded-full bg-signal-cyan-dim border border-signal-cyan/40 text-signal-cyan text-xs font-mono inline-flex items-center gap-1"
                      >
                        <KeyRound className="w-3 h-3" /> Save &amp; Authenticate with OAuth
                      </button>
                    )}
                    <button
                      type="submit"
                      className="h-8 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                    >
                      Add Server
                    </button>
                  </div>
                </form>
              )}

              {oauthFlow && (
                <div className="rounded-2xl bg-signal-cyan-dim/35 border border-signal-cyan/50 p-4 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <span className="text-xs font-mono text-signal-cyan font-semibold">
                        OAuth 2.0 PKCE · {oauthFlow.server}
                      </span>
                      {oauthFlow.data?.registration_method && (
                        <span className="ml-2 text-[10.5px] font-mono text-ink-secondary">
                          ({oauthFlow.data.registration_method})
                        </span>
                      )}
                    </div>
                    {oauthFlow.data?.authorization_url &&
                      /^https?:\/\//i.test(oauthFlow.data.authorization_url) && (
                        <a
                          href={oauthFlow.data.authorization_url}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="text-xs font-mono text-signal-cyan underline inline-flex items-center gap-1"
                        >
                          Open Auth Page <ExternalLink className="w-3 h-3" />
                        </a>
                      )}
                  </div>

                  {oauthFlow.data?.redirect_uri && (
                    <div className="text-[11px] font-mono text-ink-muted break-all">
                      Redirect URI: {oauthFlow.data.redirect_uri}
                    </div>
                  )}

                  {oauthFlow.error && (
                    <div className="rounded-lg bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 text-xs font-mono text-signal-crimson">
                      {oauthFlow.error}
                    </div>
                  )}

                  {/* Manual Client ID / Secret Fallback & Retry Discovery */}
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                    <FormField label="Manual Client ID" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          value={oauthFlow.manualClientId}
                          onChange={(e) =>
                            setOauthFlow((prev) =>
                              prev ? { ...prev, manualClientId: e.target.value } : null
                            )
                          }
                          placeholder="Manual Client ID (optional)"
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                    <FormField label="Manual Client Secret" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="password"
                          value={oauthFlow.manualClientSecret}
                          onChange={(e) =>
                            setOauthFlow((prev) =>
                              prev ? { ...prev, manualClientSecret: e.target.value } : null
                            )
                          }
                          placeholder="Manual Client Secret (optional)"
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                    <button
                      type="button"
                      onClick={() =>
                        void handleStartOAuth(
                          oauthFlow.server,
                          oauthFlow.manualClientId,
                          oauthFlow.manualClientSecret
                        )
                      }
                      className="h-9 px-3 rounded-[8px] bg-stratum-raised border border-hairline text-xs font-mono text-signal-cyan"
                    >
                      Retry Discovery
                    </button>
                  </div>

                  {oauthFlow.data && (
                    <form onSubmit={handleCompleteOAuth} className="flex flex-wrap gap-2">
                      <FormField label="Authorization code" required hideLabel>
                        {(field) => (
                          <input
                            {...field}
                            type="text"
                            required
                            value={oauthCode}
                            onChange={(e) => setOauthCode(e.target.value)}
                            placeholder="Paste authorization code from callback URL…"
                            className="flex-1 min-w-[200px] h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                          />
                        )}
                      </FormField>
                      <button
                        type="submit"
                        className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                      >
                        Complete
                      </button>
                    </form>
                  )}

                  <div className="flex justify-end">
                    <button
                      type="button"
                      onClick={() => setOauthFlow(null)}
                      className="h-8 px-3 rounded-full bg-stratum-raised text-xs text-ink-secondary"
                    >
                      Close
                    </button>
                  </div>
                </div>
              )}

              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {mcpServers.map((srv) => {
                  const isDisabled = Boolean(srv.disabled) || srv.status === 'disabled';
                  const isHttp = srv.type === 'http' || Boolean(srv.server_url || srv.serverUrl);
                  const oauthObj =
                    typeof srv.oauth_status === 'object' && srv.oauth_status !== null
                      ? srv.oauth_status
                      : null;
                  const isOAuthAuthed = Boolean(oauthObj?.authenticated ?? oauthObj?.connected);
                  const envKeys =
                    srv.env_keys && srv.env_keys.length > 0
                      ? srv.env_keys
                      : Object.keys(srv.env || {});
                  const headerKeys =
                    srv.header_keys && srv.header_keys.length > 0
                      ? srv.header_keys
                      : Object.keys(srv.headers || {});
                  const targetDisplay =
                    srv.server_url ||
                    srv.serverUrl ||
                    (srv.command
                      ? [srv.command, ...(srv.args || [])].join(' ')
                      : '—');

                  return (
                    <div
                      key={srv.name}
                      className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-2.5"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                          <span
                            className={`w-2.5 h-2.5 rounded-full shrink-0 ${
                              isDisabled ? 'bg-ink-muted' : 'bg-signal-emerald'
                            }`}
                          />
                          <span className="text-sm font-semibold text-ink-primary truncate">
                            {srv.name}
                          </span>
                          <span className="px-1.5 py-0.5 rounded bg-stratum-raised text-[10px] font-mono uppercase text-ink-secondary">
                            {srv.type || 'mcp'}
                          </span>
                          {isOAuthAuthed && (
                            <span className="px-1.5 py-0.5 rounded bg-signal-emerald-dim text-[10px] font-mono uppercase text-signal-emerald">
                              OAUTH
                            </span>
                          )}
                        </div>
                        <div className="flex items-center gap-1 shrink-0">
                          <button
                            type="button"
                            onClick={() =>
                              void runAction(
                                () =>
                                  isDisabled
                                    ? client.enableMcpServer(srv.name)
                                    : client.disableMcpServer(srv.name),
                                `${isDisabled ? 'Enabled' : 'Disabled'} ${srv.name}`
                              )
                            }
                            className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-primary"
                          >
                            {isDisabled ? 'Enable' : 'Disable'}
                          </button>
                          <IconButton
                            size="sm"
                            label={`Remove MCP server ${srv.name}`}
                            onClick={() =>
                              confirm({
                                title: 'Remove MCP Server',
                                message: `Remove MCP server "${srv.name}"?`,
                                confirmLabel: 'Remove',
                                destructive: true,
                                onConfirm: () => {
                                  void runAction(
                                    () => client.removeMcpServer(srv.name),
                                    `Removed ${srv.name}`
                                  );
                                },
                              })
                            }
                            className="w-7 h-7 rounded-full text-ink-muted hover:text-signal-crimson"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </IconButton>
                        </div>
                      </div>

                      <div className="text-[11px] font-mono text-ink-muted truncate">
                        {targetDisplay}
                      </div>

                      {oauthObj?.scope && (
                        <div className="text-[10.5px] font-mono text-ink-secondary truncate">
                          Scope: {oauthObj.scope}
                        </div>
                      )}

                      {(envKeys.length > 0 || headerKeys.length > 0) && (
                        <div className="flex flex-wrap gap-1 text-[10px] font-mono">
                          {envKeys.map((k) => (
                            <span
                              key={k}
                              className="px-1.5 py-0.5 rounded bg-signal-violet-dim text-signal-violet"
                            >
                              {k}=[REDACTED]
                            </span>
                          ))}
                          {headerKeys.map((k) => (
                            <span
                              key={k}
                              className="px-1.5 py-0.5 rounded bg-signal-violet-dim text-signal-violet"
                            >
                              H:{k}=[REDACTED]
                            </span>
                          ))}
                        </div>
                      )}

                      {isHttp && (
                        <div className="flex flex-wrap items-center gap-1.5 pt-1 border-t border-hairline">
                          <button
                            type="button"
                            onClick={() => void handleStartOAuth(srv.name)}
                            className="h-7 px-2.5 rounded-full bg-signal-cyan-dim text-signal-cyan text-[11px] font-mono inline-flex items-center gap-1"
                          >
                            <KeyRound className="w-3 h-3" />{' '}
                            {isOAuthAuthed ? 'Reconnect OAuth' : 'OAuth Sign-In'}
                          </button>
                          {isOAuthAuthed && oauthObj?.has_refresh_token !== false && (
                            <button
                              type="button"
                              onClick={() =>
                                void runAction(
                                  () => client.refreshMcpOAuth(srv.name),
                                  `Refreshed OAuth for ${srv.name}`
                                )
                              }
                              className="h-7 px-2.5 rounded-full bg-stratum-raised text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
                            >
                              Refresh Token
                            </button>
                          )}
                          {isOAuthAuthed && (
                            <button
                              type="button"
                              onClick={() =>
                                void runAction(
                                  () => client.signOutMcpOAuth(srv.name),
                                  `Signed out OAuth for ${srv.name}`
                                )
                              }
                              className="h-7 px-2.5 rounded-full bg-signal-crimson-dim text-[11px] font-mono text-signal-crimson"
                            >
                              Sign Out
                            </button>
                          )}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {/* ── PLUGINS ───────────────────────────────────────────────── */}
          {tab === 'plugins' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'plugins')}
              aria-labelledby={getTabId(tabIdPrefix, 'plugins')}
              className="space-y-5"
            >
              <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (!pluginTarget.trim()) return;
                    const target = pluginTarget.trim();
                    void runAction(async () => {
                      const res = await client.installPlugin(target);
                      setPluginTarget('');
                      if (res?.output) {
                        setToast(res.output);
                      }
                    }, `Installed plugin ${target}`);
                  }}
                  className="flex flex-wrap gap-2"
                >
                  <FormField label="Plugin path, URL, or marketplace name" hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={pluginTarget}
                        onChange={(e) => setPluginTarget(e.target.value)}
                        placeholder="Plugin path, URL, or name@marketplace…"
                        className="flex-1 min-w-[200px] h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                      />
                    )}
                  </FormField>
                  <button
                    type="button"
                    disabled={!pluginTarget.trim() || validatingPlugin}
                    onClick={() => void handleValidatePlugin()}
                    className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-xs font-mono text-ink-primary inline-flex items-center gap-1.5 disabled:opacity-40"
                  >
                    {validatingPlugin && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                    Validate
                  </button>
                  <button
                    type="submit"
                    disabled={!pluginTarget.trim()}
                    className="h-10 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold disabled:opacity-40"
                  >
                    Install
                  </button>
                </form>

                <label className="inline-flex items-center gap-2 text-xs font-mono text-ink-secondary cursor-pointer">
                  <input
                    type="checkbox"
                    checked={validateStrict}
                    onChange={(e) => setValidateStrict(e.target.checked)}
                    className="accent-signal-cyan"
                  />
                  Strict validation (--strict)
                </label>

                {validateResult && (
                  <div
                    className={`rounded-xl border p-3 text-xs font-mono space-y-1.5 ${
                      validateResult.valid
                        ? 'bg-signal-emerald-dim/40 border-signal-emerald/40 text-signal-emerald'
                        : 'bg-signal-crimson-dim/40 border-signal-crimson/40 text-signal-crimson'
                    }`}
                  >
                    <div className="flex items-center gap-1.5 font-semibold">
                      {validateResult.valid ? (
                        <CheckCircle2 className="w-4 h-4" />
                      ) : (
                        <XCircle className="w-4 h-4" />
                      )}
                      {validateResult.valid ? 'Plugin validation passed' : 'Plugin validation failed'}
                    </div>
                    {validateResult.errors && validateResult.errors.length > 0 && (
                      <ul className="list-disc pl-4 space-y-0.5 text-[11px]">
                        {validateResult.errors.map((e, i) => (
                          <li key={i}>{e}</li>
                        ))}
                      </ul>
                    )}
                    {Boolean(validateResult.output || validateResult.report) && (
                      <ScrollableRegion
                        as="pre"
                        label="Plugin validation output"
                        className="rounded bg-stratum-well border border-hairline p-2 text-[11px] text-ink-secondary overflow-x-auto max-h-40 whitespace-pre-wrap m-0"
                      >
                        {validateResult.output || JSON.stringify(validateResult.report, null, 2)}
                      </ScrollableRegion>
                    )}
                  </div>
                )}
              </div>

              <div className="space-y-2">
                <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Installed Plugins ({plugins.length})
                </h3>
                {plugins.length === 0 ? (
                  <p className="text-xs text-ink-muted">No user plugins installed.</p>
                ) : (
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                    {plugins.map((pl) => {
                      const disabled = Boolean(pl.disabled) || pl.enabled === false;
                      return (
                        <div
                          key={pl.name}
                          className="rounded-2xl bg-stratum-base border border-hairline p-4 flex items-start justify-between gap-3"
                        >
                          <div className="min-w-0">
                            <div className="flex items-center gap-2 flex-wrap">
                              <span className="text-sm font-semibold text-ink-primary truncate">
                                {pl.display_name || pl.name}
                              </span>
                              {pl.version && (
                                <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-muted">
                                  v{pl.version}
                                </span>
                              )}
                            </div>
                            {pl.description && (
                              <p className="text-xs text-ink-secondary line-clamp-2 mt-0.5">
                                {pl.description}
                              </p>
                            )}
                          </div>
                          <div className="flex items-center gap-1 shrink-0">
                            <button
                              type="button"
                              onClick={() =>
                                void runAction(
                                  () =>
                                    disabled
                                      ? client.enablePlugin(pl.name)
                                      : client.disablePlugin(pl.name),
                                  `${disabled ? 'Enabled' : 'Disabled'} ${pl.name}`
                                )
                              }
                              className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-primary"
                            >
                              {disabled ? 'Enable' : 'Disable'}
                            </button>
                            <IconButton
                              size="sm"
                              label={`Uninstall plugin ${pl.name}`}
                              onClick={() =>
                                confirm({
                                  title: 'Uninstall Plugin',
                                  message: `Uninstall plugin "${pl.name}"?`,
                                  confirmLabel: 'Uninstall',
                                  destructive: true,
                                  onConfirm: () => {
                                    void runAction(
                                      () => client.uninstallPlugin(pl.name),
                                      `Uninstalled ${pl.name}`
                                    );
                                  },
                                })
                              }
                              className="w-7 h-7 rounded-full text-ink-muted hover:text-signal-crimson"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </IconButton>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>

              {discover.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                    Discover Marketplace ({discover.length})
                  </h3>
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                    {discover.map((d) => (
                      <div
                        key={d.install_target}
                        className="rounded-2xl bg-stratum-base border border-hairline p-4 flex items-start justify-between gap-3"
                      >
                        <div className="min-w-0">
                          <div className="text-sm font-semibold text-ink-primary truncate">
                            {d.display_name}
                          </div>
                          <div className="text-[10.5px] font-mono text-ink-muted">{d.marketplace}</div>
                          <p className="text-xs text-ink-secondary line-clamp-2 mt-1">{d.description}</p>
                        </div>
                        <button
                          type="button"
                          disabled={d.installed}
                          onClick={() =>
                            void runAction(
                              () => client.installPlugin(d.install_target),
                              `Installed ${d.display_name}`
                            )
                          }
                          className="shrink-0 h-8 px-3 rounded-full bg-signal-cyan-dim text-signal-cyan text-xs font-mono disabled:opacity-45"
                        >
                          {d.installed ? 'Installed' : 'Install'}
                        </button>
                      </div>
                    ))}
                  </div>
                </div>
              )}

              {builtins.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-xs font-mono uppercase tracking-wider text-ink-muted">
                    Built-In Plugins ({builtins.length})
                  </h3>
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                    {builtins.map((b) => (
                      <div
                        key={b.name}
                        className="rounded-xl bg-stratum-base border border-hairline px-3.5 py-2.5 space-y-0.5"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-mono font-semibold text-ink-primary truncate">
                            {b.display_name || b.name}
                          </span>
                          {b.version && (
                            <span className="text-[10px] font-mono text-ink-muted shrink-0">
                              v{b.version}
                            </span>
                          )}
                        </div>
                        {b.description && (
                          <p className="text-xs text-ink-muted line-clamp-2">{b.description}</p>
                        )}
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}

          {/* ── SKILLS & RULES ────────────────────────────────────────── */}
          {tab === 'skills-rules' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'skills-rules')}
              aria-labelledby={getTabId(tabIdPrefix, 'skills-rules')}
              className="grid grid-cols-1 lg:grid-cols-2 gap-5"
            >
              {/* Skills */}
              <div className="space-y-3">
                <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Skills ({skills.length})
                </h3>
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const cleanSlug = newSkillSlug.trim();
                    if (!SLUG_RE.test(cleanSlug)) {
                      setToast(`Error: ${VALIDATION_MESSAGES.skillSlug}`);
                      return;
                    }
                    if (!newSkillBody.trim()) return;
                    void runAction(async () => {
                      await client.upsertSkill({
                        slug: cleanSlug,
                        description: newSkillDesc.trim(),
                        content: newSkillBody,
                      });
                      setEditingSkillSlug(null);
                      setNewSkillSlug('');
                      setNewSkillDesc('');
                      setNewSkillBody('');
                    }, `Saved skill "${cleanSlug}"`);
                  }}
                  className="rounded-2xl bg-stratum-base border border-hairline p-3.5 space-y-2"
                >
                  <div className="flex items-center justify-between text-[11px] font-mono text-ink-muted">
                    <span>
                      {editingSkillSlug ? `Editing skill: ${editingSkillSlug}` : 'Create new skill'}
                    </span>
                    {editingSkillSlug && (
                      <button
                        type="button"
                        onClick={() => {
                          setEditingSkillSlug(null);
                          setNewSkillSlug('');
                          setNewSkillDesc('');
                          setNewSkillBody('');
                        }}
                        className="text-signal-cyan hover:underline"
                      >
                        Cancel edit
                      </button>
                    )}
                  </div>
                  <div className="grid grid-cols-2 gap-2">
                    <FormField label="Skill slug" required hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          required
                          readOnly={Boolean(editingSkillSlug)}
                          disabled={Boolean(editingSkillSlug)}
                          value={newSkillSlug}
                          onChange={(e) => setNewSkillSlug(e.target.value)}
                          placeholder="skill-slug"
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary disabled:opacity-60"
                        />
                      )}
                    </FormField>
                    <FormField label="Skill short description" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          value={newSkillDesc}
                          onChange={(e) => setNewSkillDesc(e.target.value)}
                          placeholder="Short description"
                          className="h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 text-xs text-ink-primary"
                        />
                      )}
                    </FormField>
                  </div>
                  <FormField label="Skill Markdown instructions" required hideLabel>
                    {(field) => (
                      <textarea
                        {...field}
                        rows={4}
                        required
                        value={newSkillBody}
                        onChange={(e) => setNewSkillBody(e.target.value)}
                        placeholder="# Skill Markdown instructions…"
                        className="w-full rounded-[8px] bg-stratum-well border border-hairline p-2.5 font-mono text-xs text-ink-primary"
                      />
                    )}
                  </FormField>
                  <button
                    type="submit"
                    className="h-8 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                  >
                    {editingSkillSlug ? 'Update Skill' : 'Save Skill'}
                  </button>
                </form>

                <div className="space-y-2">
                  {skills.map((s) => (
                    <div
                      key={`${s.source || ''}-${s.slug}`}
                      className="rounded-xl bg-stratum-base border border-hairline px-3.5 py-2.5 flex items-start justify-between gap-2"
                    >
                      <div className="min-w-0">
                        <div className="flex items-center gap-1.5 flex-wrap">
                          <span className="text-xs font-mono font-semibold text-ink-primary">
                            {s.name || s.slug}
                          </span>
                          {s.name && s.name !== s.slug && (
                            <span className="text-[10.5px] font-mono text-ink-muted">({s.slug})</span>
                          )}
                          {s.source && (
                            <span className="px-1.5 py-0.2 rounded bg-stratum-raised text-[10px] font-mono uppercase text-ink-muted">
                              {s.source}
                            </span>
                          )}
                        </div>
                        {s.description && (
                          <div className="text-xs text-ink-secondary mt-0.5">{s.description}</div>
                        )}
                      </div>
                      {s.editable !== false && (
                        <div className="flex items-center gap-1 shrink-0">
                          <IconButton
                            size="compact"
                            onClick={() => {
                              setEditingSkillSlug(s.slug);
                              setNewSkillSlug(s.slug);
                              setNewSkillDesc(s.description || '');
                              setNewSkillBody(s.content || '');
                            }}
                            label={`Edit skill ${s.slug}`}
                            tooltip="Edit skill"
                            className="rounded-md text-ink-secondary hover:text-signal-cyan hover:bg-stratum-raised"
                          >
                            <Edit3 className="w-3.5 h-3.5" />
                          </IconButton>
                          <IconButton
                            size="compact"
                            onClick={() =>
                              confirm({
                                title: 'Delete Skill',
                                message: `Permanently delete skill "${s.slug}"?`,
                                confirmLabel: 'Delete',
                                destructive: true,
                                onConfirm: () => {
                                  void runAction(
                                    () => client.deleteSkill(s.slug),
                                    `Deleted skill ${s.slug}`
                                  );
                                },
                              })
                            }
                            label={`Delete skill ${s.slug}`}
                            tooltip="Delete skill"
                            className="rounded-md text-ink-muted hover:text-signal-crimson hover:bg-stratum-raised"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </IconButton>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              </div>

              {/* Rules */}
              <div className="space-y-3">
                <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Rules ({rules.length})
                </h3>
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const cleanSlug = newRuleSlug.trim();
                    if (!SLUG_RE.test(cleanSlug)) {
                      setToast(`Error: ${VALIDATION_MESSAGES.ruleSlug}`);
                      return;
                    }
                    if (!newRuleBody.trim()) return;
                    void runAction(async () => {
                      await client.upsertRule({ slug: cleanSlug, content: newRuleBody });
                      setEditingRuleSlug(null);
                      setNewRuleSlug('');
                      setNewRuleBody('');
                    }, `Saved rule "${cleanSlug}"`);
                  }}
                  className="rounded-2xl bg-stratum-base border border-hairline p-3.5 space-y-2"
                >
                  <div className="flex items-center justify-between text-[11px] font-mono text-ink-muted">
                    <span>
                      {editingRuleSlug ? `Editing rule: ${editingRuleSlug}` : 'Create new rule'}
                    </span>
                    {editingRuleSlug && (
                      <button
                        type="button"
                        onClick={() => {
                          setEditingRuleSlug(null);
                          setNewRuleSlug('');
                          setNewRuleBody('');
                        }}
                        className="text-signal-cyan hover:underline"
                      >
                        Cancel edit
                      </button>
                    )}
                  </div>
                  <FormField label="Rule slug" required hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        required
                        readOnly={Boolean(editingRuleSlug)}
                        disabled={Boolean(editingRuleSlug)}
                        value={newRuleSlug}
                        onChange={(e) => setNewRuleSlug(e.target.value)}
                        placeholder="rule-slug"
                        className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary disabled:opacity-60"
                      />
                    )}
                  </FormField>
                  <FormField label="Rule Markdown instructions" required hideLabel>
                    {(field) => (
                      <textarea
                        {...field}
                        rows={4}
                        required
                        value={newRuleBody}
                        onChange={(e) => setNewRuleBody(e.target.value)}
                        placeholder="# Always-on rule Markdown…"
                        className="w-full rounded-[8px] bg-stratum-well border border-hairline p-2.5 font-mono text-xs text-ink-primary"
                      />
                    )}
                  </FormField>
                  <button
                    type="submit"
                    className="h-8 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                  >
                    {editingRuleSlug ? 'Update Rule' : 'Save Rule'}
                  </button>
                </form>

                <div className="space-y-2">
                  {rules.map((r) => {
                    const ruleScope = r.scope || r.source || '';
                    const isGlobalGemini = r.slug === 'gemini-global';
                    return (
                      <div
                        key={`${ruleScope}-${r.slug}`}
                        className="rounded-xl bg-stratum-base border border-hairline px-3.5 py-2.5 flex items-start justify-between gap-2"
                      >
                        <div className="min-w-0">
                          <div className="flex items-center gap-1.5 flex-wrap">
                            <span className="text-xs font-mono font-semibold text-ink-primary">
                              {r.filename || r.name || r.slug}
                            </span>
                            {ruleScope && (
                              <span className="px-1.5 py-0.2 rounded bg-stratum-raised text-[10px] font-mono uppercase text-ink-muted">
                                {ruleScope}
                              </span>
                            )}
                          </div>
                          {r.content && (
                            <div className="text-xs text-ink-muted line-clamp-2 mt-0.5 font-mono">
                              {r.content}
                            </div>
                          )}
                        </div>
                        {r.editable !== false && (
                          <div className="flex items-center gap-1 shrink-0">
                            <IconButton
                              size="compact"
                              onClick={() => {
                                setEditingRuleSlug(r.slug);
                                setNewRuleSlug(r.slug);
                                setNewRuleBody(r.content || '');
                              }}
                              label={`Edit rule ${r.filename || r.slug}`}
                              tooltip="Edit rule"
                              className="rounded-md text-ink-secondary hover:text-signal-cyan hover:bg-stratum-raised"
                            >
                              <Edit3 className="w-3.5 h-3.5" />
                            </IconButton>
                            {!isGlobalGemini && (
                              <IconButton
                                size="compact"
                                onClick={() =>
                                  confirm({
                                    title: 'Delete Rule',
                                    message: `Permanently delete rule "${r.filename || r.slug}"?`,
                                    confirmLabel: 'Delete',
                                    destructive: true,
                                    onConfirm: () => {
                                      void runAction(
                                        () => client.deleteRule(r.slug),
                                        `Deleted rule ${r.slug}`
                                      );
                                    },
                                  })
                                }
                                label={`Delete rule ${r.filename || r.slug}`}
                                tooltip="Delete rule"
                                className="rounded-md text-ink-muted hover:text-signal-crimson hover:bg-stratum-raised"
                              >
                                <Trash2 className="w-3.5 h-3.5" />
                              </IconButton>
                            )}
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </div>
            </div>
          )}

          {/* ── HOOKS & PROJECTS ──────────────────────────────────────── */}
          {tab === 'hooks-projects' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'hooks-projects')}
              aria-labelledby={getTabId(tabIdPrefix, 'hooks-projects')}
              className="grid grid-cols-1 lg:grid-cols-2 gap-5"
            >
              <div className="space-y-2.5">
                <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Registered Hooks ({hooks.length})
                </h3>
                {hooks.length === 0 ? (
                  <p className="text-xs text-ink-muted">No hooks configured.</p>
                ) : (
                  hooks.map((h, i) => (
                    <div
                      key={`${h.event}-${i}`}
                      className="rounded-xl bg-stratum-base border border-hairline p-3 space-y-1 text-xs font-mono"
                    >
                      <div className="flex items-center justify-between">
                        <span className="text-signal-cyan">{h.event}</span>
                        <span className="text-ink-muted">{h.matcher}</span>
                      </div>
                      <div className="text-ink-secondary break-all">
                        {h.command || `(${h.type})`}
                      </div>
                    </div>
                  ))
                )}
              </div>

              <div className="space-y-2.5">
                <h3 className="text-xs font-mono uppercase tracking-wider text-ink-secondary">
                  Projects ({projects.length})
                </h3>
                {projects.length === 0 ? (
                  <p className="text-xs text-ink-muted">No registered projects found.</p>
                ) : (
                  projects.map((p) => (
                    <div
                      key={p.path}
                      className="rounded-xl bg-stratum-base border border-hairline p-3 flex items-center justify-between gap-2"
                    >
                      <div className="min-w-0 flex items-center gap-2.5">
                        <FolderGit2 className="w-4 h-4 text-signal-cyan shrink-0" />
                        <div className="min-w-0">
                          <div className="text-xs font-semibold text-ink-primary truncate">
                            {p.name}
                          </div>
                          <div className="text-[11px] font-mono text-ink-muted truncate">
                            {p.path}
                          </div>
                        </div>
                      </div>
                      {onStartChatInProject && (
                        <button
                          type="button"
                          onClick={() => onStartChatInProject(p.path)}
                          className="shrink-0 h-8 px-2.5 rounded-full bg-signal-cyan-dim text-signal-cyan text-[11px] font-mono inline-flex items-center gap-1"
                        >
                          <MessageSquare className="w-3 h-3" /> Chat
                        </button>
                      )}
                    </div>
                  ))
                )}
              </div>
            </div>
          )}

          {/* ── PERMISSION RULES ──────────────────────────────────────── */}
          {tab === 'permissions' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'permissions')}
              aria-labelledby={getTabId(tabIdPrefix, 'permissions')}
              className="space-y-3"
            >
              <div>
                <h3 className="text-sm font-semibold text-ink-primary">
                  Workspace Auto-Allow Permission Rules ({permRules.length})
                </h3>
                <p className="text-xs text-ink-secondary">
                  Rules created via &ldquo;Always allow in project&rdquo; can be revoked here at any time.
                </p>
              </div>
              {loading && permRules.length === 0 ? (
                <div className="py-8 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : permRules.length === 0 ? (
                <div className="rounded-2xl bg-stratum-base border border-hairline p-8 text-center text-xs text-ink-muted">
                  No workspace auto-allow rules currently active.
                </div>
              ) : (
                <div className="space-y-2">
                  {permRules.map((rule) => (
                    <div
                      key={rule.rule_id}
                      className="rounded-xl bg-stratum-base border border-hairline p-3.5 flex items-center justify-between gap-3"
                    >
                      <div className="min-w-0 space-y-0.5 font-mono text-xs">
                        <div className="text-ink-primary">
                          <span className="text-signal-amber">{rule.tool_kind}</span>
                          {rule.command_prefix && (
                            <span className="ml-2 text-signal-cyan">{rule.command_prefix}</span>
                          )}
                        </div>
                        <div className="text-[11px] text-ink-muted truncate">
                          {rule.workspace_root}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() =>
                          void runAction(
                            () => client.revokePermissionRule(rule.rule_id),
                            'Revoked permission rule'
                          )
                        }
                        className="h-8 px-3 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-xs font-mono shrink-0"
                      >
                        Revoke
                      </button>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {confirmDialog}
    </div>
  );
}
