import type { EnergyCategory, EnergyIcon } from "@/lib/api";

// The Energie line icons (design docs/design/energy/mock.js): 24 x 24, stroke = currentColor, always decorative (the name
// is the button's own text or aria-label). Paths are the design's; one grammar with components/ui/Icons.tsx.
const PATHS: Record<EnergyCategory | EnergyIcon | "plus" | "check" | "chevL" | "chevR", string> = {
  VISIT: "M12 8a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM3.5 19c.5-3.5 2.7-5.5 5.5-5.5s5 2 5.5 5.5M19.4 9a2.4 2.4 0 1 1-4.8 0 2.4 2.4 0 0 1 4.8 0zM16.2 13.7c2.5.1 4 1.9 4.4 5.3",
  GROCERIES: "M5 8.5h14l-1.2 11.5H6.2zM9 11V7.5a3 3 0 0 1 6 0V11",
  THERAPY: "M12 19.5s-7-4.3-7-9.6A3.9 3.9 0 0 1 12 7.6a3.9 3.9 0 0 1 7 2.3c0 5.3-7 9.6-7 9.6z",
  NAP: "M12.5 5.5a7 7 0 1 0 6.5 9.5 5.6 5.6 0 0 1-6.5-9.5zM16 3h4l-4 4.5h4",
  REST: "M5.5 11V8.5a3 3 0 0 1 3-3h7a3 3 0 0 1 3 3V11M3 12.5a2 2 0 0 1 4 0V14h10v-1.5a2 2 0 0 1 4 0V18H3zM5.5 18v2M18.5 18v2",
  SCREEN: "M5 4.5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM9 20h6M12 16.5V20",
  WALK: "M8 3.5c1.6 0 2.4 2 2.4 4.4S9.5 11.8 8 11.8 5.6 10.4 5.6 8 6.4 3.5 8 3.5zM6 14.2h4v1.8a2 2 0 0 1-4 0zM16 7.5c1.6 0 2.4 2 2.4 4.4s-.9 3.9-2.4 3.9-2.4-1.4-2.4-3.8.8-4.5 2.4-4.5zM14 18.2h4v.3a2 2 0 0 1-4 0z",
  HOUSE: "M4 11l8-6.5 8 6.5M6 9.5V20h12V9.5M10 20v-5h4v5",
  CAR: "M3.5 16v-3.5l2-5h13l2 5V16zM3.5 12.5h17M9.3 16.5a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0zM18.3 16.5a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0z",
  PEOPLE: "M14.6 7.5a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0zM7.5 9.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM20.5 9.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM7.5 19c.4-3.4 2.2-5.2 4.5-5.2s4.1 1.8 4.5 5.2M2.5 18c.3-2.3 1.4-3.6 3-3.8M21.5 18c-.3-2.3-1.4-3.6-3-3.8",
  PHONE: "M9.2 2.5h5.6a2.2 2.2 0 0 1 2.2 2.2v14.6a2.2 2.2 0 0 1-2.2 2.2H9.2A2.2 2.2 0 0 1 7 19.300V4.700a2.2 2.2 0 0 1 2.200-2.200zM11 18.5h2",
  BOOK: "M4 5.5c2.7-1 5.3-1 8 1 2.7-2 5.3-2 8-1V19c-2.7-1-5.3-1-8 1-2.7-2-5.3-2-8-1zM12 6.5V20",
  MUSIC: "M9 18V6l10-2v12M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 16a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
  PLANT: "M12 21v-9M12 12C12 7.5 9 5 4.5 5 4.5 9.5 7.5 12 12 12zM12 14.5c0-4 2.5-6.500 7-6.500 0 4-2.500 6.500-7 6.500z",
  FOOD: "M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M17 21V3c-2 1.5-3 4-3 7v3h3",
  SPORT: "M20.500 12a8.500 8.500 0 1 1-17 0 8.500 8.500 0 0 1 17 0zM12 3.500v17M3.500 12h17M6 6.200c2.700 2.300 2.700 9.300 0 11.600M18 6.200c-2.700 2.300-2.700 9.300 0 11.600",
  CALENDAR: "M5.500 5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM3.500 10h17M8 3v4M16 3v4",
  STAR: "M12 3.500l2.600 5.300 5.900.9-4.300 4.100 1 5.800L12 16.900l-5.200 2.700 1-5.800L3.500 9.700l5.900-.9z",
  plus: "M12 5v14M5 12h14",
  check: "M5 12.5l4.5 4.500L19 7",
  chevL: "M15 5l-7 7 7 7",
  chevR: "M9 5l7 7-7 7",
};

/** The drawn question mark of a question's dot and row (ADR 0034 section 20; design section 2): a hook and a point, no glyph. */
const QUESTION_MARK = "M9.2 9.4a2.9 2.9 0 1 1 4.3 2.5c-1 .5-1.5 1.1-1.5 2.1M12 17.4v.1";

/**
 * A question's sign (design `2026-12-27-energie-events.md` section 2): a circle with a broken ring of eight dashes (the sign for "not
 * filled in yet", as the add tile) and a drawn question mark, `currentColor` on `surface`. It scales with its box.
 */
export function QuestionSign({ className }: { className?: string }) {
  // 8 dashes round a circle of radius 10.5: one period is 2 pi r / 8, the dash a little over half of it
  const period = (2 * Math.PI * 10.5) / 8;
  return (
    <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true" focusable="false">
      <circle cx="12" cy="12" r="10.5" fill="var(--surface)" strokeDasharray={`${(period * 0.55).toFixed(2)} ${(period * 0.45).toFixed(2)}`} />
      <path d={QUESTION_MARK} strokeWidth="2.25" />
    </svg>
  );
}

/** One Energie icon. `name` is a fixed category, an own-category picture, or one of `plus`, `check`, `chevL`. */
export function EnergyIcon({ name, className }: { name: EnergyCategory | EnergyIcon | "plus" | "check" | "chevL" | "chevR"; className?: string }) {
  return (
    <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <path d={PATHS[name]} />
    </svg>
  );
}
