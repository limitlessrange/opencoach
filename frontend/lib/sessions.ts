// ADR 0049 section 3.2: the devices a person is logged in on. Reads and ends their own sessions only.
import { ApiError } from "@/lib/api";
import { send } from "@/lib/auth";
import { type Dict, activeLocale, T } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

export interface DeviceSession {
  id: number;
  client: "WEB" | "APP";
  label: string | null;
  createdAt: string;
  lastUsedAt: string;
  current: boolean;
}

const bad = (status: number) => new ApiError(T().day.api.invalidResponse, status);

function readSession(v: unknown): DeviceSession | null {
  if (typeof v !== "object" || v === null) return null;
  const s = v as Record<string, unknown>;
  if (typeof s.id !== "number" || (s.client !== "WEB" && s.client !== "APP")) return null;
  if (typeof s.createdAt !== "string" || typeof s.lastUsedAt !== "string" || typeof s.current !== "boolean") return null;
  if (s.label !== null && typeof s.label !== "string") return null;
  return { id: s.id, client: s.client, label: s.label, createdAt: s.createdAt, lastUsedAt: s.lastUsedAt, current: s.current };
}

/** GET /api/auth/sessions. A 404 without a code (an older server) reaches the caller as an ApiError. */
export async function getSessions(): Promise<DeviceSession[]> {
  const res = await send("/api/auth/sessions", { cache: "no-store" });
  const body = (await res.json().catch(() => null)) as { sessions?: unknown } | null;
  if (!body || !Array.isArray(body.sessions)) throw bad(res.status);
  const rows = body.sessions.map(readSession);
  if (rows.some((r) => r === null)) throw bad(res.status);
  return rows as DeviceSession[];
}

/** DELETE /api/auth/sessions/{id}: 204. 404 SESSION_NOT_FOUND counts as done (it is gone); 409 SESSION_IS_CURRENT reaches the caller. */
export async function endSession(id: number): Promise<void> {
  try {
    await send(`/api/auth/sessions/${id}`, { method: "DELETE" });
  } catch (e) {
    if (e instanceof ApiError && e.status === 404 && e.code === "SESSION_NOT_FOUND") return;
    throw e;
  }
}

/** POST /api/auth/sessions/end-others: 204. */
export async function endOtherSessions(): Promise<void> {
  await send("/api/auth/sessions/end-others", { method: "POST" });
}

const dayKey = (d: Date): string => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;

/** `{when}` of devices.seen: today and yesterday in words (calendar days of this browser), else the date; never a clock time. */
export function whenText(iso: string, now: Date, t: Dict["devices"]): string {
  const d = new Date(iso);
  if (dayKey(d) === dayKey(now)) return t.today;
  if (dayKey(d) === dayKey(new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1))) return t.yesterday;
  return dateText(iso);
}

/** "2026-12-20T08:00:00Z" -> "20 december 2026" in this browser's day. */
export const dateText = (iso: string): string =>
  new Intl.DateTimeFormat(activeLocale(), { day: "numeric", month: "long", year: "numeric" }).format(new Date(iso));

/** The device's name: its label, else the word for its client (a null label is never an em dash here, the ADR names the words). */
export const deviceName = (s: DeviceSession, t: Dict["devices"]): string => s.label ?? (s.client === "WEB" ? t.web : t.app);

export const endConfirmText = (s: DeviceSession, t: Dict["devices"]): string => fill(t.endConfirm, { device: deviceName(s, t) });
