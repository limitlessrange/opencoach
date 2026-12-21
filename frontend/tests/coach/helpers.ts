import type { BodySuggestions, Exercise, PartSuggestions } from "@/lib/api";
import exercise from "../fixtures/adr0016/exercise.json";
import closed from "../fixtures/adr0016/suggestions-part-closed.json";
import suggestions from "../fixtures/adr0016/suggestions.json";
import part from "../fixtures/adr0016/suggestions-part.json";
import empty from "../fixtures/adr0016/suggestions-empty.json";

export { json, problem } from "../strength/helpers";

export const fixtures = {
  all: suggestions as unknown as BodySuggestions,
  empty: empty as unknown as BodySuggestions,
  part: part as unknown as PartSuggestions,
  closed: closed as unknown as PartSuggestions,
  exercise: exercise as unknown as Exercise,
};

/** `GET /api/body/suggestions/{part}` for a spot of the shared fixture (ADR 0016 section 5: the spot plus its held lines). */
export function partOf(partId: string): PartSuggestions {
  const spot = fixtures.all.spots.find((s) => s.part === partId);
  if (!spot) throw new Error(`no fixture spot ${partId}`);
  return { part: partId, open: true, spot, held: fixtures.all.held.filter((h) => h.part === partId) };
}

/** The same part with one exercise marked done (what a successful PUT answers). */
export function withDone(p: PartSuggestions, id: string): PartSuggestions {
  return { ...p, spot: p.spot && { ...p.spot, exercises: p.spot.exercises.map((e) => (e.id === id ? { ...e, doneToday: true } : e)) } };
}
