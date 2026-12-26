// ADR 0048 R28 (#85): an open spot under a provisional verdict says "je advies is voorlopig" after a tap. `provisional` comes from the last
// status served for that day (any page read it: no extra request); none known: one read of the status; a failed read means not provisional.
// R27 (#72/#86): a spot page left open over midnight asks through the new day.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SpotView } from "@/components/status/SpotView";
import { getStatus, type Healing, type Status } from "@/lib/api";
import { forgetCheckinQueue, peekCheckinQueue } from "@/lib/checkinSaver";
import { forgetLastStatus } from "@/lib/lastStatus";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";

const PART = "gastrocnemius-right";
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

/** `status`: what /api/status answers (a Response to fail it); `healing`: what /api/healing/{part} answers now. */
function serve(status: () => Status | Response, healing: () => Healing = () => f.healingCalf) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    if (init?.method === "PUT") return Promise.resolve(json(f.homeFor(f.morning).body));
    if (path === "/api/status") {
      const s = status();
      return Promise.resolve(s instanceof Response ? s : json(s));
    }
    if (path.startsWith("/api/healing/")) return Promise.resolve(json(healing()));
    return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const statusReads = (fn: ReturnType<typeof serve>) => fn.mock.calls.filter((c) => c[0] === "/api/status").length;
const ready = () => waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
const line = () => document.querySelector(".v4-saved") as HTMLElement;
const tapWorse = async () => {
  await userEvent.click(screen.getByRole("radio", { name: "Slechter" }));
  await waitFor(() => expect(line().textContent).toMatch(/^Opgeslagen/));
};

beforeEach(() => {
  setActiveLang("nl");
  forgetLastStatus();
  forgetCheckinQueue();
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("the provisional line on the spot page (R28)", () => {
  it("with a provisional status already read by another page: the line says so, and the spot page asks nothing more", async () => {
    const fn = serve(() => f.nightPending);
    await getStatus(); // another page read it
    expect(statusReads(fn)).toBe(1);
    render(<SpotView part={PART} />);
    await ready();
    await tapWorse();
    expect(line()).toHaveTextContent("Opgeslagen · je advies is voorlopig");
    expect(statusReads(fn)).toBe(1);
  });

  it("with a status already read that is not provisional: the normal line, no request", async () => {
    const fn = serve(() => f.morning);
    await getStatus();
    render(<SpotView part={PART} />);
    await ready();
    await tapWorse();
    expect(line()).toHaveTextContent("Opgeslagen · telt mee in je advies");
    expect(statusReads(fn)).toBe(1);
  });

  it("with none known: one read of the status, and the line says provisional", async () => {
    const fn = serve(() => f.nightPending);
    render(<SpotView part={PART} />);
    await ready();
    expect(statusReads(fn)).toBe(1);
    await tapWorse();
    expect(line()).toHaveTextContent("Opgeslagen · je advies is voorlopig");
    expect(statusReads(fn)).toBe(1);
  });

  it("when that read fails the spot is not provisional, and the page still opens", async () => {
    const fn = serve(() => json({ code: "X" }, 500));
    render(<SpotView part={PART} />);
    await ready();
    expect(statusReads(fn)).toBe(1);
    await tapWorse();
    expect(line()).toHaveTextContent("Opgeslagen · telt mee in je advies");
  });
});

describe("a spot page left open over midnight (R27)", () => {
  it("asks through the new day: the page reads its healing again and shows the new day's answer", async () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date(2026, 10, 22, 23, 59, 50)); // local; f.DATE is 2026-11-22
    Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });
    const next = "2026-11-23";
    let tomorrow = false;
    const days = f.calf.days.map((d, i, all) => (i === all.length - 1 ? { ...d, date: next, answer: "WORSE" as const } : d));
    const fn = serve(
      () => (tomorrow ? { ...f.nightPending, date: next } : f.morning),
      () => (tomorrow ? { ...f.healingCalf, open: { ...f.calf, answeredToday: true, days } } : f.healingCalf),
    );
    render(<SpotView part={PART} />);
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    const healingReads = () => fn.mock.calls.filter((c) => String(c[0]).startsWith("/api/healing/")).length;
    expect(healingReads()).toBe(1);
    expect(screen.getByRole("radio", { name: "Slechter" })).toHaveAttribute("aria-checked", "false");
    tomorrow = true;
    await act(async () => void (await vi.advanceTimersByTimeAsync(11_000))); // local midnight passes while the page is visible
    expect(healingReads()).toBe(2);
    expect(screen.getByRole("radio", { name: "Slechter" })).toHaveAttribute("aria-checked", "true");
    // the question answers through the NEW day's queue (it remounts per day; a tap would go to the old day's otherwise)
    expect(peekCheckinQueue(next)).not.toBeNull();
    // the same day again (the focus): nothing more
    await act(async () => void window.dispatchEvent(new Event("focus")));
    expect(healingReads()).toBe(2);
  });
});
