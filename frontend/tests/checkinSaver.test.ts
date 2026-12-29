// v5 §13.5 "Saving, both clients": the order of saves, the selection and "Meegenomen" as a state machine, with no screen.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { checkinQueue, CheckinSaver, forgetCheckinQueue, peekCheckinQueue, readStarted } from "@/lib/checkinSaver";

/** A server that answers when the test says so; `sent` is what it received, in order. */
function setup(initial: Record<string, number | "SAME" | "BETTER" | "WORSE" | "GONE"> = {}, ids = ["energy"]) {
  const sent: { id: string; value: unknown }[] = [];
  const open: { resolve: () => void; reject: () => void }[] = [];
  const reread = vi.fn(() => Promise.resolve(true));
  const saver = new CheckinSaver(
    initial,
    (id, value) => {
      sent.push({ id, value });
      return new Promise<void>((resolve, reject) => open.push({ resolve, reject: () => reject(new Error("500")) }));
    },
    1200,
  );
  saver.setEnv({ ids: () => ids, reread, canComplete: () => true });
  const detach = saver.attach();
  const flush = () => vi.advanceTimersByTimeAsync(0);
  return {
    saver,
    sent,
    reread,
    detach,
    ok: async (i: number) => {
      open[i].resolve();
      await flush();
    },
    fail: async (i: number) => {
      open[i].reject();
      await flush();
    },
    view: () => saver.getView(),
  };
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("CheckinSaver (v5 §13.5 Saving, both clients)", () => {
  it("one request per track at a time; of the taps that wait only the last is sent", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.saver.tap("energy", 3);
    t.saver.tap("energy", 4);
    expect(t.sent.map((x) => x.value)).toEqual([2]);
    expect(t.view().picked.energy).toBe(4);
    await t.ok(0);
    expect(t.sent.map((x) => x.value)).toEqual([2, 4]);
    await t.ok(1);
    expect(t.view().tracks.energy).toEqual({ kind: "saved" });
    expect(t.view().picked.energy).toBe(4);
  });

  it("two tracks save side by side", () => {
    const t = setup({}, ["energy", "knee"]);
    t.saver.tap("energy", 2);
    t.saver.tap("knee", "SAME");
    expect(t.sent).toHaveLength(2);
  });

  it("the older answer fails, the newer waiting tap is sent and decides", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.saver.tap("energy", 3);
    await t.fail(0);
    expect(t.sent.map((x) => x.value)).toEqual([2, 3]);
    expect(t.view().picked.energy).toBe(3);
    expect(t.view().tracks.energy).toEqual({ kind: "pending" });
    await t.ok(1);
    expect(t.view().tracks.energy).toEqual({ kind: "saved" });
  });

  it("the older answer lands, the newer one fails: the selection is the stored answer, the failure names the newer", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.saver.tap("energy", 3);
    await t.ok(0);
    await t.fail(1);
    expect(t.view().picked.energy).toBe(2);
    expect(t.view().tracks.energy).toMatchObject({ kind: "failed", value: 3, retrying: false });
  });

  it("a first answer that fails leaves no selection; Opnieuw sends it again in place and a second failure keeps the line", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    await t.fail(0);
    expect(t.view().picked.energy).toBeUndefined();
    t.saver.retry("energy");
    expect(t.view().tracks.energy).toMatchObject({ kind: "failed", value: 2, retrying: true });
    t.saver.retry("energy"); // not usable while it sends
    expect(t.sent).toHaveLength(2);
    await t.fail(1);
    expect(t.view().tracks.energy).toMatchObject({ kind: "failed", value: 2, retrying: false });
  });

  it("the re-read starts 1.2 s after the LAST tap on any track, and a tap restarts the wait", async () => {
    const t = setup({}, ["energy", "knee"]);
    t.saver.tap("energy", 2);
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(1000);
    t.saver.tap("knee", "SAME");
    await t.ok(1);
    await vi.advanceTimersByTimeAsync(1100);
    expect(t.reread).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(200);
    expect(t.reread).toHaveBeenCalledTimes(1);
  });

  it("the re-read never starts while a save is under way: it follows the answer", async () => {
    const t = setup({}, ["energy", "knee"]);
    t.saver.tap("energy", 2);
    await t.ok(0);
    t.saver.tap("knee", "SAME");
    await vi.advanceTimersByTimeAsync(5000);
    expect(t.reread).not.toHaveBeenCalled();
    await t.ok(1);
    expect(t.reread).toHaveBeenCalledTimes(1);
    await flushAll();
    expect(t.view().complete).toBe(true);
  });

  it("'Meegenomen' only when every question is stored and nothing failed", async () => {
    const t = setup({}, ["energy", "knee"]);
    t.saver.tap("energy", 2);
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(false); // the knee was never answered
    t.saver.tap("knee", "SAME");
    await t.fail(1);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(false); // failed
    t.saver.retry("knee");
    await t.ok(2);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(true);
  });

  it("a tap after 'Meegenomen' clears it at once, also while the re-read is under the way", async () => {
    const t = setup();
    let land: (ok: boolean) => void = () => undefined;
    t.reread.mockImplementation(() => new Promise<boolean>((r) => (land = r)));
    t.saver.tap("energy", 2);
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(1300);
    t.saver.tap("energy", 3); // while the re-read runs
    land(true);
    await flushAll();
    expect(t.view().complete).toBe(false); // that re-read did not cover the new tap
    await t.ok(1);
    await vi.advanceTimersByTimeAsync(1300);
    land(true);
    await flushAll();
    expect(t.view().complete).toBe(true); // the re-read after the last tap does
  });

  it("a tap after 'Meegenomen' takes it away at once; a failure after it shows the failed track", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(true);
    t.saver.tap("energy", 3);
    expect(t.view().complete).toBe(false);
    await t.fail(1);
    expect(t.view().complete).toBe(false);
    expect(t.view().tracks.energy).toMatchObject({ kind: "failed", value: 3 });
  });

  it("nothing says 'Meegenomen' where the call is the check-in itself", async () => {
    const t = setup();
    t.saver.setEnv({ ids: () => ["energy"], reread: t.reread, canComplete: () => false });
    t.saver.tap("energy", 2);
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(false);
  });

  it("leaving the card keeps the queue: the waiting tap is sent, the answer is stored, the re-read still happens once, and coming back shows it", async () => {
    const t = setup();
    t.saver.tap("energy", 2); // "Moe", slow line
    t.saver.tap("energy", 3); // "Oké" waits
    t.detach();
    await t.ok(0);
    expect(t.sent.map((x) => x.value)).toEqual([2, 3]); // the last answer is not lost
    await t.ok(1);
    await vi.advanceTimersByTimeAsync(1300);
    expect(t.reread).not.toHaveBeenCalled(); // no card to show it: it stays due
    const back = t.saver.attach();
    expect(t.reread).toHaveBeenCalledTimes(1);
    expect(t.view().tracks.energy).toEqual({ kind: "saved" });
    expect(t.view().picked.energy).toBe(3);
    back();
  });

  it("leaving within 1.2 s after a tap: the status is still re-read, once, when the card is back", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    await t.ok(0);
    t.detach();
    await vi.advanceTimersByTimeAsync(6000);
    expect(t.reread).not.toHaveBeenCalled();
    t.saver.attach();
    expect(t.reread).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(5000);
    expect(t.reread).toHaveBeenCalledTimes(1);
  });

  it("leaving and coming back while a request runs: a new tap waits, never two requests for one track at the same time", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.detach();
    t.saver.attach(); // the same saver: the day's queue
    t.saver.tap("energy", 3);
    expect(t.sent.map((x) => x.value)).toEqual([2]);
    await t.ok(0);
    expect(t.sent.map((x) => x.value)).toEqual([2, 3]);
  });

  it("a newer served status fills only the tracks with no tap, save or failure of their own", async () => {
    const t = setup({}, ["energy", "knee", "hip"]);
    t.saver.tap("energy", 2);
    t.saver.serve({ energy: 5, knee: "BETTER" }, readStarted());
    expect(t.view().picked).toEqual({ energy: 2, knee: "BETTER" }); // the own tap stays, the spot answered elsewhere shows
    t.saver.tap("hip", "SAME");
    await t.ok(0);
    await t.ok(1);
    await vi.advanceTimersByTimeAsync(1300);
    expect(t.view().complete).toBe(true); // knee counts as stored: "Meegenomen" can still come
  });

  it("a discarded queue (a new day, a log-out) sends nothing that waits and shows nothing", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.saver.tap("energy", 3);
    t.saver.discard();
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(2000);
    expect(t.sent.map((x) => x.value)).toEqual([2]);
    expect(t.view().picked).toEqual({});
    expect(t.view().tracks).toEqual({});
    expect(t.reread).not.toHaveBeenCalled();
  });

  it("the day's queue is the same saver for the same day, a new one for another day, and none after forgetCheckinQueue", () => {
    const make = () => new CheckinSaver({}, () => Promise.resolve(), 1200);
    const a = checkinQueue("2026-12-16", make);
    expect(checkinQueue("2026-12-16", make)).toBe(a);
    const b = checkinQueue("2026-12-17", make);
    expect(b).not.toBe(a);
    forgetCheckinQueue();
    expect(checkinQueue("2026-12-17", make)).not.toBe(b);
  });

  it("on the server (no window) the queue is a fresh saver every time, never the shared one", () => {
    const make = () => new CheckinSaver({}, () => Promise.resolve(), 1200);
    vi.stubGlobal("window", undefined);
    const a = checkinQueue("2026-12-16", make);
    expect(checkinQueue("2026-12-16", make)).not.toBe(a);
    expect(peekCheckinQueue("2026-12-16")).toBeNull();
    vi.unstubAllGlobals();
  });

  it("a read that started BEFORE an answer was stored changes nothing for it, one that started after fills it", async () => {
    const t = setup();
    const early = readStarted(); // the status read starts ...
    t.saver.tap("energy", 3); // ... "Oké" is stored ...
    await t.ok(0);
    t.saver.serve({ energy: 2 }, early); // ... and the status lands later with "Moe"
    expect(t.view().picked.energy).toBe(3);
    t.saver.serve({ energy: 2 }, readStarted()); // a read that started after: the coach (or another device) stored "Moe"
    expect(t.view().picked.energy).toBe(2);
    expect(t.view().tracks.energy).toBeUndefined();
  });

  it("a read that started before a send left changes nothing for it, also when that send failed: it may have landed (#164)", async () => {
    const t = setup({ energy: 2 });
    const early = readStarted(); // the status read starts ...
    t.saver.tap("energy", 3); // ... the send leaves ...
    await t.fail(0); // ... and gets no good answer
    t.saver.serve({ energy: 4 }, early);
    expect(t.view().picked.energy).toBe(2);
    expect(t.view().tracks.energy).toMatchObject({ kind: "failed", value: 3 });
    t.saver.serve({ energy: 4 }, readStarted()); // a read that started after the send counts
    expect(t.view().picked.energy).toBe(4);
  });

  it("an older read never overwrites what a newer read already served, whatever order they land in", () => {
    const t = setup();
    const a = readStarted();
    const b = readStarted();
    t.saver.serve({ energy: 4 }, b);
    t.saver.serve({ energy: 2 }, a);
    expect(t.view().picked.energy).toBe(4);
  });

  it("a track with a save running or waiting takes no served answer, however new the read", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.saver.tap("energy", 3);
    t.saver.serve({ energy: 5 }, readStarted());
    expect(t.view().picked.energy).toBe(3);
    await t.ok(0);
    await t.ok(1);
    expect(t.view().picked.energy).toBe(3);
  });

  it("a failed line goes when a newer status holds another answer than was stored, and stays when it holds the stored one", async () => {
    const t = setup({ knee: "SAME" }, ["knee"]);
    t.saver.tap("knee", "WORSE");
    await t.fail(0);
    t.saver.serve({ knee: "SAME" }, readStarted()); // the stored answer: nothing new
    expect(t.view().tracks.knee).toMatchObject({ kind: "failed" });
    t.saver.serve({ knee: "BETTER" }, readStarted()); // answered elsewhere
    expect(t.view().tracks.knee).toBeUndefined();
    expect(t.view().picked.knee).toBe("BETTER");
  });

  it("'Meegenomen' looks only at the questions of this visit: a failure of a track that is not asked now does not block it", async () => {
    const t = setup({}, ["energy", "knee"]);
    t.saver.tap("knee", "SAME");
    await t.fail(0); // the knee failed ...
    t.saver.setEnv({ ids: () => ["energy"], reread: t.reread, canComplete: () => true }); // ... and is no longer asked
    t.saver.tap("energy", 2);
    await t.ok(1);
    await vi.advanceTimersByTimeAsync(1300);
    await flushAll();
    expect(t.view().complete).toBe(true);
  });

  it("a re-read that comes due while no card is on screen stays due and runs once when a card attaches", async () => {
    const t = setup();
    t.saver.tap("energy", 2);
    t.detach();
    await t.ok(0);
    await vi.advanceTimersByTimeAsync(5000);
    expect(t.reread).not.toHaveBeenCalled();
    t.saver.attach();
    expect(t.reread).toHaveBeenCalledTimes(1);
    await flushAll();
    expect(t.view().complete).toBe(true);
    t.saver.attach();
    expect(t.reread).toHaveBeenCalledTimes(1);
  });

  it("held: the tracks that are saving, waiting or failed; none once everything is stored", async () => {
    const t = setup();
    expect(t.saver.held()).toEqual([]);
    t.saver.tap("energy", 2);
    expect(t.saver.held()).toEqual(["energy"]);
    await t.ok(0);
    expect(t.saver.held()).toEqual([]);
    t.saver.tap("energy", 3);
    await t.fail(1);
    expect(t.saver.held()).toEqual(["energy"]);
  });
});

const flushAll = async () => {
  for (let i = 0; i < 5; i++) await vi.advanceTimersByTimeAsync(0);
};
