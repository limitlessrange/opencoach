// ADR 0019 section 6 and ruling U8: user management (ADMIN only). Types mirror the contract; never a key or a hash.
import { json, send } from "@/lib/auth";

export type UserRole = "ADMIN" | "USER";

export interface AdminUser {
  id: number;
  username: string;
  role: UserRole;
  createdAt: string;
  disabled: boolean;
  hasGarminKey: boolean;
  lastSyncAt: string | null;
  mustChangePassword: boolean;
}

export async function listUsers(): Promise<AdminUser[]> {
  const res = await send("/api/admin/users", { cache: "no-store" });
  return (await res.json()) as AdminUser[];
}

/** 201 with the new list item. 400 INVALID_USERNAME | PASSWORD_TOO_SHORT | PASSWORD_TOO_LONG | INVALID_USER, 409 USERNAME_TAKEN. */
export async function createUser(username: string, initialPassword: string, role: UserRole): Promise<AdminUser> {
  const res = await send("/api/admin/users", json("POST", { username, initialPassword, role }));
  return (await res.json()) as AdminUser;
}

/** 204. 409 CANNOT_CHANGE_SELF | LAST_ADMIN | OWNER_PROTECTED, 404 USER_NOT_FOUND. */
export async function setUserDisabled(id: number, disabled: boolean): Promise<void> {
  await send(`/api/admin/users/${id}/disabled`, json("PUT", { disabled }));
}

/** 204, same errors as {@link setUserDisabled}. */
export async function deleteUser(id: number): Promise<void> {
  await send(`/api/admin/users/${id}`, { method: "DELETE" });
}

/** ADR 0046 section 5: what GET /api/admin/security says; never a password, key, token, role name or path. */
export type SecurityState = "OK" | "ACT" | "UNKNOWN";

/** One state as the page uses it: `unrecognised` is a state this client has no words for (shown as UNKNOWN + `security.unknownState`). */
export interface SecurityItem<S extends string = SecurityState> {
  state: S;
  unrecognised: boolean;
}

export interface Security {
  loginRole: SecurityItem;
  backup: SecurityItem & { lastAt: string | null };
  /** Today only NOT_AVAILABLE has words; ADR 0046 section 3 adds OK | ACT and `adminsWithout` later. */
  secondFactor: SecurityItem<"NOT_AVAILABLE" | "UNKNOWN"> & { admins: number | null };
  version: string | null;
}

const STATES: readonly string[] = ["OK", "ACT", "UNKNOWN"];

function item<S extends string>(raw: unknown, known: readonly string[], fallback: S): SecurityItem<S> {
  return typeof raw === "string" && known.includes(raw)
    ? { state: raw as S, unrecognised: false }
    : { state: fallback, unrecognised: true };
}

const obj = (v: unknown): Record<string, unknown> => (typeof v === "object" && v !== null ? (v as Record<string, unknown>) : {});

/** 200; 401 UNAUTHENTICATED, 403 ADMIN_REQUIRED, 404 AUTH_DISABLED. A state this client does not know becomes UNKNOWN (`unrecognised`). */
export async function getSecurity(): Promise<Security> {
  const res = await send("/api/admin/security", { cache: "no-store" });
  const body = obj(await res.json());
  const login = obj(body.loginRole);
  const backup = obj(body.backup);
  const second = obj(body.secondFactor);
  return {
    loginRole: item(login.state, STATES, "UNKNOWN"),
    backup: { ...item(backup.state, STATES, "UNKNOWN"), lastAt: typeof backup.lastAt === "string" ? backup.lastAt : null },
    secondFactor: {
      ...item(second.state, ["NOT_AVAILABLE"], "UNKNOWN" as const),
      admins: typeof second.admins === "number" ? second.admins : null,
    },
    version: typeof body.version === "string" ? body.version : null,
  };
}

/** The address the page was opened at (a function so a test can stand in for the browser's location, which jsdom does not let it change). */
export const pageHref = (): string => window.location.href;

/**
 * The Verbinding item (ADR 0046 section 1.5), decided on the client from the address the page was opened at: https is OK;
 * the server's own host (localhost, 127.0.0.1, [::1]) cannot say how others arrive, so UNKNOWN; anything else ACT.
 */
export function httpsState(url: URL): SecurityState {
  if (url.protocol === "https:") return "OK";
  return ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname) ? "UNKNOWN" : "ACT";
}

/** 204: the user is logged out everywhere and must choose a password at next login. */
export async function resetUserPassword(id: number, initialPassword: string): Promise<void> {
  await send(`/api/admin/users/${id}/password`, json("PUT", { initialPassword }));
}
