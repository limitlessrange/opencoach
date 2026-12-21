// The all-spots row of the Vandaag check-in card (design v5 §13.5 "All sore spots in one tap", BL-264), with no screen in it: when it
// stands, who is one of "all", what it shows of the spots, which spots a tap answers and where the page goes when it opens. The row has
// no answer of its own and sends no request of its own: a tap in it is a tap on every spot's track, through the day's queue
// (`CheckinSaver`). The app's twin is `AllSpotsRow.kt`.
import type { BodyAnswer } from "@/lib/api";
import type { SaverView } from "@/lib/checkinSaver";

/** Three or more asked spots without an answer at the start of the visit. */
export const MIN_SPOTS = 3;

/** The no-break space: a number never stands alone at the end or start of a line (§13.5 rulings, "the number is bound to one neighbour"). */
export const NBSP = String.fromCharCode(0xa0);

/** The visit STARTED with `dueAtStart` asked spots without an answer, three or more, and is not the "Wijzig" form. */
export const allSpotsStands = (dueAtStart: number, expanded: boolean): boolean => !expanded && dueAtStart >= MIN_SPOTS;

/**
 * "All": the spots of the card that have their mark and day (`candidates`: key and whether it has them; a name-only row has not),
 * without the ones that left "all" (refused for good at the last tap in the row). A spot held in from another screen joins.
 */
export const allMembers = (candidates: ReadonlyArray<readonly [string, boolean]>, leftAll: ReadonlySet<string>): string[] =>
  candidates.filter(([key, full]) => full && !leftAll.has(key)).map(([key]) => key);

/** The spots refused for good when the row is tapped: from that tap they are not one of "all" any more and the number goes down. */
export const leavingAt = (view: SaverView): Set<string> => new Set(Object.keys(view.tracks).filter((id) => view.tracks[id].kind === "refused"));

export type AllLine = { kind: "once" | "saved" | "failed"; n: number };
export interface AllSpotsState {
  /** The word selected in the row (null = none). */
  selected: BodyAnswer | null;
  line: AllLine;
}

const wordOf = (view: SaverView, id: string): BodyAnswer | undefined => {
  const v = view.picked[id];
  return typeof v === "string" ? v : undefined;
};

/**
 * What the row shows: a word is selected exactly when every one of `members` shows that word; the line follows the state table. A spot
 * not stored (failed, being sent again, or refused) is "not stored"; one under way keeps "one tap for all" until every answer is in.
 */
export function allSpotsState(members: readonly string[], view: SaverView): AllSpotsState {
  const words = members.map((id) => wordOf(view, id));
  const first = words[0];
  const selected = first !== undefined && words.every((w) => w === first) ? first : null;
  const n = members.length;
  const kind = (id: string) => view.tracks[id]?.kind;
  const failed = members.filter((id) => kind(id) === "failed" || kind(id) === "refused").length;
  const underWay = members.some((id) => kind(id) === "pending");
  // The line waits for every save: "not saved" comes only when no spot is still under way.
  if (failed > 0 && !underWay) return { selected, line: { kind: "failed", n: failed } };
  if (selected !== null && members.every((id) => kind(id) === "saved")) return { selected, line: { kind: "saved", n } };
  return { selected, line: { kind: "once", n } };
}

/**
 * The spots a tap on `word` answers: every one of `members`, also one with another answer. A spot that already shows `word` with
 * nothing wrong (stored, or under way with it) is left as it is; a failed one is sent again.
 */
export const allTargets = (members: readonly string[], view: SaverView, word: BodyAnswer): string[] =>
  members.filter((id) => !(wordOf(view, id) === word && view.tracks[id]?.kind !== "failed"));

/** The four lines whose room the row's line keeps: the tallest of them, since the answers stand under it and never move (§13.5 rulings). */
export const allReserve = (n: number): AllLine[] => [
  { kind: "once", n },
  { kind: "saved", n },
  { kind: "failed", n },
  { kind: "failed", n: 1 },
];

/** A spot tapped from the row keeps its own line silent: after a tap in the row only the row's line speaks. */
export const isSilent = (id: string, quiet: ReadonlySet<string>): boolean => quiet.has(id);

/**
 * The number is bound to ONE neighbour with a no-break space: the word before it, or the word after it when it starts the line. Never
 * both, so a long line can still break before the pair and after it.
 */
export function bindNumber(text: string, n: number): string {
  const words = text.split(" ");
  const at = words.indexOf(String(n));
  if (at < 0 || words.length < 2) return text;
  if (at === 0) return words[0] + NBSP + words.slice(1).join(" ");
  return words.slice(0, at - 1).join(" ") + (at > 1 ? " " : "") + words[at - 1] + NBSP + words.slice(at).join(" ");
}

/**
 * How far the page moves up when the spots open, so that the row (with one or two spots: the first spot) with its answers stands at least
 * `margin` above the bottom bar (`bottomClear`: the room the phone dock takes, 0 where there is none). Never so far that its top leaves
 * the page. At large text (`titleToTop`) the title comes to the top instead. All in pixels of the viewport; 0 = stays.
 */
export function scrollDelta(rowTop: number, rowBottom: number, viewport: number, bottomClear: number, margin: number, titleToTop: boolean): number {
  if (titleToTop) return Math.max(0, rowTop - margin);
  const over = rowBottom - (viewport - bottomClear - margin);
  return Math.max(0, Math.min(over, rowTop - margin));
}
