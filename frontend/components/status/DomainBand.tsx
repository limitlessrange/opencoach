import type { ReactNode } from "react";

/**
 * V5-2 §15.6 "Empty Eten / Gewicht pages": the domain page's header band (docs/design/v5/system.md §5: full-bleed, `<m>-tint`):
 * the eyebrow (the domain's drawn shape + its word, in `<m>`), the lede that says what is missing (ink, the page's h1) and, when
 * the page can act, ONE Primary under it. No illustration, no tinted box inside the band.
 */
export function DomainBand({
  domain,
  word,
  lede,
  asP = false,
  bare = false,
  className = "",
  children,
}: {
  domain: "food" | "weight";
  word: string;
  lede: ReactNode;
  /** The lede is a paragraph where the page's h1 sits elsewhere (Gewicht's large title). */
  asP?: boolean;
  /** No eyebrow: the page's large title already says the word (Gewicht). */
  bare?: boolean;
  className?: string;
  children?: ReactNode;
}) {
  const Lede = asP ? "p" : "h1";
  return (
    <header className={`v5-dband m-${domain} ${className}`.trim()} data-domain={domain}>
      {!bare && (
        <p className="v5-dband-eyebrow">
          <i className={`mk ${domain === "food" ? "hx" : "dn"}`} aria-hidden="true" />
          {word}
        </p>
      )}
      <Lede className="v5-dband-lede">{lede}</Lede>
      {children}
    </header>
  );
}

/**
 * The page's first card as an empty frame: the chart's axes (or the meter's empty track) with one "Nog geen ..." caption.
 * Drawn, hidden from assistive tech; the caption is the text.
 */
export function EmptyFrame({ kind, caption }: { kind: "chart" | "bar"; caption: string }) {
  return (
    <section className="v5-card v5-empty-frame" data-kind={kind} data-testid="empty-frame">
      {kind === "bar" ? (
        <div className="v5-empty-bar" aria-hidden="true" />
      ) : (
        <svg className="v5-empty-axes" viewBox="0 0 320 96" preserveAspectRatio="none" aria-hidden="true" focusable="false">
          <path d="M28 6V80H316" fill="none" stroke="currentColor" strokeWidth="1" vectorEffect="non-scaling-stroke" />
          <path d="M28 43H316" fill="none" stroke="currentColor" strokeWidth="1" strokeDasharray="3 4" vectorEffect="non-scaling-stroke" opacity="0.5" />
        </svg>
      )}
      <p className="v5-empty-cap">{caption}</p>
    </section>
  );
}
