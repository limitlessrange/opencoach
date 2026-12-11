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

/** 204: the user is logged out everywhere and must choose a password at next login. */
export async function resetUserPassword(id: number, initialPassword: string): Promise<void> {
  await send(`/api/admin/users/${id}/password`, json("PUT", { initialPassword }));
}
