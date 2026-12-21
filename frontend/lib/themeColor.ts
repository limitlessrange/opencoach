// `<meta name="theme-color">` = `bg` of the effective mode (v5 system.md §3). The server renders the metas from the `gc-display`
// cookie (app/layout.tsx `generateViewport`); when the mode changes on the page (Instellingen › Weergave) the tags already in
// the head are updated at once, so the browser chrome follows the tap without a reload. The four values are the four `--bg`
// tokens of app/globals.css (tests/look.test.ts keeps both lists equal).
import type { ColourMode } from "@/lib/api";

export const BG = { dark: "#0B0E14", light: "#F2F5F8", darkIc: "#000000", lightIc: "#EBEFF4" } as const;

const osDark = (): boolean => typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia("(prefers-color-scheme: dark)").matches;

/** The colour one meta tag carries for `mode`: a forced mode ignores the scheme in the tag's media, SYSTEM reads it. */
export function themeColorFor(mode: ColourMode, media: string | null): string {
  const ic = !!media && media.includes("prefers-contrast: more");
  const dark = mode === "DARK" ? true : mode === "LIGHT" ? false : media?.includes("prefers-color-scheme: dark") ? true : media?.includes("prefers-color-scheme: light") ? false : osDark();
  return dark ? (ic ? BG.darkIc : BG.dark) : ic ? BG.lightIc : BG.light;
}

/**
 * Forced mode: every tag in the head gets that mode's normal or more-contrast colour (only that mode's colours stay); SYSTEM:
 * each tag gets the colour its own media query names again. Tags are changed in place, never removed (the framework owns them).
 */
export function syncThemeColor(mode: ColourMode): void {
  if (typeof document === "undefined") return;
  for (const meta of document.head.querySelectorAll<HTMLMetaElement>('meta[name="theme-color"]')) {
    meta.setAttribute("content", themeColorFor(mode, meta.getAttribute("media")));
  }
}
