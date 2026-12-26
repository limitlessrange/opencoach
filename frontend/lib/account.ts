// ADR 0049 section 1: download your own data and delete your own account. Passwords only travel in request bodies; they are never
// kept, logged or put in a URL. The ZIP is never read by this code: the browser takes it to disk from a plain link (section 1.3).
import { ApiError, isDemoRefusal } from "@/lib/api";
import { clearSessionState, json, send } from "@/lib/auth";
import { type Dict, getLang, T } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

export type DeleteState = "ALLOWED" | "OWNER" | "LAST_ADMIN";

/** GET /api/account: what deleting would say for this person. */
export async function getAccount(): Promise<{ delete: DeleteState }> {
  const res = await send("/api/account", { cache: "no-store" });
  try {
    const body = (await res.json()) as { delete?: unknown };
    if (body.delete === "ALLOWED" || body.delete === "OWNER" || body.delete === "LAST_ADMIN") return { delete: body.delete };
  } catch {
    // below
  }
  throw new ApiError(T().day.api.invalidResponse, res.status);
}

/** POST /api/account/export: the one-time ticket for this session (60 s). The body is never logged. */
export async function requestExport(password: string, code?: string): Promise<string> {
  const res = await send("/api/account/export", json("POST", code === undefined ? { password, lang: getLang() } : { password, lang: getLang(), code }));
  try {
    const body = (await res.json()) as { ticket?: unknown };
    if (typeof body.ticket === "string" && body.ticket !== "") return body.ticket;
  } catch {
    // below
  }
  throw new ApiError(T().day.api.invalidResponse, res.status);
}

/** The ticket's own address: a plain link, opened by the browser (a download, `Content-Disposition: attachment`; the page stays). */
export const exportUrl = (ticket: string): string => `/api/account/export/${encodeURIComponent(ticket)}`;

/** The one place that starts the browser's download: a click on a plain link, never a fetch of the file into memory. A seam for tests. */
export const download = {
  start(url: string): void {
    const a = document.createElement("a");
    a.href = url;
    a.rel = "noopener";
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    a.remove();
  },
};

/** POST /api/account/delete: 204 and the cleared cookie. After it everything a logout clears is cleared here too (the food draft is the caller's). */
export async function deleteAccount(password: string, code?: string): Promise<void> {
  await send("/api/account/delete", json("POST", code === undefined ? { password } : { password, code }));
  clearSessionState();
}

/** Whole minutes to wait, rounded up, at least 1. */
const minutes = (seconds: number): number => Math.max(1, Math.ceil(seconds / 60));

/**
 * One sentence per failure, read by `code` before the status (a 429 is the password limit or the download limit; a 409 is a busy download or
 * a protected account). A 404 without a code is an older server (ADR 0049 rule 5).
 */
export function accountErrorText(e: unknown, t: Dict["account"]): string {
  if (!(e instanceof ApiError)) return t.failed;
  if (e.status === null || e.status === 502) return t.unreachable;
  if (isDemoRefusal(e)) return T().auth.demo.readOnly;
  switch (e.code) {
    case "INVALID_CREDENTIALS":
      return t.wrongPassword;
    case "TOO_MANY_ATTEMPTS": {
      if (e.retryAfterSeconds === null) return t.failed;
      const n = minutes(e.retryAfterSeconds);
      return n === 1 ? t.tooManyOne : fill(t.tooMany, { n });
    }
    case "EXPORT_LIMIT":
      return t.err.EXPORT_LIMIT;
    case "EXPORT_BUSY":
      return t.err.EXPORT_BUSY;
    case "EXPORT_TICKET_GONE":
      return t.export.failed;
    // ADR 0049 section 3.3: a form that asks the code too. SECRETS_KEY_MISSING here is "the server cannot check the code" (the setup page words its own).
    case "SECOND_FACTOR_REQUIRED":
      return T().second.empty;
    case "SECOND_FACTOR_INVALID":
      return T().second.wrong;
    case "SECOND_FACTOR_NOT_STARTED":
      return T().second.expired;
    case "SECRETS_KEY_MISSING":
      return T().second.serverKey;
    case "OWNER_PROTECTED":
      return t.delete.owner;
    case "LAST_ADMIN":
      return t.delete.lastAdmin;
  }
  if (e.status === 404 && e.code === null) return t.oldServer;
  return t.failed;
}
