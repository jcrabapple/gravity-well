import { useEffect, useId, useState, type ReactNode } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Check, Code2, Copy, Eye, WrapText } from 'lucide-react';

interface MarkdownMessageProps {
  content: string;
  streaming?: boolean;
}

let mermaidInitialized = false;

function MermaidDiagramBlock({
  code,
  isStreaming,
}: {
  code: string;
  isStreaming?: boolean;
}) {
  const reactId = useId().replace(/[^a-zA-Z0-9_-]/g, '');
  const [showSource, setShowSource] = useState(false);
  const [svg, setSvg] = useState<string | null>(null);
  const [renderError, setRenderError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (isStreaming || showSource || !code.trim()) return;
    let cancelled = false;
    setRenderError(null);
    (async () => {
      try {
        const mod = await import('mermaid');
        const mermaid = mod.default;
        if (!mermaidInitialized) {
          mermaid.initialize({
            startOnLoad: false,
            theme: 'dark',
            securityLevel: 'strict',
            fontFamily: 'ui-sans-serif, system-ui, sans-serif',
            themeVariables: {
              darkMode: true,
              background: '#0d1117',
              primaryColor: '#16202e',
              primaryBorderColor: '#38bdf8',
              primaryTextColor: '#e6edf3',
              lineColor: '#7d8590',
              secondaryColor: '#1a2332',
              tertiaryColor: '#111827',
            },
          });
          mermaidInitialized = true;
        }
        const renderId = `gw-mermaid-${reactId}-${Math.random().toString(36).slice(2, 7)}`;
        const result = await mermaid.render(renderId, code);
        if (!cancelled) {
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
  }, [code, isStreaming, showSource, reactId]);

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

export function MarkdownMessage({ content, streaming = false }: MarkdownMessageProps) {
  const fenceCount = (content.match(/^```/gm) || []).length;
  const hasUnclosedFence = streaming && fenceCount % 2 === 1;

  return (
    <div className="gw-prose">
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        components={{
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
          code({ className, children, ...props }) {
            const match = /language-([\w-]+)/.exec(className || '');
            const text = String(children ?? '');
            const isBlock = Boolean(match) || text.includes('\n');
            if (isBlock) {
              const lang = match?.[1];
              const cleanCode = text.replace(/\n$/, '');
              if (lang?.toLowerCase() === 'mermaid') {
                return (
                  <MermaidDiagramBlock
                    code={cleanCode}
                    isStreaming={hasUnclosedFence}
                  />
                );
              }
              return (
                <CodeBlock
                  language={lang}
                  code={cleanCode}
                  isStreaming={hasUnclosedFence}
                />
              );
            }
            return (
              <code className={className} {...props}>
                {children as ReactNode}
              </code>
            );
          },
        }}
      >
        {content}
      </ReactMarkdown>
    </div>
  );
}
