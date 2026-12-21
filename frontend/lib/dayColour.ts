// v5 §4 day colour (docs/design/v5/system.md): the Today hero is coloured by the readiness call. Pure mapping, no colours
// here: the hero carries `data-day` and app/globals.css + components/status/status.css resolve the `--day-*` roles.

/** The four states of the stair, in its order: Rustdag (1), Rustige dag (2), Gewone dag (3), Goed om te gaan (4). */
export type DayState = "rust" | "rustig" | "gewoon" | "goed";

const BY_STEP: readonly DayState[] = ["rust", "rustig", "gewoon", "goed"];

/**
 * The hero's day state from the stair step it shows. The step is the server's call as an ordinal (`Status.verdict.step`,
 * api.ts: REST 1, EASY 2, NORMAL 3, GO 4; null when `call.level` is null), and `stair()` (lib/status.ts) / `checkinVerdict`
 * (lib/checkinVerdict.ts) turn it into 0 for every "no advice yet" case (night pending, INSUFFICIENT_DATA, learning).
 * Returns null for those: the hero then stays neutral (`surface`), never a guessed colour.
 */
export function dayState(step: number | null | undefined): DayState | null {
  return step != null && Number.isInteger(step) && step >= 1 && step <= 4 ? BY_STEP[step - 1] : null;
}
