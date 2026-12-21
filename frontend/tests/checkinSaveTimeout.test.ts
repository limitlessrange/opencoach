// v5 §13.5: with one request per track at a time, a PUT that never answers must end as a failed save, or it blocks its track for good.
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError, SAVE_TIMEOUT_MS, putCheckin, putFollowUp } from "@/lib/api";
import { CheckinSaver } from "@/lib/checkinSaver";

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

/** A fetch that never answers and gives up only when it is aborted (what a real one does). */
const silentServer = () =>
  vi.stubGlobal(
    "fetch",
    vi.fn((_url: string, init?: RequestInit) => new Promise<Response>((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted"))))),
  );

describe("the two check-in PUTs have a time-out", () => {
  it.each([
    ["putCheckin", () => putCheckin({ energy: 3 })],
    ["putFollowUp", () => putFollowUp("knee-left", "SAME")],
  ])("%s ends as a network error after SAVE_TIMEOUT_MS", async (_n, send) => {
    vi.useFakeTimers();
    silentServer();
    const result = send().then(
      () => "answered",
      (e: unknown) => (e instanceof ApiError ? "failed" : "other"),
    );
    await vi.advanceTimersByTimeAsync(SAVE_TIMEOUT_MS - 1);
    let settled = false;
    void result.then(() => (settled = true));
    await vi.advanceTimersByTimeAsync(0);
    expect(settled).toBe(false);
    await vi.advanceTimersByTimeAsync(2);
    await expect(result).resolves.toBe("failed");
  });

  it("a track whose request never answers does not stay blocked: the save fails, Opnieuw sends again", async () => {
    vi.useFakeTimers();
    silentServer();
    const saver = new CheckinSaver({}, (_id, v) => putCheckin({ energy: v as number }), 1200);
    saver.setEnv({ ids: () => ["energy"], reread: () => Promise.resolve(true), canComplete: () => true });
    saver.attach();
    saver.tap("energy", 3);
    saver.tap("energy", 4); // waits behind the request that never answers
    await vi.advanceTimersByTimeAsync(SAVE_TIMEOUT_MS + 1);
    // the first failed, the waiting tap went out on its own and is now the one under way
    expect(vi.mocked(globalThis.fetch)).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(SAVE_TIMEOUT_MS + 1);
    expect(saver.getView().tracks.energy).toMatchObject({ kind: "failed", value: 4 });
    expect(saver.getView().picked.energy).toBeUndefined();
  });
});
