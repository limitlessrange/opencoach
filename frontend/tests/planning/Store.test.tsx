// ADR 0051 section 6.1 and H4/H6/H9: the contract in lib/api.ts and the one owner of the answer in lib/functions.ts.
import { act } from "@testing-library/react";
import { beforeEach, describe, expect, it } from "vitest";
import { getFunctions, putPlanning, putPlanningAsked } from "@/lib/api";
import { keepFriday, keptFriday } from "@/lib/planning";
import { lastFunctionsView, refreshFunctions, resetFunctions, retryPlanning, savePlanning } from "@/lib/functions";
import { json, problem, serve } from "../week/fixtures";
import { askView, noView, server, weekOffView, withoutPlanning, withPlanning, writes, yesView } from "./harness";

beforeEach(() => localStorage.clear());

describe("the contract of `planning` (6.1)", () => {
  it("a valid planning is kept as the server sent it; `paused` is not read in step 1", async () => {
    serve({ "GET /api/functions": json({ ...askView(), planning: { ...askView().planning, paused: true } }) });
    const v = await getFunctions();
    expect(v.planning).toEqual({ ...askView().planning, paused: true });
  });

  it("a server without `planning` (older) gives undefined", async () => {
    serve({ "GET /api/functions": json(withoutPlanning(askView())) });
    expect((await getFunctions()).planning).toBeUndefined();
  });

  it("an odd `planning` (wrong types, null) gives undefined, never a half question", async () => {
    for (const odd of [null, "x", { on: "yes", chosen: true, ask: true, nextOn: "2027-01-10" }, { on: true, chosen: true, ask: true }, { on: true, chosen: true, ask: 1, nextOn: "d" }]) {
      serve({ "GET /api/functions": json({ ...askView(), planning: odd }) });
      expect((await getFunctions()).planning, JSON.stringify(odd)).toBeUndefined();
    }
  });

  it("PUT planning sends {on}; PUT planning/asked sends {friday}", async () => {
    const s = server(askView());
    await putPlanning(true);
    await putPlanningAsked("2027-01-08");
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":true}', '/api/functions/planning/asked {"friday":"2027-01-08"}']);
  });
});

describe("the one owner of the answer (H4, H6)", () => {
  it("sends nothing and keeps no tap when the last answer had no `planning` (an older server)", async () => {
    const s = server(withoutPlanning(askView()));
    await refreshFunctions();
    await savePlanning(true);
    expect(writes(s.state)).toEqual([]);
  });

  it("a read that failed after a good one still lets the tap out (the last good answer knew `planning`)", async () => {
    const state = { view: askView(), puts: [] as { path: string; body: unknown }[], held: [] };
    let reads = 0;
    serve({
      "GET /api/functions": () => (++reads === 1 ? json(state.view) : problem(500, "INTERNAL_ERROR")),
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return json(state.view);
      },
    });
    await refreshFunctions();
    await refreshFunctions();
    expect(lastFunctionsView()).toBeNull();
    await savePlanning(true);
    expect(writes(state)).toEqual(['/api/functions/planning {"on":true}']);
  });

  it("the newest tap wins: an older tap's late answer does not write the state", async () => {
    const s = server(askView());
    await refreshFunctions();
    const held: ((ok: boolean) => void)[] = [];
    serve({
      "GET /api/functions": () => json(s.state.view),
      "PUT /api/functions/planning": (body) => {
        const on = (body as { on: boolean }).on;
        return new Promise<Response>((res) => held.push((ok) => res(ok ? json(withPlanning(askView(), { on, chosen: true, ask: false })) : problem(500, "INTERNAL_ERROR"))));
      },
    });
    let first!: Promise<void>;
    let second!: Promise<void>;
    await act(async () => {
      first = savePlanning(true);
      second = savePlanning(false);
    });
    const { planningTapNow } = await tapNow();
    expect(planningTapNow?.on).toBe(false);
    await act(async () => {
      held[1](true);
      await second;
      held[0](false); // the older tap fails late: it must not turn the newest tap's 'done' into 'failed'
      await first;
    });
    expect((await tapNow()).planningTapNow).toMatchObject({ on: false, state: "done" });
  });

  it("'Opnieuw' sends the same tap again", async () => {
    let fail = true;
    const s = server(askView(), {
      "PUT /api/functions/planning": (body) => {
        if (fail) return problem(500, "INTERNAL_ERROR");
        const on = (body as { on: boolean }).on;
        return json({ ...askView(), planning: { ...askView().planning, on, chosen: true, ask: false } });
      },
    });
    await refreshFunctions();
    await savePlanning(true);
    expect((await tapNow()).planningTapNow?.state).toBe("failed");
    fail = false;
    await retryPlanning();
    expect((await tapNow()).planningTapNow).toMatchObject({ on: true, state: "done" });
    void s;
  });

  it("with Weekplan off the tap is marked: the 200 turns both on (H4)", async () => {
    server(weekOffView());
    await refreshFunctions();
    await savePlanning(true);
    expect((await tapNow()).planningTapNow?.weekWasOff).toBe(true);
  });

  it("log-out (resetFunctions) clears the tap and the kept Friday (H9)", async () => {
    server(yesView());
    await refreshFunctions();
    await savePlanning(false);
    keepFriday("2027-01-08");
    expect(keptFriday()).toBe("2027-01-08");
    resetFunctions();
    expect(keptFriday()).toBeNull();
    expect((await tapNow()).planningTapNow).toBeNull();
    const s2 = server(noView());
    await savePlanning(true); // nothing known after the reset: nothing sent
    expect(writes(s2.state)).toEqual([]);
  });
});

import { useFunctions } from "@/lib/functions";
import { renderHook } from "@testing-library/react";

async function tapNow() {
  const { result } = renderHook(() => useFunctions());
  return { planningTapNow: result.current.planningTap };
}
