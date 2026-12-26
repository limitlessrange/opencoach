// ADR 0048 R27: a page left open over midnight. The hook compares the BROWSER's local day with the day it last saw: one call when the
// page becomes visible or gets the focus on a new day, one shortly after local midnight while it stays visible; none on the same
// day (so a server in another zone can never make a loop); listeners and the timer go with the component.
import { act, render, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { msToLocalMidnight, useDayChange } from "@/components/useDayChange";

const at = (h: number, m = 0, s = 0, day = 22) => new Date(2026, 10, day, h, m, s); // local time, 22 November 2026
const visibility = (v: "visible" | "hidden") => {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => v });
};
const show = () => act(() => void document.dispatchEvent(new Event("visibilitychange")));
const focus = () => act(() => void window.dispatchEvent(new Event("focus")));
const tick = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(at(23, 59, 0));
  visibility("visible");
});
afterEach(() => {
  vi.useRealTimers();
  visibility("visible");
});

describe("msToLocalMidnight", () => {
  it("is the time to the next local midnight", () => {
    expect(msToLocalMidnight(at(23, 59, 0))).toBe(60_000);
    expect(msToLocalMidnight(at(0, 0, 0))).toBe(24 * 3600_000);
  });
});

describe("useDayChange", () => {
  it("calls once at local midnight while the page stays visible, and returns the new day", async () => {
    const changed = vi.fn();
    const { result } = renderHook(() => useDayChange(changed));
    expect(result.current).toBe("2026-11-22");
    await tick(59_000);
    expect(changed).not.toHaveBeenCalled();
    await tick(3_000);
    expect(changed).toHaveBeenCalledTimes(1);
    expect(result.current).toBe("2026-11-23");
    await tick(5 * 3600_000); // the same day: nothing more
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it("calls once when the page becomes visible on a new day, and not again for the focus that comes with it", async () => {
    const changed = vi.fn();
    renderHook(() => useDayChange(changed));
    visibility("hidden");
    await tick(2 * 60_000); // midnight passes while hidden: the timer does not read
    expect(changed).not.toHaveBeenCalled();
    visibility("visible");
    show();
    focus();
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it("the focus alone is enough on a new day", async () => {
    const changed = vi.fn();
    renderHook(() => useDayChange(changed));
    vi.setSystemTime(at(0, 5, 0, 23));
    focus();
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it("is silent on the same day: any number of visibility and focus events, a server in another zone changes nothing", () => {
    const changed = vi.fn();
    renderHook(() => useDayChange(changed));
    vi.setSystemTime(at(23, 59, 30));
    for (let i = 0; i < 5; i++) {
      show();
      focus();
    }
    expect(changed).not.toHaveBeenCalled();
  });

  it("a hidden page does not read at midnight", async () => {
    const changed = vi.fn();
    renderHook(() => useDayChange(changed));
    visibility("hidden");
    show();
    await tick(2 * 60_000);
    expect(changed).not.toHaveBeenCalled();
  });

  it("a visible page compares the day once a minute, without an event and without a request (a computer that slept)", async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal("fetch", fetchSpy);
    const changed = vi.fn();
    const { result } = renderHook(() => useDayChange(changed));
    vi.setSystemTime(at(0, 0, 30, 23)); // the clock jumps over midnight; no timer fires, no event comes
    await tick(59_000);
    expect(changed).not.toHaveBeenCalled(); // not yet a minute
    await tick(1_000);
    expect(changed).toHaveBeenCalledTimes(1);
    expect(result.current).toBe("2026-11-23");
    await tick(5 * 60_000); // the same day: silent
    expect(changed).toHaveBeenCalledTimes(1);
    expect(fetchSpy).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });

  it("the minute compare does not run while the page is hidden", async () => {
    const changed = vi.fn();
    renderHook(() => useDayChange(changed));
    visibility("hidden");
    vi.setSystemTime(at(0, 0, 30, 23));
    await tick(3 * 60_000);
    expect(changed).not.toHaveBeenCalled();
    visibility("visible"); // no event fires; the next minute compare finds the new day
    await tick(60_000);
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it("leaves no listener and no timer behind when the component goes", async () => {
    const changed = vi.fn();
    const { unmount } = render(<Probe changed={changed} />);
    unmount();
    expect(vi.getTimerCount()).toBe(0);
    vi.setSystemTime(at(0, 5, 0, 23));
    show();
    focus();
    await tick(2 * 60_000);
    expect(changed).not.toHaveBeenCalled();
  });
});

function Probe({ changed }: { changed: () => void }) {
  useDayChange(changed);
  return null;
}
