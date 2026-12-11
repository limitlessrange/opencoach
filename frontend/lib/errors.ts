import { ApiError } from "@/lib/api";
import { T } from "@/lib/i18n";

/**
 * The "cannot reach the backend" sentence in the language of the last {@link plainError}. A live binding, kept current
 * by plainError, so `plainError(e, "") === UNREACHABLE` still tells the unreachable case apart after a language switch.
 */
export let UNREACHABLE = unreachableNow();

/**
 * Reading the dictionary when this module is first evaluated is a race: the active language is loaded lazily
 * (`loadDictionary`), so an import chain can evaluate before it is registered ("Dictionary "nl" is not loaded yet", seen
 * in `next dev --webpack`). Until it is, the binding is "" (matches no sentence); plainError sets it before anything compares.
 */
function unreachableNow(): string {
  try {
    return T().day.errors.unreachable;
  } catch {
    return "";
  }
}

/**
 * One plain sentence for a failed call, never a raw status or "Network error": the unreachable case (no status, or a
 * 502 from the proxy) is told apart from a server answer. `fallback` says what could not be done ("Could not save.").
 */
export function plainError(error: unknown, fallback: string): string {
  UNREACHABLE = unreachableNow();
  const status = error instanceof ApiError ? error.status : null;
  // Before a dictionary exists there is no unreachable sentence; never hand back an empty message (V5-1 review).
  return (status === null || status === 502) && UNREACHABLE !== "" ? UNREACHABLE : fallback;
}

/** A page that could not load: like {@link plainError}, and the unreachable case also says what to do about it. */
export function loadError(error: unknown, fallback: string): string {
  const text = plainError(error, fallback);
  return text === UNREACHABLE ? `${text} ${T().day.errors.hint}` : text;
}
