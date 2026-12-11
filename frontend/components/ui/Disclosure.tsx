import type { ReactNode } from "react";

const TONE_CLASS = { link: "ui-more", row: "ui-row-d", explain: "ui-explain" } as const;

/**
 * A native <details> with a visible caret and a summary >= 44 px. `row` = an ink summary inside a list.
 * `explain` = a "What is this?" explainer (system.md 4.11): an inline accent summary that can sit next to a heading or
 * a value, opening to at most three short sentences at reading measure. Use `common.explain` as the summary.
 */
export function Disclosure({
  summary,
  children,
  tone = "link",
  defaultOpen = false,
  className = "",
  summaryDescribedBy,
}: {
  summary: ReactNode;
  children: ReactNode;
  tone?: keyof typeof TONE_CLASS;
  defaultOpen?: boolean;
  className?: string;
  /** The id of a heading that tells two identical summaries apart ("What is this?" twice on one page). */
  summaryDescribedBy?: string;
}) {
  return (
    <details className={`${TONE_CLASS[tone]} ${className}`.trim()} open={defaultOpen || undefined}>
      <summary aria-describedby={summaryDescribedBy}>{summary}</summary>
      {tone === "explain" ? <div className="ui-explain-body">{children}</div> : children}
    </details>
  );
}
