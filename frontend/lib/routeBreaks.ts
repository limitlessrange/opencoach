/**
 * Where the line of a drawn route is broken (ADR 0046 section 2.4): a route cut halfway has a hole around the home, and the line must not run straight
 * over it. Index i in the answer means "no line between point i and point i+1". Two points whose `t` differs more than the larger of 20 s and 3 times the
 * median step of the route (an even number of steps: the lower of the two in the middle) are not joined. Cases: docs/adr/0046-fixtures/route-breaks.json.
 */
export function routeBreaks(t: readonly number[]): number[] {
  if (t.length < 3) return [];
  const steps = t.slice(1).map((v, i) => v - t[i]);
  const sorted = [...steps].sort((a, b) => a - b);
  const median = sorted[Math.floor((sorted.length - 1) / 2)];
  const limit = Math.max(20, 3 * median);
  const out: number[] = [];
  steps.forEach((s, i) => {
    if (s > limit) out.push(i);
  });
  return out;
}
