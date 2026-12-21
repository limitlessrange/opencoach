// The `gc-display` cookie of ADR 0034 section 1.5 (like `gc-fn`, ADR 0033 E57): the person's display choices, so the SERVER
// can draw the first paint (`<html data-display="large" data-mode data-theme>`, no flash) and the root page can decide the
// launch redirect. Pure, so the root layout and the root page (server components) read it too. The backend writes it on every
// successful GET/PUT /api/display, PUT /api/functions/energy and DELETE /api/energy (KDoc of `DisplayCookie`,
// EnergyResponse.kt); the web writes the same value from the 200 body (lib/display.ts).
//
// THE FORMAT, final (ADR 0034 section 17, V5-2): four characters. Character 1 = large text (`1` on, `0` off); character 2 =
// the EFFECTIVE start screen (`1` = ENERGY, `0` = TODAY); character 3 = the colour mode (`S` system, `D` dark, `L` light);
// character 4 = the accent (`V` Volt, `F` Flare, `P` Pulse). `10SV` large text, Vandaag, system mode, Volt. The two-character
// value of before V5-2 (`10`, `01`) stays valid: the missing characters read as `S` and `V`. Anything else is `00SV`.
import type { AccentChoice as AccentTheme, ColourMode } from "@/lib/api";

export type StartScreen = "TODAY" | "ENERGY";
export interface DisplayChoice {
  largeText: boolean;
  /** The EFFECTIVE start screen (TODAY while Energie is off), as GET /api/display answers it. */
  startScreen: StartScreen;
  colourMode: ColourMode;
  accent: AccentTheme;
}

export const DISPLAY_COOKIE = "gc-display";
/** The value the web writes; the same as the backend's. */
export const DISPLAY_COOKIE_FORMAT = "<large 0|1><start 0|1><mode S|D|L><accent V|F|P>";

export const DEFAULT_DISPLAY: DisplayChoice = { largeText: false, startScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" };

const MODE_CHAR: Record<ColourMode, string> = { SYSTEM: "S", DARK: "D", LIGHT: "L" };
const ACCENT_CHAR: Record<AccentTheme, string> = { VOLT: "V", FLARE: "F", PULSE: "P" };
const MODE_OF: Record<string, ColourMode> = { S: "SYSTEM", D: "DARK", L: "LIGHT" };
const ACCENT_OF: Record<string, AccentTheme> = { V: "VOLT", F: "FLARE", P: "PULSE" };

/**
 * `10SV`, `01DF` ...; the 2-character legacy value reads as `S` and `V`; a bad 3rd or 4th character reads as `S` / `V` too.
 * Null (= `00SV`: normal text, Vandaag, system, Volt) when the value is missing or its first two characters are not 0/1.
 */
export function parseDisplayCookie(value: string | undefined | null): DisplayChoice | null {
  if (!value || !/^[01]{2}([\s\S]{2})?$/.test(value)) return null;
  return {
    largeText: value[0] === "1",
    startScreen: value[1] === "1" ? "ENERGY" : "TODAY",
    colourMode: MODE_OF[value[2] ?? ""] ?? "SYSTEM",
    accent: ACCENT_OF[value[3] ?? ""] ?? "VOLT",
  };
}

type DisplayCookieInput = Pick<DisplayChoice, "largeText" | "startScreen"> & Partial<Pick<DisplayChoice, "colourMode" | "accent">>;
export const displayCookieValue = (d: DisplayCookieInput): string =>
  `${d.largeText ? 1 : 0}${d.startScreen === "ENERGY" ? 1 : 0}${MODE_CHAR[d.colourMode ?? "SYSTEM"]}${ACCENT_CHAR[d.accent ?? "VOLT"]}`;

/** The session is gone (a 401, a logout): the next person on this browser must not inherit large text, the colours or the start screen. */
export function clearDisplayCookie(): void {
  if (typeof document === "undefined") return;
  document.cookie = `${DISPLAY_COOKIE}=; path=/; max-age=0; samesite=lax`;
  delete document.documentElement.dataset.display;
  delete document.documentElement.dataset.mode;
  delete document.documentElement.dataset.theme;
}

/** What the root page (server) does with `?launch=1`: `/energie` only on a launch AND with start ENERGY in the cookie. */
export function launchRedirect(launch: string | string[] | undefined, cookie: string | undefined | null): string | null {
  if (launch !== "1") return null;
  return parseDisplayCookie(cookie)?.startScreen === "ENERGY" ? "/energie" : null;
}

/** The `data-display` attribute the root layout renders. */
export const dataDisplayOf = (cookie: string | undefined | null): "large" | undefined => (parseDisplayCookie(cookie)?.largeText ? "large" : undefined);
/** The `data-mode` attribute: absent for the system mode (`prefers-color-scheme` decides). */
export const dataModeOf = (cookie: string | undefined | null): "dark" | "light" | undefined => {
  const m = parseDisplayCookie(cookie)?.colourMode;
  return m === "DARK" ? "dark" : m === "LIGHT" ? "light" : undefined;
};
/** The `data-theme` attribute: absent for Volt. */
export const dataThemeOf = (cookie: string | undefined | null): "flare" | "pulse" | undefined => {
  const a = parseDisplayCookie(cookie)?.accent;
  return a === "FLARE" ? "flare" : a === "PULSE" ? "pulse" : undefined;
};
