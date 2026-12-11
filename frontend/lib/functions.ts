// The one shared read of GET /api/functions (ADR 0033 section 3.3, 9, 10, E57, E58): the shell, Vandaag, the hidden routes,
// the Functies page and the consent card all read this store, so there is never a second fetch per screen. Anything but a
// 200 means every function on, CONNECTED, nothing hidden (section 9, compatibility). Until the first read answers, the
// last known set is drawn: it lives in the first-party cookie `gc-fn` (three 1/0 characters, week food weight, and a fourth "1" while Energie is on), which the
// root layout also reads for the server render, so the first HTML and the hydration agree and no tab flashes. The cookie
// decides only what is drawn until the read lands; the backend never reads it.
import { useContext, useSyncExternalStore } from "react";
import { FunctionsSeedContext } from "@/components/ui/FunctionsSeed";
import { discardFunctionsInFlight, getFunctions, onFunctionsRead, onModeWrite, type FunctionName, type FunctionsView } from "@/lib/api";
import { FN_COOKIE, fnCookieValue, parseFnCookie } from "@/lib/fnCookie";

export type Flags = Record<FunctionName, boolean>;
export type FunctionsStatus = "idle" | "loading" | "ready" | "failed";

export interface FunctionsSnapshot {
  status: FunctionsStatus;
  /** The last applied 200 of the server, null before it and after a failure. */
  view: FunctionsView | null;
  /** What to draw now: the view's switches, else the last known set, else all on. */
  flags: Flags;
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
let snapshot: FunctionsSnapshot | null = null;
const subscribers = new Set<() => void>();

function build(): FunctionsSnapshot {
  if (last === undefined) {
    last = readCookie();
    removeOldKey();
  }
  const flags: Flags = view ? { week: view.week.on, food: view.food.on, weight: view.weight.on, energy: view.energy.on } : status === "failed" ? ALL_ON : (last ?? ALL_ON);
  return { status, view, flags };
}

function publish(): void {
  snapshot = null;
  subscribers.forEach((s) => s());
}

onFunctionsRead((v) => {
  if (v) {
    view = v;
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
    s = { status: "idle", view: null, flags: seed ?? ALL_ON };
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
