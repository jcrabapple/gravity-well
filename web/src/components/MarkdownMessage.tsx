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
import rehypeKatex from 'rehype-katex';
import remarkGfm from 'remark-gfm';
import remarkMath from 'remark-math';
import katex from 'katex';
import 'katex/dist/katex.min.css';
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

function KatexMathBlock({
  code,
  isStreaming,
}: {
  code: string;
  isStreaming?: boolean;
}) {
  const [showSource, setShowSource] = useState(false);
  const [copied, setCopied] = useState(false);

  const renderedHtml = useMemo(() => {
    if (isStreaming || !code.trim()) return null;
    try {
      return katex.renderToString(code, {
        displayMode: true,
        throwOnError: false,
        strict: false,
      });
    } catch {
      return null;
    }
  }, [code, isStreaming]);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // ignore clipboard denial
    }
  }

  const displayingSource = isStreaming || showSource || !renderedHtml;

  return (
    <div className="my-2.5 rounded-[10px] bg-stratum-well border border-hairline overflow-hidden">
      <div className="flex items-center justify-between gap-2 px-3 py-1.5 bg-stratum-base border-b border-hairline">
        <span className="text-[10.5px] font-mono uppercase tracking-wider text-signal-cyan">
          math
          {isStreaming && <span className="text-ink-muted ml-1.5">· streaming</span>}
        </span>
        <div className="flex items-center gap-2.5">
          {!isStreaming && renderedHtml && (
            <button
              type="button"
              onClick={() => setShowSource((v) => !v)}
              className="inline-flex items-center gap-1 text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
            >
              {showSource ? (
                <>
                  <Eye className="w-3 h-3" /> Rendered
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
        <pre className="p-3 font-mono text-[12.5px] leading-[18px] text-ink-primary m-0 overflow-x-auto">
          <code>{code}</code>
        </pre>
      ) : (
        <div
          className="p-3 overflow-x-auto text-center text-ink-primary"
          dangerouslySetInnerHTML={{ __html: renderedHtml }}
        />
      )}
    </div>
  );
}

/**
 * Normalizes LaTeX `\[ ... \]` and `\( ... \)` delimiters to `$$ ... $$` and `$ ... $`
 * outside fenced code blocks and inline code spans, and escapes standalone currency tokens
 * like `$10` or `$99.99` so remark-math doesn't misparse prose prices as inline math.
 */
export function normalizeLatexDelimiters(markdown: string): string {
  if (
    !markdown.includes('\\[') &&
    !markdown.includes('\\(') &&
    !markdown.includes('$')
  ) {
    return markdown;
  }
  const lines = markdown.replace(/\r\n/g, '\n').split('\n');
  const out: string[] = [];
  let inFence: string | null = null;

  for (const line of lines) {
    const trimmed = line.trimStart();
    if (!inFence && (trimmed.startsWith('```') || trimmed.startsWith('~~~'))) {
      inFence = trimmed.slice(0, 3);
      out.push(line);
      continue;
    }
    if (inFence && trimmed.startsWith(inFence)) {
      inFence = null;
      out.push(line);
      continue;
    }
    if (inFence) {
      out.push(line);
      continue;
    }
    // Split on inline code spans (`...`) to avoid rewriting LaTeX inside backticks
    const parts = line.split(/(`+[^`]*`+)/g);
    const rewritten = parts
      .map((part, idx) => {
        if (idx % 2 === 1) return part;
        return part
          .replace(/\\\[/g, () => '$$')
          .replace(/\\\]/g, () => '$$')
          .replace(/\\\((.+?)\\\)/g, (_m, expr: string) => `$${expr}$`)
          // Escape standalone currency like "$10", "$99.99", "$1,000" followed by space/punctuation/end
          .replace(
            /(^|[\s([{"'])\$(\d[\d,.]*(?:[kKmMbB])?)(?=$|[\s.,;:!?)\]}"'])/g,
            (_m, prefix: string, num: string) => `${prefix}\\$${num}`,
          );
      })
      .join('');
    out.push(rewritten);
  }
  return out.join('\n');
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
    const lowerLang = lang?.toLowerCase();
    if (lowerLang === 'math' || lowerLang === 'latex' || lowerLang === 'tex') {
      return (
        <KatexMathBlock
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

const REMARK_PLUGINS = [remarkGfm, remarkMath];
const REHYPE_PLUGINS = [[rehypeKatex, { strict: false, throwOnError: false }]] as const;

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
  const normalizedContent = useMemo(() => normalizeLatexDelimiters(content), [content]);
  const fenceCount = (normalizedContent.match(/^```/gm) || []).length;
  const hasUnclosedFence = streaming && fenceCount % 2 === 1;
  const fenceContext = useMemo<StreamingFenceState>(
    () => ({ hasUnclosedFence, contentLength: normalizedContent.length }),
    [hasUnclosedFence, normalizedContent.length],
  );

  return (
    <div className="gw-prose">
      <StreamingFenceContext.Provider value={fenceContext}>
        <ReactMarkdown
          remarkPlugins={REMARK_PLUGINS}
          rehypePlugins={REHYPE_PLUGINS as never}
          components={MARKDOWN_COMPONENTS}
        >
          {normalizedContent}
        </ReactMarkdown>
      </StreamingFenceContext.Provider>
    </div>
  );
});
