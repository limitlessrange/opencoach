// ADR 0051 section 8.3 "Older answers" and H22: `useWeekToday` numbers every read, tap and answer that sets a week; an answer with an older number
// is dropped. Here nothing reads by itself but the hook, and the test decides when each answer lands (the order is the subject).
import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useWeekToday, type WeekLanding } from "@/components/week/useWeek";
import type { WeekResponse } from "@/lib/api";
import { announceRefresh } from "@/lib/refresh";
import { json, serve } from "../week/fixtures";
import { setHidden, settle, weekFixture } from "./weekHarness";

const w01 = (): WeekResponse => ({ ...weekFixture("none"), week: "2027-W01", from: "2027-01-04", to: "2027-01-10", view: "NONE", draft: null, days: [] });
const w02 = (name: "open" | "taken" | "skipped") => weekFixture(name);

type Ask = { path: string; answer: (r: Response | Error) => Promise<void> };
/** Every GET /api/week waits in `asks`, in the order in which it was sent. */
function gate() {
  const asks: Ask[] = [];
  const route = (_b: unknown, path: string) =>
    new Promise<Response>((res, rej) =>
      asks.push({
        path,
        answer: async (r) => {
          await act(async () => (r instanceof Error ? rej(r) : res(r)));
          await settle(1);
        },
      }),
    );
  serve({ "GET /api/week": route, "GET /api/week?week=2027-W02": route });
  return asks;
}
function open() {
  const landings: WeekLanding[] = [];
  const h = renderHook(() => {
    const plan = useWeekToday();
    return plan;
  });
  h.result.current.onLand((l) => landings.push(l));
  return { ...h, landings };
}
const comeBack = async () => {
  await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
  await settle(1);
};

beforeEach(() => setHidden(false));
afterEach(() => vi.unstubAllGlobals());

describe("useWeekToday: one counter", () => {
  it("both weeks land together; the first read is a front read", async () => {
    const asks = gate();
    const { result, landings } = open();
    expect(result.current.ready).toBe(false);
    await asks[0].answer(json(w01()));
    expect(result.current.week).toBeNull();
    await asks[1].answer(json(w02("open")));
    expect(asks.map((a) => a.path)).toEqual(["/api/week", "/api/week?week=2027-W02"]);
    expect([result.current.week?.week, result.current.next?.week, result.current.ready]).toEqual(["2027-W01", "2027-W02", true]);
    expect(landings.map((l) => [l.front, l.nextRead])).toEqual([[true, true]]);
  });

  it("an old read that lands after accept is dropped, and asked again because no newer one is on its way", async () => {
    const asks = gate();
    const { result, landings } = open();
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    act(() => void result.current.reread()); // sent before the tap
    act(() => result.current.mark());
    act(() => result.current.setWeek(w02("taken"))); // the answer of accept
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("open"))); // what the old read saw
    expect(result.current.next?.message?.state).toBe("TAKEN");
    expect(asks).toHaveLength(5); // sent again
    await asks[4].answer(json(w01()));
    await asks[5].answer(json(w02("taken")));
    expect(result.current.next?.message?.state).toBe("TAKEN");
    expect(landings).toHaveLength(2);
  });

  it("a read sent before a tap does not land while the tap's call runs either", async () => {
    const asks = gate();
    const { result, landings } = open();
    act(() => result.current.mark());
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    expect(result.current.week).toBeNull();
    expect(landings).toHaveLength(0);
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("open")));
    expect(landings.map((l) => l.front)).toEqual([true]); // still the read of opening the page
  });

  it("the older of two reads that lands last changes nothing and is not asked again", async () => {
    const asks = gate();
    const { result } = open();
    await asks[0].answer(json(w01()));
    act(() => void result.current.reread());
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("taken")));
    await asks[1].answer(json(w02("open")));
    expect(result.current.next?.message?.state).toBe("TAKEN");
    expect(asks).toHaveLength(4);
  });

  it("an older read that lands first stands until the newer one", async () => {
    const asks = gate();
    const { result } = open();
    await asks[0].answer(json(w01()));
    act(() => void result.current.reread());
    await asks[1].answer(json(w02("open")));
    expect(result.current.next?.message?.state).toBe("OPEN");
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("taken")));
    expect(result.current.next?.message?.state).toBe("TAKEN");
  });

  it("`setWeek` stores a week as the week it names; one that is neither of the two is not drawn", async () => {
    const asks = gate();
    const { result } = open();
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    act(() => result.current.setWeek(w02("taken")));
    expect(result.current.week?.week).toBe("2027-W01");
    expect(result.current.next?.message?.state).toBe("TAKEN");
    act(() => result.current.setWeek({ ...w01(), view: "ACCEPTED" }));
    expect(result.current.week?.view).toBe("ACCEPTED");
    expect(result.current.next?.message?.state).toBe("TAKEN");
    act(() => result.current.setWeek({ ...w01(), week: "2027-W09" }));
    expect([result.current.week?.week, result.current.next?.week]).toEqual(["2027-W01", "2027-W02"]);
  });

  it("only next week fails: this week lands, the old next week stays, and the landing says that it was not read", async () => {
    const asks = gate();
    const { result, landings } = open();
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    act(() => void result.current.reread());
    await asks[2].answer(json({ ...w01(), view: "ACCEPTED" }));
    await asks[3].answer(new Error("network"));
    expect(result.current.week?.view).toBe("ACCEPTED");
    expect(result.current.next?.message?.state).toBe("OPEN");
    expect(landings[1].nextRead).toBe(false);
  });

  it("the first read fails: ready, nothing to draw, silent", async () => {
    const asks = gate();
    const { result, landings } = open();
    await asks[0].answer(new Error("network"));
    expect([result.current.week, result.current.ready]).toEqual([null, true]);
    expect(landings).toHaveLength(0);
  });
});

describe("useWeekToday: when it reads (H22)", () => {
  it("coming back reads both weeks, as a front read that shares its request with an announcement of that moment; a hidden tab reads nothing", async () => {
    const asks = gate();
    const { landings } = open();
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    setHidden(true);
    await comeBack();
    expect(asks).toHaveLength(2);
    setHidden(false);
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      announceRefresh(["week"]);
    });
    expect(asks).toHaveLength(3);
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("taken")));
    expect(asks).toHaveLength(4);
    expect(landings.slice(1).map((l) => l.front)).toEqual([true, false]); // one request, two callers: the front one may put the message in
  });

  it("an announced read by itself is not a front read", async () => {
    const asks = gate();
    const { landings } = open();
    await asks[0].answer(json(w01()));
    await asks[1].answer(json(w02("open")));
    act(() => announceRefresh(["week"]));
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("open")));
    expect(landings.map((l) => l.front)).toEqual([true, false]);
  });

  it("a plain read that overtakes a front read takes over its right to put the message in", async () => {
    const asks = gate();
    const { landings, result } = open();
    await asks[0].answer(json(w01()));
    act(() => void result.current.reread()); // a check-in was saved while the page still opened
    await asks[2].answer(json(w01()));
    await asks[3].answer(json(w02("open")));
    expect(landings.map((l) => l.front)).toEqual([true]);
  });

  it("after the page has gone: an answer lands nowhere, no request follows, and coming back reads nothing", async () => {
    const asks = gate();
    const heard = vi.spyOn(document, "addEventListener");
    const gone = vi.spyOn(document, "removeEventListener");
    const listeners = (spy: typeof heard | typeof gone) => spy.mock.calls.filter(([type]) => type === "visibilitychange").map(([, f]) => f);
    const { unmount, result, landings } = open();
    const { reread } = result.current;
    unmount();
    expect(listeners(heard)).toHaveLength(2); // the reads and the clock
    expect(listeners(gone)).toEqual(expect.arrayContaining(listeners(heard)));
    vi.restoreAllMocks();
    await asks[0].answer(json(w01()));
    expect(asks).toHaveLength(2); // the second half of the read that ran
    await asks[1].answer(json(w02("open")));
    await reread();
    await comeBack();
    expect(asks).toHaveLength(2);
    expect(landings).toEqual([]);
  });
});
