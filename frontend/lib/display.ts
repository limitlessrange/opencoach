// The shared read and write of /api/display (ADR 0034 section 1.5, E8a): "Grote letters en veel contrast" and the start
// screen. Every applied answer (a GET or a PUT's 200 body) sets `<html data-display>` at once and writes the `gc-display`
// cookie, so the page the person is on is the preview and the next first paint (server-rendered from the cookie, no flash)
// agrees. Reads, writes and polls rules (ui-states.md): one request counter, an answer applies only when newer than the
// last applied one, a read sent before a write never applies after it, a caller that comes while a read is in flight joins
// it, a failed write changes nothing and sends one read, a failed read keeps the last view.
import { useContext, useSyncExternalStore } from "react";
import { StartSeedContext } from "@/components/ui/FunctionsSeed";
import { getDisplayView, putDisplayView, type DisplayView } from "@/lib/api";
import { syncThemeColor } from "@/lib/themeColor";
import { DISPLAY_COOKIE, displayCookieValue, type StartScreen } from "@/lib/displayCookie";

export type DisplayStatus = "idle" | "loading" | "ready" | "failed";
export interface DisplaySnapshot {
  status: DisplayStatus;
  /** The last applied answer of the server; null before the first one and after a sign-out. */
  view: DisplayView | null;
}

const IDLE: DisplaySnapshot = { status: "idle", view: null };
let snapshot: DisplaySnapshot = IDLE;
const subscribers = new Set<() => void>();

let seq = 0;
let applied = 0;
let lastPut = 0;
let flight: { seq: number; promise: Promise<void> } | null = null;

function publish(next: DisplaySnapshot): void {
  snapshot = next;
  subscribers.forEach((s) => s());
}

function writeCookie(view: DisplayView): void {
  try {
    document.cookie = `${DISPLAY_COOKIE}=${displayCookieValue(view)}; path=/; max-age=31536000; samesite=lax`;
  } catch {
    // no cookies: the first paint is normal text until the read answers
  }
}

function clearCookie(): void {
  try {
    document.cookie = `${DISPLAY_COOKIE}=; path=/; max-age=0; samesite=lax`;
  } catch {
    // ignore
  }
}

type Look = Pick<DisplayView, "largeText" | "colourMode" | "accent">;
const NORMAL: Look = { largeText: false, colourMode: "SYSTEM", accent: "VOLT" };

/** `<html data-display data-mode data-theme>`: the same three attributes the server renders from the cookie (absent = default). */
function setAttributes(look: Look): void {
  if (typeof document === "undefined") return;
  const d = document.documentElement.dataset;
  if (look.largeText) d.display = "large";
  else delete d.display;
  if (look.colourMode === "DARK") d.mode = "dark";
  else if (look.colourMode === "LIGHT") d.mode = "light";
  else delete d.mode;
  if (look.accent === "FLARE") d.theme = "flare";
  else if (look.accent === "PULSE") d.theme = "pulse";
  else delete d.theme;
  syncThemeColor(look.colourMode); // the browser chrome follows the mode too
}

/**
 * A tap in Instellingen › Weergave shows its colour at once, before the PUT answers. Without a loaded view the large-text
 * attribute the server rendered is kept (never dropped by a preview).
 */
export function previewLook(look: Pick<DisplayView, "colourMode" | "accent">): void {
  const largeText = snapshot.view ? snapshot.view.largeText : typeof document !== "undefined" && document.documentElement.dataset.display === "large";
  setAttributes({ largeText, ...look });
}

/** A failed write: the attributes go back to the last applied answer of the server (nothing to go back to before the first one). */
export function revertLook(): void {
  if (snapshot.view) setAttributes(snapshot.view);
}

/** The contract check of a /api/display body: anything else is null (a failed read). */
export function parseDisplayView(v: unknown): DisplayView | null {
  if (typeof v !== "object" || v === null) return null;
  const o = v as Record<string, unknown>;
  const screen = (x: unknown): x is "TODAY" | "ENERGY" => x === "TODAY" || x === "ENERGY";
  if (typeof o.largeText !== "boolean" || !screen(o.startScreen)) return null;
  // V5-2: an older server sends neither key (and an unknown value is not trusted): SYSTEM and VOLT, never an error
  const colourMode = o.colourMode === "DARK" || o.colourMode === "LIGHT" ? o.colourMode : "SYSTEM";
  const accent = o.accent === "FLARE" || o.accent === "PULSE" ? o.accent : "VOLT";
  return { largeText: o.largeText, startScreen: o.startScreen, storedStartScreen: screen(o.storedStartScreen) ? o.storedStartScreen : o.startScreen, colourMode, accent };
}

function apply(mine: number, view: DisplayView): void {
  if (mine <= applied) return;
  applied = mine;
  setAttributes(view);
  writeCookie(view);
  publish({ status: "ready", view });
}

/** GET /api/display. Never rejects: a failure keeps the last view (and is `failed` only while nothing was ever read). */
export function refreshDisplay(): Promise<void> {
  if (flight && flight.seq > lastPut) return flight.promise;
  const mine = ++seq;
  if (snapshot.status === "idle") publish({ status: "loading", view: null });
  const promise = getDisplayView().then(
    (raw) => {
      const v = parseDisplayView(raw);
      if (mine <= lastPut) return; // a write was sent after this read started: its answer is old
      if (v) apply(mine, v);
      else if (!snapshot.view) publish({ status: "failed", view: null });
    },
    () => {
      if (mine > lastPut && !snapshot.view) publish({ status: "failed", view: null });
    },
  );
  const mineFlight = { seq: mine, promise };
  void promise.then(() => {
    if (flight === mineFlight) flight = null;
  });
  flight = mineFlight;
  return promise;
}

/**
 * PUT /api/display: the 200 body is the new state and is applied (no follow-up read). Rejects with the ApiError of a failed
 * write (409 ENERGY_OFF, 400 DISPLAY_INVALID, a network error) after sending one read, because the server may have stored it.
 */
export async function saveDisplay(patch: Parameters<typeof putDisplayView>[0]): Promise<DisplayView> {
  const mine = ++seq;
  lastPut = mine;
  try {
    const v = parseDisplayView(await putDisplayView(patch));
    if (!v) throw new Error("invalid display answer");
    // the write's answer is newer than every read sent until now (also the ones sent while it was in flight)
    const done = ++seq;
    lastPut = done;
    apply(done, v);
    return v;
  } catch (e) {
    void refreshDisplay();
    throw e;
  }
}

/** The last applied view, for a tap that must not wait. */
export const lastDisplayView = (): DisplayView | null => snapshot.view;

const subscribe = (cb: () => void): (() => void) => {
  subscribers.add(cb);
  return () => void subscribers.delete(cb);
};

/** The shared state; it never fetches by itself (the shell and the pages that show it call `refreshDisplay`). */
export function useDisplay(): DisplaySnapshot {
  return useSyncExternalStore(
    subscribe,
    () => snapshot,
    () => IDLE,
  );
}

/**
 * Whether "Grote letters en veel contrast" is on, read from `<html data-display>` (the server renders it from the cookie, every applied
 * answer sets it before it publishes), so a page that mounts after the switch was turned elsewhere draws the new state at once. The
 * server snapshot is normal text; Vandaag renders no ready page on the server, so no first paint holds the old state.
 */
export function useLargeText(): boolean {
  return useSyncExternalStore(
    subscribe,
    () => typeof document !== "undefined" && document.documentElement.dataset.display === "large",
    () => false,
  );
}

/** The start screen to draw now: the store's answer, else the one the server read from the cookie for the first HTML. */
export function useStartScreen(): StartScreen {
  const seed = useContext(StartSeedContext);
  const { view } = useDisplay();
  return view ? view.startScreen : seed;
}

/** Sign-out, change of user: the cookie and the attribute go, an answer still on its way (the previous person's) is dropped. */
export function resetDisplay(): void {
  clearCookie();
  setAttributes(NORMAL);
  applied = seq;
  flight = null;
  publish(IDLE);
}

/** Tests: start every test without a view. */
export function forgetDisplay(): void {
  resetDisplay();
  seq = 0;
  applied = 0;
  lastPut = 0;
}

/** After a login with no `next`: where the person starts (ADR 0034 section 1.3). Any failure is Vandaag. */
export async function startPath(): Promise<"/" | "/energie"> {
  try {
    const v = parseDisplayView(await getDisplayView());
    if (v) {
      apply(++seq, v);
      return v.startScreen === "ENERGY" ? "/energie" : "/";
    }
  } catch {
    // an older server or no answer: Vandaag
  }
  return "/";
}
