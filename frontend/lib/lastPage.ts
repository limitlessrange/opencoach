// ADR 0032 section 1: the page a person was on before Instellingen, in module memory only (no storage, gone on reload).
// Only the FIRST path segment is kept, never ids, dates or exercise keys: `/` (Vandaag), `/week`, `/workouts`, `/food`.

let page: string | null = null;

const OUTSIDE = ["/settings", "/login", "/password"];
const within = (pathname: string, base: string) => pathname === base || pathname.startsWith(`${base}/`);

/** Remembers `pathname` as the last page; Instellingen, login and password pages are ignored. */
export function rememberPage(pathname: string): void {
  if (!pathname.startsWith("/")) return;
  const path = pathname.split(/[?#]/)[0];
  if (OUTSIDE.some((p) => within(path, p))) return;
  const first = path.split("/")[1] ?? "";
  const segment = first === "" ? "/" : `/${first}`;
  // ADR 0032 section 11.4: anything that is not a plain lowercase segment is not sent (rejected, never transformed).
  page = /^\/[a-z0-9_-]{0,39}$/.test(segment) ? segment : null;
}

/** The remembered first path segment (`/` for Vandaag), or null when none was seen in this page load. */
export const lastPage = (): string | null => page;

/** Tests only. */
export function forgetPage(): void {
  page = null;
}
