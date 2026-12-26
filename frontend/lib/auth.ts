// ADR 0018 section 3: the web side of the auth endpoints. The session is an HttpOnly cookie set by the backend through
// the /api proxy; nothing auth-related is stored here (no localStorage, no token in JS). Passwords only travel in
// request bodies and are never logged or kept.
import { ApiError, apiFetch } from "@/lib/api";
import { forgetCheckinQueue } from "@/lib/checkinSaver";
import { resetDisplay } from "@/lib/display";
import { resetFunctions } from "@/lib/functions";
import { forgetLastStatus } from "@/lib/lastStatus";
import { resetSyncFailure } from "@/lib/syncFailure";
import { T } from "@/lib/i18n";

export interface AuthSession {
  authEnabled: boolean;
  authenticated: boolean;
  /** `mustChangePassword`: ADR 0019 U9; a missing field (older backend) is read as false by getSession. */
  user: { username: string; role: "ADMIN" | "USER"; mustChangePassword: boolean } | null;
  /** ADR 0044 D3: only the public demo server announces its shared account (public by design); absent and null mean the same. Never stored or logged. */
  demo?: { username: string; password: string } | null;
}

export const MIN_PASSWORD_LENGTH = 12;
/** ADR 0018 R4: bcrypt only reads 72 bytes, so the backend refuses longer passwords (PASSWORD_TOO_LONG). */
export const MAX_PASSWORD_BYTES = 72;
export const passwordBytes = (s: string): number => new TextEncoder().encode(s).length;

function retryAfter(res: Response): number | null {
  const n = Number(res.headers.get("retry-after"));
  return Number.isFinite(n) && n > 0 ? n : null;
}

async function authError(res: Response): Promise<ApiError> {
  let code: string | null = null;
  try {
    const body = (await res.json()) as { code?: unknown };
    if (typeof body.code === "string") code = body.code;
  } catch {
    // no usable body
  }
  return new ApiError(T().day.api.requestFailed(res.status), res.status, code, retryAfter(res));
}

export async function send(path: string, init: RequestInit): Promise<Response> {
  let res: Response;
  try {
    res = await apiFetch(path, init);
  } catch {
    throw new ApiError(T().day.api.networkError, null);
  }
  if (!res.ok) throw await authError(res);
  return res;
}

export const json = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { "content-type": "application/json" },
  body: JSON.stringify(body),
});

export async function getSession(): Promise<AuthSession> {
  const res = await send("/api/auth/session", { cache: "no-store" });
  try {
    const s = (await res.json()) as Omit<AuthSession, "user"> & {
      user: (Omit<NonNullable<AuthSession["user"]>, "mustChangePassword"> & { mustChangePassword?: boolean }) | null;
    };
    return { ...s, user: s.user ? { ...s.user, mustChangePassword: s.user.mustChangePassword === true } : null };
  } catch {
    throw new ApiError(T().day.api.invalidResponse, res.status);
  }
}

/** POST /api/auth/login for the browser: always `client: "WEB"`, no label. 204 + Set-Cookie on success. */
export async function login(username: string, password: string, code?: string): Promise<void> {
  // `code` (ADR 0049 section 3.3) is only sent when there is one: without it the body is byte for byte what it always was
  await send("/api/auth/login", json("POST", code === undefined ? { username, password, client: "WEB" } : { username, password, client: "WEB", code }));
  resetFunctions(); // a change of user: nothing of the previous person's set is drawn
  forgetCheckinQueue(); // nor of the previous person's check-in queue
  resetSyncFailure(); // nor a failed refresh of theirs (ADR 0048 R30)
  forgetLastStatus(); // nor their last status (R28)
}

/** PUT /api/auth/password: 204, ends the user's other sessions. 401 INVALID_CREDENTIALS, 400 PASSWORD_TOO_SHORT. */
export async function changePassword(currentPassword: string, newPassword: string, code?: string): Promise<void> {
  await send("/api/auth/password", json("PUT", code === undefined ? { currentPassword, newPassword } : { currentPassword, newPassword, code }));
}

/** What a sign-out clears in this browser (a deleted account clears the same, ADR 0049 section 1.4); the food draft goes with it (`clearDraft`, a component's store). */
export function clearSessionState(): void {
  resetFunctions(); // E57: the next person on this browser starts from all five tabs
  resetDisplay(); // ADR 0034: and in normal text
  forgetCheckinQueue(); // v5 §13.5: a check-in tap still waiting is not sent, and nothing of the queue shows to the next person
  resetSyncFailure(); // R30: a failed refresh is forgotten at sign-out
  forgetLastStatus();
}

export async function logout(): Promise<void> {
  await send("/api/auth/logout", { method: "POST" });
  clearSessionState();
}

export async function logoutAll(): Promise<void> {
  await send("/api/auth/logout-all", { method: "POST" });
  clearSessionState();
}
