import {
  createContext,
  memo,
  useContext,
  useEffect,
  useId,
  useMemo,
  useState,
  type ComponentPropsWithoutRef,
  type ReactNode,
} from 'react';
import ReactMarkdown, { type Components, type ExtraProps } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Check, Code2, Copy, Eye, WrapText } from 'lucide-react';
import {
  getAppThemeOption,
  getCurrentDocumentTheme,
  subscribeThemeChange,
  type AppThemeId,
} from '../utils/theme';

interface MarkdownMessageProps {
  content: string;
  streaming?: boolean;
}

interface StreamingFenceState {
  hasUnclosedFence: boolean;
  contentLength: number;
}

const StreamingFenceContext = createContext<StreamingFenceState>({
  hasUnclosedFence: false,
  contentLength: 0,
});

const MAX_SVG_CACHE_ENTRIES = 64;
const mermaidSvgCache = new Map<string, string>();
let lastMermaidThemeId: AppThemeId | null = null;

function mermaidCacheKey(themeId: AppThemeId, code: string): string {
  return `${themeId}:${code}`;
}

function getCachedMermaidSvg(themeId: AppThemeId, code: string): string | null {
  const key = mermaidCacheKey(themeId, code);
  const hit = mermaidSvgCache.get(key);
  if (hit === undefined) return null;
  // Refresh LRU order
  mermaidSvgCache.delete(key);
  mermaidSvgCache.set(key, hit);
  return hit;
}

function setCachedMermaidSvg(themeId: AppThemeId, code: string, svg: string): void {
  const key = mermaidCacheKey(themeId, code);
  if (mermaidSvgCache.has(key)) {
    mermaidSvgCache.delete(key);
  } else if (mermaidSvgCache.size >= MAX_SVG_CACHE_ENTRIES) {
    const oldest = mermaidSvgCache.keys().next().value;
    if (oldest !== undefined) mermaidSvgCache.delete(oldest);
  }
  mermaidSvgCache.set(key, svg);
}

/** @internal Exposed for unit tests only. */
export function _resetMermaidCacheForTest(): void {
  mermaidSvgCache.clear();
  lastMermaidThemeId = null;
}

function MermaidDiagramBlock({
  code,
  isStreaming,
}: {
  code: string;
  isStreaming?: boolean;
}) {
  const reactId = useId().replace(/[^a-zA-Z0-9_-]/g, '');
  const [themeId, setThemeId] = useState<AppThemeId>(() => getCurrentDocumentTheme());
  const [showSource, setShowSource] = useState(false);
  const [svg, setSvg] = useState<string | null>(() => getCachedMermaidSvg(themeId, code));
  const [renderError, setRenderError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => subscribeThemeChange((next) => setThemeId(next)), []);

  useEffect(() => {
    if (isStreaming || showSource || !code.trim()) return;
    const cached = getCachedMermaidSvg(themeId, code);
    if (cached) {
      setSvg(cached);
      setRenderError(null);
      return;
    }
    let cancelled = false;
    setRenderError(null);
    (async () => {
      try {
        const mod = await import('mermaid');
        const mermaid = mod.default;
        const themeCfg = getAppThemeOption(themeId).mermaid;
        if (lastMermaidThemeId !== themeId) {
          mermaid.initialize({
            startOnLoad: false,
            theme: themeCfg.theme,
            securityLevel: 'strict',
            suppressErrorRendering: true,
            fontFamily: 'ui-sans-serif, system-ui, sans-serif',
            themeVariables: {
              darkMode: themeCfg.darkMode,
              background: themeCfg.background,
              primaryColor: themeCfg.primaryColor,
              primaryBorderColor: themeCfg.primaryBorderColor,
              primaryTextColor: themeCfg.primaryTextColor,
              lineColor: themeCfg.lineColor,
              secondaryColor: themeCfg.secondaryColor,
              tertiaryColor: themeCfg.tertiaryColor,
            },
          });
          lastMermaidThemeId = themeId;
        }
        const renderId = `gw-mermaid-${reactId}-${Math.random().toString(36).slice(2, 7)}`;
        const result = await mermaid.render(renderId, code);
        if (!cancelled) {
          setCachedMermaidSvg(themeId, code, result.svg);
          setSvg(result.svg);
          setRenderError(null);
        }
      } catch (err) {
        if (!cancelled) {
          setSvg(null);
          setRenderError(err instanceof Error ? err.message : 'Unable to render Mermaid diagram');
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [code, isStreaming, showSource, reactId, themeId]);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // ignore clipboard denial
    }
  }

  const displayingSource = isStreaming || showSource || !svg;

  return (
    <div className="my-2.5 rounded-[10px] bg-stratum-well border border-hairline overflow-hidden">
      <div className="flex items-center justify-between gap-2 px-3 py-1.5 bg-stratum-base border-b border-hairline">
        <span className="text-[10.5px] font-mono uppercase tracking-wider text-signal-cyan">
          mermaid
          {isStreaming && <span className="text-ink-muted ml-1.5">· streaming</span>}
        </span>
        <div className="flex items-center gap-2.5">
          {!isStreaming && svg && (
            <button
              type="button"
              onClick={() => setShowSource((v) => !v)}
              className="inline-flex items-center gap-1 text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
            >
              {showSource ? (
                <>
                  <Eye className="w-3 h-3" /> Diagram
                </>
              ) : (
                <>
                  <Code2 className="w-3 h-3" /> Source
                </>
              )}
            </button>
          )}
          <button
            type="button"
            onClick={() => void handleCopy()}
            className="inline-flex items-center gap-1 text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
          >
            {copied ? (
              <>
                <Check className="w-3 h-3 text-signal-emerald" /> Copied
              </>
            ) : (
              <>
                <Copy className="w-3 h-3" /> Copy
              </>
            )}
          </button>
        </div>
      </div>

      {displayingSource ? (
        <div className="p-3 space-y-2">
          {renderError && !showSource && !isStreaming && (
            <div className="text-[11px] font-mono text-signal-amber">
              Diagram preview unavailable — showing Mermaid source.
            </div>
          )}
          <pre className="font-mono text-[12.5px] leading-[18px] text-ink-primary m-0 overflow-x-auto">
            <code>{code}</code>
          </pre>
        </div>
      ) : (
        <div
          className="p-3 overflow-x-auto flex justify-center [&_svg]:max-w-full [&_svg]:h-auto"
          dangerouslySetInnerHTML={{ __html: svg }}
        />
      )}
    </div>
  );
}

function CodeBlock({
  language,
  code,
  isStreaming,
}: {
  language?: string;
  code: string;
  isStreaming?: boolean;
}) {
  const [copied, setCopied] = useState(false);
  const [wrapped, setWrapped] = useState(false);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // ignore clipboard denial
    }
  }

  return (
    <div className="my-2.5 rounded-[10px] bg-stratum-well border border-hairline overflow-hidden">
      <div className="flex items-center justify-between gap-2 px-3 py-1.5 bg-stratum-base border-b border-hairline">
        <span className="text-[10.5px] font-mono uppercase tracking-wider text-ink-muted">
          {language || 'code'}
          {isStreaming && <span className="text-signal-cyan ml-1.5">· streaming</span>}
        </span>
        <div className="flex items-center gap-2.5">
          <button
            type="button"
            onClick={() => setWrapped((v) => !v)}
            className={`inline-flex items-center gap-1 text-[11px] font-mono ${
              wrapped ? 'text-signal-cyan' : 'text-ink-secondary hover:text-ink-primary'
            }`}
          >
            <WrapText className="w-3 h-3" /> {wrapped ? 'Unwrap' : 'Wrap'}
          </button>
          <button
            type="button"
            onClick={() => void handleCopy()}
            className="inline-flex items-center gap-1 text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
          >
            {copied ? (
              <>
                <Check className="w-3 h-3 text-signal-emerald" /> Copied
              </>
            ) : (
              <>
                <Copy className="w-3 h-3" /> Copy
              </>
            )}
          </button>
        </div>
      </div>
      <pre
        className={`p-3 font-mono text-[12.5px] leading-[18px] text-ink-primary m-0 ${
          wrapped ? 'whitespace-pre-wrap break-words' : 'overflow-x-auto'
        }`}
      >
        <code>{code}</code>
      </pre>
    </div>
  );
}

function MarkdownCodeNode({
  className,
  children,
  node,
  ...props
}: ComponentPropsWithoutRef<'code'> & ExtraProps) {
  const { hasUnclosedFence, contentLength } = useContext(StreamingFenceContext);
  const match = /language-([\w-]+)/.exec(className || '');
  const text = String(children ?? '');
  const isBlock = Boolean(match) || text.includes('\n');
  if (isBlock) {
    const lang = match?.[1];
    const cleanCode = text.replace(/\n$/, '');
    const endOffset = node?.position?.end?.offset;
    const isThisBlockStreaming =
      hasUnclosedFence && (endOffset === undefined || endOffset >= contentLength);
    if (lang?.toLowerCase() === 'mermaid') {
      return (
        <MermaidDiagramBlock
          code={cleanCode}
          isStreaming={isThisBlockStreaming}
        />
      );
    }
    return (
      <CodeBlock
        language={lang}
        code={cleanCode}
        isStreaming={isThisBlockStreaming}
      />
    );
  }
  return (
    <code className={className} {...props}>
      {children as ReactNode}
    </code>
  );
}

const REMARK_PLUGINS = [remarkGfm];

const MARKDOWN_COMPONENTS: Components = {
  a({ href, children, ...props }) {
    const safeHref = href && /^(https?:|mailto:)/i.test(href) ? href : undefined;
    return (
      <a href={safeHref} target="_blank" rel="noopener noreferrer" {...props}>
        {children as ReactNode}
      </a>
    );
  },
  pre({ children }) {
    return <>{children}</>;
  },
  code: MarkdownCodeNode,
};

export const MarkdownMessage = memo(function MarkdownMessage({
  content,
  streaming = false,
}: MarkdownMessageProps) {
  const fenceCount = (content.match(/^```/gm) || []).length;
  const hasUnclosedFence = streaming && fenceCount % 2 === 1;
  const fenceContext = useMemo<StreamingFenceState>(
    () => ({ hasUnclosedFence, contentLength: content.length }),
    [hasUnclosedFence, content.length],
  );

  return (
    <div className="gw-prose">
      <StreamingFenceContext.Provider value={fenceContext}>
        <ReactMarkdown
          remarkPlugins={REMARK_PLUGINS}
          components={MARKDOWN_COMPONENTS}
        >
          {content}
        </ReactMarkdown>
      </StreamingFenceContext.Provider>
    </div>
  );
});
