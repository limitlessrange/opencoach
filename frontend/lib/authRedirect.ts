// ADR 0018 section 7: where the browser goes when the session is missing, and where it goes back to after login.
// Pure helpers plus one navigation seam (`nav.to`) so tests can observe a redirect without a real page load.

import { forgetCheckinQueue } from "@/lib/checkinSaver";
import { clearDisplayCookie } from "@/lib/displayCookie";
import { forgetLastStatus } from "@/lib/lastStatus";
import { resetSyncFailure } from "@/lib/syncFailure";

export const LOGIN_PATH = "/login";

/** The one place that leaves the page. A hard navigation: it drops client state and re-sends the (new) cookie. */
export const nav = {
  to(url: string): void {
    window.location.assign(url);
  },
};

/**
 * The `next` parameter is only honoured as a same-origin relative path: it must start with "/" and not with "//"
 * (protocol-relative) or "/\" (browsers read the backslash as a slash). Anything else falls back to "/".
 */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) return "/";
  if (/[\u0000-\u001f\u007f]/.test(next)) return "/";
  return next;
}

export function loginUrl(next: string): string {
  return `${LOGIN_PATH}?next=${encodeURIComponent(next)}`;
}

/** ADR 0019 U9: the first-login password change page, outside the app shell. */
export const PASSWORD_PATH = "/password";

export function passwordUrl(next: string): string {
  return `${PASSWORD_PATH}?next=${encodeURIComponent(next)}`;
}

/** Sends the browser to /password?next=<current path + query>. Does nothing on /password or /login (no loop). */
export function redirectOnPasswordChangeRequired(): void {
  const { pathname, search } = window.location;
  for (const p of [PASSWORD_PATH, LOGIN_PATH]) if (pathname === p || pathname.startsWith(`${p}/`)) return;
  nav.to(passwordUrl(pathname + search));
}

/** Sends the browser to /login?next=<current path + query>. Does nothing on the login page itself (no loop). */
export function redirectOnUnauthenticated(): void {
  const { pathname, search } = window.location;
  if (pathname === LOGIN_PATH || pathname.startsWith(`${LOGIN_PATH}/`)) return;
  clearDisplayCookie(); // ADR 0034 section 1.5: a second person on this browser starts in normal text
  forgetCheckinQueue(); // a session that ended sends no waiting check-in tap
  resetSyncFailure(); // nor does it keep the last refresh's failure (ADR 0048 R30) or status (R28)
  forgetLastStatus();
  nav.to(loginUrl(pathname + search));
}
