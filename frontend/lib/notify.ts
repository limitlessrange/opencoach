// Pure helpers for Instellingen > Meldingen and the feel block (ADR 0031, D79): environment detection, the device label,
// the "{when}" words, the VAPID key conversion and the feel window. No React, no fetch.
import { addDays } from "@/lib/dates";
import type { Lang } from "@/lib/i18n";

/** localStorage key of the device id `POST /devices` returned: "this device" = that id while the browser holds a subscription. */
export const DEVICE_ID_KEY = "gc-push-device-id";

export type Platform = "iPhone" | "iPad" | "Mac" | "Android" | "Windows" | "Linux" | "ChromeOS";
export type BlockedHelp = "ios" | "macSafari" | "browser";

export interface Env {
  platform: Platform | null;
  /** The browser's name, null when the user agent says nothing usable. */
  browser: string | null;
  /** The installed web app (Home Screen / PWA window). */
  standalone: boolean;
  /** iPhone, iPad or Android: "beginscherm" rather than "app". */
  handheld: boolean;
  /** serviceWorker + PushManager + Notification all exist. */
  pushSupported: boolean;
  permission: NotificationPermission | null;
}

/** The slice of `navigator` and `window` that detection reads (so tests pass plain objects). */
export interface EnvInput {
  userAgent: string;
  maxTouchPoints?: number;
  standaloneFlag?: boolean;
  displayModeStandalone?: boolean;
  hasServiceWorker: boolean;
  hasPushManager: boolean;
  permission: NotificationPermission | null;
}

function platformOf(ua: string, touch: number): Platform | null {
  if (/iPhone|iPod/.test(ua)) return "iPhone";
  if (/iPad/.test(ua)) return "iPad";
  // iPadOS 13+ asks for the desktop site: a "Mac" with a touch screen.
  if (/Macintosh/.test(ua)) return touch > 1 ? "iPad" : "Mac";
  if (/Android/.test(ua)) return "Android";
  if (/CrOS/.test(ua)) return "ChromeOS";
  if (/Windows/.test(ua)) return "Windows";
  if (/Linux/.test(ua)) return "Linux";
  return null;
}

function browserOf(ua: string): string | null {
  if (/Edg(e|A|iOS)?\//.test(ua)) return "Edge";
  if (/OPR\/|Opera/.test(ua)) return "Opera";
  if (/Firefox\/|FxiOS\//.test(ua)) return "Firefox";
  if (/Chrome\/|CriOS\//.test(ua)) return "Chrome";
  if (/Safari\//.test(ua)) return "Safari";
  return null;
}

export function envOf(i: EnvInput): Env {
  const platform = platformOf(i.userAgent, i.maxTouchPoints ?? 0);
  return {
    platform,
    browser: browserOf(i.userAgent),
    standalone: i.standaloneFlag === true || i.displayModeStandalone === true,
    handheld: platform === "iPhone" || platform === "iPad" || platform === "Android",
    pushSupported: i.hasServiceWorker && i.hasPushManager && i.permission !== null,
    permission: i.permission,
  };
}

/** Reads the live browser. Call from an effect or a handler, never while rendering (the server has no navigator). */
export function readEnv(): Env {
  const nav = navigator as Navigator & { standalone?: boolean };
  return envOf({
    userAgent: nav.userAgent,
    maxTouchPoints: nav.maxTouchPoints,
    standaloneFlag: nav.standalone,
    displayModeStandalone: typeof window.matchMedia === "function" ? window.matchMedia("(display-mode: standalone)").matches : false,
    hasServiceWorker: "serviceWorker" in nav,
    hasPushManager: "PushManager" in window,
    permission: "Notification" in window ? Notification.permission : null,
  });
}

/** D79 section 2.1: iPhone/iPad outside the home screen can not subscribe; the page shows the install hint instead. */
export const needsInstall = (e: Env): boolean => (e.platform === "iPhone" || e.platform === "iPad") && !e.standalone;

/** Which "how to allow it again" line a blocked permission gets. */
export function blockedHelp(e: Env): BlockedHelp {
  if (e.platform === "iPhone" || e.platform === "iPad") return "ios";
  if (e.platform === "Mac" && e.browser === "Safari") return "macSafari";
  return "browser";
}

/** The label parts of `notify.device.label` ("{device} · {where}"), built once at subscribe time. */
export function labelParts(e: Env, words: { homeScreen: string; app: string; unknown: string }): { device: string; where: string } {
  const where = e.standalone ? (e.handheld ? words.homeScreen : words.app) : (e.browser ?? "");
  return { device: e.platform ?? words.unknown, where };
}

/** Base64url (the VAPID public key) to the bytes `pushManager.subscribe` wants. */
export function urlBase64ToUint8Array(base64Url: string): Uint8Array<ArrayBuffer> {
  const padded = base64Url.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (base64Url.length % 4)) % 4);
  const raw = atob(padded);
  const out = new Uint8Array(new ArrayBuffer(raw.length));
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

const TOMORROW: Record<Lang, string> = { nl: "morgen", en: "tomorrow" };

/**
 * D79 section 6 `{when}`: today "07:00", tomorrow "morgen 07:00" / "tomorrow 07:00", later the weekday, day and month
 * ("woensdag 9 december"). `now` and `at` are instants; the viewer's zone decides the days.
 */
export function whenText(at: Date, now: Date, lang: Lang, locale: string): string {
  const time = `${String(at.getHours()).padStart(2, "0")}:${String(at.getMinutes()).padStart(2, "0")}`;
  const day = (d: Date) => Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
  const diff = Math.round((day(at) - day(now)) / 86_400_000);
  if (diff === 0) return time;
  if (diff === 1) return `${TOMORROW[lang]} ${time}`;
  return at.toLocaleDateString(locale, { weekday: "long", day: "numeric", month: "long" });
}

/** The next end of quiet hours after `now` ("HH:mm"): today when that time is still ahead, else tomorrow. */
export function nextQuietEnd(quietTo: string, now: Date): Date {
  const [h, m] = quietTo.split(":").map(Number);
  const at = new Date(now.getFullYear(), now.getMonth(), now.getDate(), h, m, 0, 0);
  if (at.getTime() <= now.getTime()) at.setDate(at.getDate() + 1);
  return at;
}

export const isPaused = (pausedUntil: string | null, now: Date): boolean => pausedUntil !== null && new Date(pausedUntil).getTime() > now.getTime();

/** "HH:mm" on the 15-minute grid the quiet-hours inputs use; anything else is not saved. */
export const QUIET_TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

/** D79 section 3 / ADR 0031 section 10.2: the feel is editable while today (the viewer's day) <= the workout's local date + 7. */
export function feelWindowOpen(workoutLocalDate: string, today: string): boolean {
  return today <= addDays(workoutLocalDate, 7);
}
