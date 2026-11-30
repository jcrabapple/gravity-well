import { useState, type ReactNode } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Check, Copy, WrapText } from 'lucide-react';

interface MarkdownMessageProps {
  content: string;
  streaming?: boolean;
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
              return (
                <CodeBlock
                  language={match?.[1]}
                  code={text.replace(/\n$/, '')}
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
