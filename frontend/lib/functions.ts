// The one shared read of GET /api/functions (ADR 0033 section 3.3, 9, 10, E57, E58): the shell, Vandaag, the hidden routes,
// the Functies page and the consent card all read this store, so there is never a second fetch per screen. Anything but a
// 200 means every function on, CONNECTED, nothing hidden (section 9, compatibility). Until the first read answers, the
// last known set is drawn: it lives in the first-party cookie `gc-fn` (three 1/0 characters, week food weight, and a fourth "1" while Energie is on), which the
// root layout also reads for the server render, so the first HTML and the hydration agree and no tab flashes. The cookie
// decides only what is drawn until the read lands; the backend never reads it.
import { useContext, useSyncExternalStore } from "react";
import { FunctionsSeedContext } from "@/components/ui/FunctionsSeed";
import { discardFunctionsInFlight, getFunctions, isDemoRefusal, onFunctionsRead, onModeWrite, putPlanning, type FunctionName, type FunctionsView } from "@/lib/api";
import { FN_COOKIE, fnCookieValue, parseFnCookie } from "@/lib/fnCookie";
import { localToday } from "@/lib/dates";
import { forgetKeptFriday } from "@/lib/planning";

export type Flags = Record<FunctionName, boolean>;
export type FunctionsStatus = "idle" | "loading" | "ready" | "failed";

/**
 * ADR 0051 section 8: the one owner of the answer to "help with planning". The setup question, the card on Vandaag and the switch in
 * Functies all read and write it here; the newest tap wins (an older tap's answer never writes the state), and it ends at log-out.
 */
export interface PlanningTap {
  /** The number of the tap, ever rising. */
  n: number;
  /** What was tapped. */
  on: boolean;
  state: "saving" | "failed" | "done";
  /** The demo server refuses the PUT (ADR 0044 D12). */
  demo: boolean;
  /** At the moment of the tap the last view had Weekplan off: the 200 then turned both on (H4, `planning.done.on.week`). */
  weekWasOff: boolean;
}

export interface FunctionsSnapshot {
  status: FunctionsStatus;
  /** The last applied 200 of the server, null before it and after a failure. */
  view: FunctionsView | null;
  /** What to draw now: the view's switches, else the last known set, else all on. */
  flags: Flags;
  /** Counts the 200s applied since the page loaded: a change tells a card that an answer has landed. */
  liveSeq: number;
  /** The local day of the last applied 200 (H11: an answer of an earlier day is read again before the card is drawn), null before the first. */
  liveDay: string | null;
  /** The newest tap on the help question (any control), null before the first. */
  planningTap: PlanningTap | null;
}

// Energie is off in this set (ADR 0034 section 1.1: never on by default, so a failed read never draws its tab)
const ALL_ON: Flags = { week: true, food: true, weight: true, energy: false };
const OLD_KEY = "garmincoach.functions"; // the O4 build kept the set in localStorage: removed on load (E57)

function readCookie(): Flags | null {
  try {
    const hit = document.cookie.split("; ").find((c) => c.startsWith(`${FN_COOKIE}=`));
    return parseFnCookie(hit?.slice(FN_COOKIE.length + 1));
  } catch {
    return null;
  }
}

// attributes as gc-lang (components/i18n/LangProvider.tsx)
function writeCookie(flags: Flags): void {
  try {
    document.cookie = `${FN_COOKIE}=${fnCookieValue(flags)}; path=/; max-age=31536000; samesite=lax`;
  } catch {
    // no cookies: the next load draws all five tabs until the read answers
  }
}

function clearCookie(): void {
  try {
    document.cookie = `${FN_COOKIE}=; path=/; max-age=0; samesite=lax`;
  } catch {
    // ignore
  }
}

function removeOldKey(): void {
  try {
    window.localStorage.removeItem(OLD_KEY);
  } catch {
    // ignore
  }
}

let last: Flags | null | undefined; // undefined = not read from the cookie yet
let status: FunctionsStatus = "idle";
let view: FunctionsView | null = null;
let lastGood: FunctionsView | null = null; // the last 200, kept through a failed read; only a sign-out forgets it
let liveSeq = 0;
let liveDay: string | null = null;
let planningTap: PlanningTap | null = null;
let tapSeq = 0;
let snapshot: FunctionsSnapshot | null = null;
const subscribers = new Set<() => void>();

function build(): FunctionsSnapshot {
  if (last === undefined) {
    last = readCookie();
    removeOldKey();
  }
  const flags: Flags = view ? { week: view.week.on, food: view.food.on, weight: view.weight.on, energy: view.energy.on } : status === "failed" ? ALL_ON : (last ?? ALL_ON);
  return { status, view, flags, liveSeq, liveDay, planningTap };
}

function publish(): void {
  snapshot = null;
  subscribers.forEach((s) => s());
}

onFunctionsRead((v) => {
  if (v) {
    view = v;
    lastGood = v;
    liveSeq += 1;
    liveDay = localToday();
    status = "ready";
    last = { week: v.week.on, food: v.food.on, weight: v.weight.on, energy: v.energy.on };
    writeCookie(last);
  } else {
    view = null;
    status = "failed";
  }
  publish();
});

// a key was saved or removed: the mode changed (ADR 0033 section 10); only when something already reads it (the shell has)
onModeWrite(() => void rereadFunctions());

const seeded = new Map<string, FunctionsSnapshot>();
function seedSnapshot(seed: Flags | null): FunctionsSnapshot {
  const key = seed ? fnCookieValue(seed) : "default";
  let s = seeded.get(key);
  if (!s) {
    s = { status: "idle", view: null, flags: seed ?? ALL_ON, liveSeq: 0, liveDay: null, planningTap: null };
    seeded.set(key, s);
  }
  return s;
}

const getSnapshot = (): FunctionsSnapshot => (snapshot ??= build());
const subscribe = (cb: () => void): (() => void) => {
  subscribers.add(cb);
  return () => void subscribers.delete(cb);
};

/** The shared state. It never fetches by itself: the shell (and the Functies page) call `refreshFunctions`. */
export function useFunctions(): FunctionsSnapshot {
  const seed = useContext(FunctionsSeedContext);
  return useSyncExternalStore(subscribe, getSnapshot, () => seedSnapshot(seed));
}

/**
 * Read again (mount, window focus, after a failed write, a consent or key write). What is shown stays until the answer
 * lands; a caller that comes while a read is in flight joins it. Never rejects: a failure is the "all on" state.
 */
export function refreshFunctions(): Promise<void> {
  if (status === "idle") {
    status = "loading";
    publish();
  }
  return getFunctions().then(
    () => undefined,
    () => undefined,
  );
}

/** Read again after a write elsewhere (consent), but only when something reads the functions at all (the shell does). */
export function rereadFunctions(): Promise<void> {
  return status === "idle" ? Promise.resolve() : refreshFunctions();
}

/**
 * ADR 0051 H4/H6: the one write of the help answer (setup, card, switch, "Opnieuw"). Sends nothing when the last answer had no `planning`
 * (an older server refuses it). The newest tap owns `planningTap`; an older tap's late answer changes nothing. A failure sends one read
 * (the server may have stored it), as every switch does.
 */
export async function savePlanning(on: boolean): Promise<void> {
  // a failed read empties `view` (a background read never closes an open card or row): the last good answer still says whether the server knows `planning`
  if (lastGood?.planning) await savePlanningFromMessage(on);
}

/**
 * The same write for a tap on the Sunday message (ADR 0051 step 2). Only a server that knows `planning` sends that message, so it is saved
 * also when the functions were never read well in this page. Resolves to how THIS tap ended ("demo" = the demo server refuses it, so asking
 * again is of no use), null when a newer tap took over.
 */
export async function savePlanningFromMessage(on: boolean): Promise<"done" | "failed" | "demo" | null> {
  const n = ++tapSeq;
  planningTap = { n, on, state: "saving", demo: false, weekWasOff: lastGood !== null && !lastGood.week.on };
  publish();
  const settle = (state: "failed" | "done", demo: boolean) => {
    if (planningTap?.n !== n) return;
    planningTap = { ...planningTap, state, demo };
    publish();
  };
  try {
    await putPlanning(on);
    settle("done", false);
    return planningTap?.n === n ? "done" : null;
  } catch (err) {
    void refreshFunctions();
    const demo = isDemoRefusal(err);
    settle("failed", demo);
    if (planningTap?.n !== n) return null;
    return demo ? "demo" : "failed";
  }
}

/** "Opnieuw": the same tap again. */
export function retryPlanning(): Promise<void> {
  return planningTap ? savePlanning(planningTap.on) : Promise.resolve();
}

/** The last 200 the store applied (null before it, after a failure and after a sign-out): for a tap that must not wait. */
export const lastFunctionsView = (): FunctionsView | null => view;

/**
 * Sign-out, change of user, the login page (E57): the cookie and the old localStorage key go, the in-memory set is
 * forgotten and an answer still on its way (the previous person's) is dropped. The next person starts from all five.
 */
export function resetFunctions(): void {
  clearCookie();
  removeOldKey();
  discardFunctionsInFlight();
  forgetKeptFriday(); // ADR 0051 H9: the kept Friday is the account's local data
  planningTap = null;
  lastGood = null;
  liveDay = null;
  status = "idle";
  view = null;
  last = null;
  snapshot = null;
  publish();
}

/** Tests: start every test without a known set. */
export function forgetFunctions(): void {
  resetFunctions();
  last = undefined;
  snapshot = null;
  publish();
}
