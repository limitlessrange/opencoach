// R25 (#61, ADR 0048): a read of the Energie day that was dropped because a write was under way is done again once, after the
// last write ended, also when that write succeeded. Two writes at once: one read after the last. No dropped read: no extra read.
import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useEnergyDay } from "@/components/energy/useEnergyDay";
import { json } from "../week/fixtures";
import { fixture35 } from "./dayFixtures";

afterEach(() => vi.unstubAllGlobals());

const gate = <T,>() => {
  let release!: (v: T) => void;
  const promise = new Promise<T>((r) => (release = r));
  return { promise, release };
};

/** GETs answer in the order given (a held one waits); every call is counted. */
function serve(answers: Promise<Response>[]) {
  let n = 0;
  const fn = vi.fn((path: string) => {
    void path;
    const next = answers[Math.min(n++, answers.length - 1)];
    return next;
  });
  vi.stubGlobal("fetch", fn);
  return { gets: () => fn.mock.calls.length };
}
const day = () => json(fixture35("battery-day-new"));
const settle = () => act(async () => void (await new Promise((r) => setTimeout(r, 20))));

describe("R25 a read dropped by a write is owed once, after the last write", () => {
  it("one write: the read sent during it is dropped, then one read follows the write's success", async () => {
    const held = gate<Response>();
    const api = serve([Promise.resolve(day()), held.promise, Promise.resolve(day())]);
    const { result } = renderHook(() => useEnergyDay(undefined, false));
    await waitFor(() => expect(result.current.status).toBe("ready"));
    const put = gate<string>();
    let written: Promise<string>;
    act(() => void (written = result.current.write(() => put.promise)));
    act(() => void result.current.reread()); // sent while the write is on its way
    await settle();
    expect(api.gets()).toBe(2);
    await act(async () => {
      held.release(day()); // it answers while the write is still open: dropped
      await settle();
    });
    expect(api.gets()).toBe(2); // nothing is sent before the write ended
    await act(async () => {
      put.release("ok");
      await written;
    });
    await waitFor(() => expect(api.gets()).toBe(3)); // the owed read, after a write that succeeded
    await settle();
    expect(api.gets()).toBe(3);
  });

  it("two writes at once: one read after the last one, none after the first", async () => {
    const held = gate<Response>();
    const api = serve([Promise.resolve(day()), held.promise, Promise.resolve(day())]);
    const { result } = renderHook(() => useEnergyDay(undefined, false));
    await waitFor(() => expect(result.current.status).toBe("ready"));
    const p1 = gate<string>();
    const p2 = gate<string>();
    let w1: Promise<string>;
    let w2: Promise<string>;
    act(() => void (w1 = result.current.write(() => p1.promise)));
    act(() => void (w2 = result.current.write(() => p2.promise)));
    act(() => void result.current.reread());
    await settle();
    await act(async () => void held.release(day()));
    await settle();
    await act(async () => {
      p1.release("a");
      await w1;
    });
    await settle();
    expect(api.gets()).toBe(2); // the second write is still under way
    await act(async () => {
      p2.release("b");
      await w2;
    });
    await waitFor(() => expect(api.gets()).toBe(3));
    await settle();
    expect(api.gets()).toBe(3);
  });

  it("no read was dropped: a write that succeeds sends no read", async () => {
    const api = serve([Promise.resolve(day())]);
    const { result } = renderHook(() => useEnergyDay(undefined, false));
    await waitFor(() => expect(result.current.status).toBe("ready"));
    await act(async () => void (await result.current.write(() => Promise.resolve("ok"))));
    await settle();
    expect(api.gets()).toBe(1);
  });
});
