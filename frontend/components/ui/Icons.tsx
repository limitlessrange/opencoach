import type { ReactNode } from "react";

/** Our own line icons (design v2 mock `final/*.html`), 24 × 24, stroke = currentColor, always decorative. */
function Icon({ children, width = 1.75, className }: { children: ReactNode; width?: number; className?: string }) {
  return (
    <svg
      className={className}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={width}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      {children}
    </svg>
  );
}

/** The cairn (design v3 §6, `docs/design/v3/final/cairn.svg`): three flat stones, balanced, bottom widest. Static: it
 * never encodes state (no widths, tilt, colour per stone or animation). */
const CAIRN = (
  <>
    <path d="M3.5 20.25C2.2 20.25 2 17.95 3.2 16.75 4.6 15.45 8.6 15.15 12.5 15.25 16.6 15.35 20.2 15.75 21.2 17.15 22 18.35 21.4 20.25 20 20.25Z" />
    <path d="M6 14.35C4.7 14.35 4.5 12.35 5.5 11.35 6.6 10.25 9 9.95 11.2 10.05 13.6 10.15 15.9 10.55 16.4 11.75 16.9 13.15 16.3 14.35 15.1 14.35Z" />
    <path d="M9.6 9.15C8.5 9.15 8.4 7.75 9.3 6.95 10.4 6.05 12.6 5.65 14.6 5.85 16.3 6.05 17.5 6.65 17.4 7.75 17.3 8.75 16.6 9.15 15.6 9.15Z" />
  </>
);

/** The cairn mark: filled (sidebar brand, Vandaag selected) or a 1.6 px outline (Vandaag not selected). */
export function CairnIcon({ filled = true }: { filled?: boolean }) {
  return filled ? (
    <svg className="cairn" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false" data-filled="">
      {CAIRN}
    </svg>
  ) : (
    <svg className="cairn" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={1.6} strokeLinejoin="round" aria-hidden="true" focusable="false">
      {CAIRN}
    </svg>
  );
}

/** The two master paths of docs/design/brand/opencoach-mark.svg, verbatim: the ring and the arrow tip. One place for the
 * sidebar mark (BrandIcon) and the big login mark (components/auth/AuthBrand). */
export const MARK_RING = "M64 2L40 26A26 26 0 1 0 74.85 57.65L97.65 34.85A50 50 0 1 1 64 2Z";
export const MARK_TIP = "M78.02 0H100V20.48L76 44.48V21H57.02Z";

/** The OpenCoach mark (docs/design/brand/opencoach-mark.svg, 100 grid): an open C ring with a forward-cut arrow
 * terminal in its opening. Filled with currentColor; the brand rows colour it `--accent-text` (volt on dark, olive on
 * light, never the volt fill on light). Decorative: the text "OpenCoach" beside it is the name. */
export const BrandIcon = () => (
  <svg className="oc-mark" viewBox="0 0 100 100" fill="currentColor" aria-hidden="true" focusable="false">
    <path d={MARK_RING} />
    <path d={MARK_TIP} />
  </svg>
);

export const DaysIcon = () => (
  <Icon>
    <path d="M4 19V5M4 19h16" />
    <path d="M7 15l4-4 3 2 5-6" />
  </Icon>
);

/** ADR 0034 / design E7 §8: the Energie tab, a dipping line that ends in a dot. A line has nothing to fill: selected = a heavier stroke. */
export const EnergyIcon = ({ current = false }: { current?: boolean }) => (
  <Icon width={current ? 2.25 : 1.75}>
    <path d="M3 7c3 0 4.5 10 8.5 10S16 9 18 9" />
    <circle cx="20.5" cy="9" r="1.6" />
  </Icon>
);

/** D33: the Week tab, a calendar outline. */
export const WeekIcon = ({ className }: { className?: string } = {}) => (
  <Icon className={className}>
    <rect x="4" y="5.5" width="16" height="14.5" rx="2" />
    <path d="M4 10h16M8.5 3.5v4M15.5 3.5v4" />
  </Icon>
);

/** ADR 0028: the Coach tab, a speech bubble outline. */
export const CoachIcon = ({ className }: { className?: string } = {}) => (
  <Icon className={className}>
    <path d="M5 5.5h14a1.5 1.5 0 0 1 1.5 1.5v8.5A1.5 1.5 0 0 1 19 17h-7l-4.5 3.5V17H5a1.5 1.5 0 0 1-1.5-1.5V7A1.5 1.5 0 0 1 5 5.5Z" />
    <path d="M8 10h8M8 13h5" />
  </Icon>
);

/** ADR 0028: the Eten tab, fork and knife. */
export const FoodIcon = () => (
  <Icon>
    <path d="M7 3.5v6.5M4.5 3.5V9a2.5 2.5 0 0 0 5 0V3.5M7 10v10.5" />
    <path d="M17.5 20.5V3.5c-2.2 1.2-3.5 3.8-3.5 6.5 0 1.6 1.2 2.5 3.5 2.5" />
  </Icon>
);

export const WorkoutsIcon = () => (
  <Icon>
    <path d="M3 12h4l2.2-5 4.6 10 2.2-5H21" />
  </Icon>
);

/** A planned sport session (the app's Sport glyph): a ball, a circle with a cross and two seams. */
export const SportIcon = () => (
  <Icon>
    <circle cx="12" cy="12" r="9" />
    <path d="M3 12h18M12 3v18M5.6 5.6c3 2.6 3 10.2 0 12.8M18.4 5.6c-3 2.6-3 10.2 0 12.8" />
  </Icon>
);

export const WhatWorksIcon = () => (
  <Icon>
    <circle cx="6.5" cy="7.5" r="2.75" />
    <circle cx="17.5" cy="16.5" r="2.75" />
    <path d="M8.6 9.4l6.8 5.2M14 5h5v5" />
  </Icon>
);

export const JournalIcon = () => (
  <Icon>
    <path d="M6 3.5h11a1.5 1.5 0 0 1 1.5 1.5v15.5H7.5A1.5 1.5 0 0 1 6 19z" />
    <path d="M6 17h12.5M10 7.5h5M10 11h3" />
  </Icon>
);

export const PlusIcon = () => (
  <Icon width={2}>
    <path d="M12 5v14M5 12h14" />
  </Icon>
);

export const SettingsIcon = () => (
  <Icon>
    <path d="M4 7h9M17 7h3M4 17h3M11 17h9" />
    <circle cx="15" cy="7" r="2" />
    <circle cx="9" cy="17" r="2" />
  </Icon>
);

/** The body glyph that leads a body reason (§7: body uses its own glyph, never a metric mark). */
export const BodyGlyph = () => (
  <Icon width={2} className="bodyglyph">
    <circle cx="12" cy="4.6" r="2.2" />
    <path d="M7 9h10M12 9v6.2M12 15.2l-2.8 5.6M12 15.2l2.8 5.6M8 9l-1 5.5M16 9l1 5.5" />
  </Icon>
);
