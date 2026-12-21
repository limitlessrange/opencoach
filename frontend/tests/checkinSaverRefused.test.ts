// v5 §13.5 "Refused for good": a 409 NO_FOLLOW_UP is a Refused track (not held, no "Opnieuw"); any other failure stays Failed.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api";
import { CheckinSaver, isRefused } from "@/lib/checkinSaver";

function setup(initial: Record<string, "SAME" | "BETTER" | "WORSE" | "GONE" | number> = {}) {
  const sent: { id: string; value: unknown }[] = [];
  const open: { resolve: () => void; reject: (e: unknown) => void }[] = [];
  const reread = vi.fn(() => Promise.resolve(true));
  const saver = new CheckinSaver(
    initial,
    (id, value) => {
      sent.push({ id, value });
      return new Promise<void>((resolve, reject) => open.push({ resolve, reject }));
    },
    1200,
    isRefused,
  );
  saver.setEnv({ ids: () => ["knee"], reread, canComplete: () => true });
  saver.attach();
  const flush = () => vi.advanceTimersByTimeAsync(0);
  return {
    saver,
    sent,
    reread,
    fail: async (i: number, e: unknown) => {
      open[i].reject(e);
      await flush();
    },
    ok: async (i: number) => {
      open[i].resolve();
      await flush();
    },
    track: () => saver.getView().tracks.knee,
  };
}

const refusal = () => new ApiError("409", 409, "NO_FOLLOW_UP");

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("Refused for good (v5 §13.5)", () => {
  it("isRefused: only a 409 with the code NO_FOLLOW_UP", () => {
    expect(isRefused(refusal())).toBe(true);
    expect(isRefused(new ApiError("409", 409, "SOMETHING_ELSE"))).toBe(false);
    expect(isRefused(new ApiError("500", 500, "NO_FOLLOW_UP"))).toBe(false);
    expect(isRefused(new Error("x"))).toBe(false);
  });

  it("a 409 NO_FOLLOW_UP is Refused: back to the stored word, not held, and the day's re-read is planned like a stored answer", async () => {
    const t = setup({ knee: "SAME" });
    t.saver.tap("knee", "WORSE");
    await t.fail(0, refusal());
    expect(t.track()).toEqual({ kind: "refused", value: "WORSE" });
    expect(t.saver.getView().picked.knee).toBe("SAME");
    expect(t.saver.held()).toEqual([]);
    await vi.advanceTimersByTimeAsync(1300);
    expect(t.reread).toHaveBeenCalledTimes(1);
  });

  it("any other 409 or failure stays Failed: held, with Opnieuw", async () => {
    const t = setup({ knee: "SAME" });
    t.saver.tap("knee", "WORSE");
    await t.fail(0, new ApiError("409", 409, "SOMETHING_ELSE"));
    expect(t.track()).toMatchObject({ kind: "failed", value: "WORSE" });
    expect(t.saver.held()).toEqual(["knee"]);
    t.saver.tap("knee", "BETTER");
    await t.fail(1, new ApiError("500", 500));
    expect(t.track()).toMatchObject({ kind: "failed", value: "BETTER" });
  });

  it("a tap that waited behind the refused one is dropped: nothing more is sent, the track says refused", async () => {
    const t = setup();
    t.saver.tap("knee", "WORSE");
    t.saver.tap("knee", "BETTER"); // waits
    await t.fail(0, refusal());
    expect(t.sent).toHaveLength(1);
    expect(t.track()).toEqual({ kind: "refused", value: "WORSE" });
    expect(t.saver.getView().picked.knee).toBeUndefined();
  });

  it("the next visit of the card (startVisit) or of a page (endRefusals) clears it; a failed track stays", async () => {
    const t = setup();
    t.saver.tap("knee", "WORSE");
    await t.fail(0, refusal());
    t.saver.endRefusals();
    expect(t.track()).toBeUndefined();
    t.saver.tap("knee", "WORSE");
    await t.fail(1, refusal());
    t.saver.startVisit();
    expect(t.track()).toBeUndefined();
    t.saver.tap("knee", "WORSE");
    await t.fail(2, new Error("x"));
    t.saver.endRefusals();
    expect(t.track()).toMatchObject({ kind: "failed" });
  });

  it("a refused track holds 'Meegenomen' back; a new tap replaces the refusal", async () => {
    const t = setup({ knee: "SAME" });
    t.saver.tap("knee", "WORSE");
    await t.fail(0, refusal());
    await vi.advanceTimersByTimeAsync(1300);
    expect(t.saver.getView().complete).toBe(false);
    t.saver.tap("knee", "BETTER");
    expect(t.track()).toEqual({ kind: "pending" });
    await t.ok(1);
    expect(t.track()).toEqual({ kind: "saved" });
  });
});
