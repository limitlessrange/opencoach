// ADR 0049 section 3: the second step at login. The secret, the recovery codes and the password only travel in request and response bodies and live in
// component memory; nothing here stores, logs or puts them in an address.
import { ApiError } from "@/lib/api";
import { json, send } from "@/lib/auth";
import { T } from "@/lib/i18n";

export interface SecondFactor {
  on: boolean;
  since: string | null;
  recoveryCodesLeft: number;
}

const bad = (status: number) => new ApiError(T().day.api.invalidResponse, status);

/** GET /api/auth/second-factor. A 404 without a code is an older server (the caller words it with account.oldServer). */
export async function getSecondFactor(): Promise<SecondFactor> {
  const res = await send("/api/auth/second-factor", { cache: "no-store" });
  const b = (await res.json().catch(() => null)) as { on?: unknown; since?: unknown; recoveryCodesLeft?: unknown } | null;
  if (!b || typeof b.on !== "boolean" || typeof b.recoveryCodesLeft !== "number") throw bad(res.status);
  if (b.since !== null && typeof b.since !== "string") throw bad(res.status);
  return { on: b.on, since: b.since, recoveryCodesLeft: b.recoveryCodesLeft };
}

/** POST .../setup {password}: the secret and its link. 409 SECOND_FACTOR_ON, 503 SECRETS_KEY_MISSING, 401 INVALID_CREDENTIALS. */
export async function setupSecondFactor(password: string): Promise<{ secret: string; otpauthUri: string }> {
  const res = await send("/api/auth/second-factor/setup", json("POST", { password }));
  const b = (await res.json().catch(() => null)) as { secret?: unknown; otpauthUri?: unknown } | null;
  if (!b || typeof b.secret !== "string" || typeof b.otpauthUri !== "string") throw bad(res.status);
  return { secret: b.secret, otpauthUri: b.otpauthUri };
}

async function readCodes(res: Response): Promise<string[]> {
  const b = (await res.json().catch(() => null)) as { recoveryCodes?: unknown } | null;
  if (!b || !Array.isArray(b.recoveryCodes) || b.recoveryCodes.length === 0 || !b.recoveryCodes.every((c) => typeof c === "string")) throw bad(res.status);
  return b.recoveryCodes as string[];
}

/** POST .../confirm {code}: turns the second step on and answers the ten recovery codes, once. */
export async function confirmSecondFactor(code: string): Promise<string[]> {
  return readCodes(await send("/api/auth/second-factor/confirm", json("POST", { code })));
}

/** POST .../recovery-codes {password, code}: new codes; the old ones stop working. */
export async function newRecoveryCodes(password: string, code: string): Promise<string[]> {
  return readCodes(await send("/api/auth/second-factor/recovery-codes", json("POST", { password, code })));
}

/** POST .../off {password, code}: 204. */
export async function turnOffSecondFactor(password: string, code: string): Promise<void> {
  await send("/api/auth/second-factor/off", json("POST", { password, code }));
}

/**
 * What the code field sends: spaces and dashes are dropped and letters are upper case; a recovery code (16 characters) also reads O as 0 and I or L
 * as 1, as the server does. Six digits stay as they are.
 */
export function normalizeCode(raw: string): string {
  const s = raw.replace(/[\s-]/g, "").toUpperCase();
  return s.length === 16 ? s.replace(/O/g, "0").replace(/[IL]/g, "1") : s;
}

/** "GEZDGNBV..." -> ["GEZD", "GNBV", ...]: the key in groups of four, to read and to type. */
export function groupsOfFour(key: string): string[] {
  return key.match(/.{1,4}/g) ?? [];
}

/** The recovery codes as the saved file holds them: one per line. */
export const codesFileText = (codes: string[]): string => `${codes.join("\n")}\n`;
export const CODES_FILE = "opencoach-herstelcodes.txt";

/** The one place that saves a text as a file (a click on a link to a blob, then the blob is let go). A seam for tests. */
export const fileSaver = {
  save(name: string, text: string): void {
    const url = URL.createObjectURL(new Blob([text], { type: "text/plain;charset=utf-8" }));
    const a = document.createElement("a");
    a.href = url;
    a.download = name;
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },
};

/** Copies a text where the browser allows it (a secure page); false when there is no clipboard or it refused. */
export async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}
export const canCopy = (): boolean => typeof navigator !== "undefined" && typeof navigator.clipboard?.writeText === "function";
