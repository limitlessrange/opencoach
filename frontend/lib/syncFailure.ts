// ADR 0048 R30: a failed refresh is remembered for the visit, in memory only (never stored), so the refresh control of every page
// shows it until the next start or a newer sync time. No imports: the session-end paths (lib/auth.ts, lib/authRedirect.ts, the login
// page) reset it without a cycle through lib/api.ts.

/** `at`: the sync time the control knew when it failed (null = never fetched). */
let failure: { at: string | null } | null = null;
const listeners = new Set<() => void>();
const publish = () => listeners.forEach((l) => l());

export const syncFailure = () => failure;
export function subscribeSyncFailure(l: () => void): () => void {
  listeners.add(l);
  return () => void listeners.delete(l);
}
export function rememberSyncFailure(at: string | null): void {
  failure = { at };
  publish();
}
/** The next start, a sign-out and a change of user (lib/auth.ts, the login page) forget it. */
export function resetSyncFailure(): void {
  if (failure === null) return;
  failure = null;
  publish();
}
