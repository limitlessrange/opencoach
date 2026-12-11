import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { setActiveLang } from "@/lib/i18n";
import * as s from "../fixtures/status";
import { json, nextWeek, serve, weekResponse, type Routes } from "../week/fixtures";
import { day, emptyDay, plain, problem } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.useRealTimers());

const today = (extra: Routes = {}): Routes => ({
  "GET /api/status": json(s.morning),
  "GET /api/home": json(s.homeFor(s.morning)),
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  ...extra,
});
const ready = () => screen.findByRole("heading", { level: 1 });
const eten = (c: HTMLElement, list: ".v5-tiles" = ".v5-tiles") => Array.from(c.querySelectorAll(`${list} .v3-fit`)).find((r) => r.querySelector("dt")?.textContent === "Eten") as HTMLElement | undefined;
const value = async (c: HTMLElement) => {
  await waitFor(() => expect(eten(c)?.querySelector("dd")?.textContent).not.toBe(""));
  return plain(eten(c)?.querySelector("dd")?.textContent);
};

describe("Vandaag: the Eten row (food.md 2, D54)", () => {
  it("is the first of the Eten │ Gewicht tiles, a link to /food, and is not repeated in the hero or the why card (V5-2)", async () => {
    serve(today({ "GET /api/food": json(day()) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(plain(eten(container)?.textContent)).toContain("Nog 820 kcal"));
    const dts = Array.from(container.querySelectorAll(".v5-tiles dt")).map((d) => d.textContent);
    expect(dts[0]).toBe("Eten");
    expect(within(eten(container) as HTMLElement).getByRole("link")).toHaveAttribute("href", "/food");
    expect(container.querySelector(".v3-verdict dt")).toBeNull();
    expect(Array.from(container.querySelectorAll("dt")).filter((d) => d.textContent === "Eten")).toHaveLength(1);
  });

  it.each([
    ["a target and nothing logged", emptyDay(), "Doel 2.250 kcal · 144 g eiwit"],
    ["kcal and protein left", day(), "Nog 820 kcal · nog 48 g eiwit"],
    ["exactly on target", day({ remaining: { kcal: 0, proteinG: 4 } }), "Op je dagdoel · nog 4 g eiwit"],
    ["over the target, protein met", day({ remaining: { kcal: -190, proteinG: -2 } }), "190 kcal boven je doel · genoeg eiwit"],
    ["no target, intake", day({ target: null, remaining: null }), "1.430 kcal gegeten · 96 g eiwit"],
    ["no target, nothing logged", emptyDay({ target: null, remaining: null }), "Nog niets vandaag"],
  ])("%s", async (_name, d, words) => {
    serve(today({ "GET /api/food": json(d) }));
    const { container } = render(<TodayView />);
    await ready();
    expect(await value(container)).toBe(words);
  });

  it.each([
    ["over the goal", { kcal: -190, proteinG: -2 }],
    ["under the goal", { kcal: 900, proteinG: 60 }],
    ["on the goal", { kcal: 0, proteinG: 0 }],
  ])("carries no valence colour or mark, %s: only the domain hexagon", async (_n, remaining) => {
    serve(today({ "GET /api/food": json(day({ remaining })) }));
    const { container } = render(<TodayView />);
    await ready();
    await value(container);
    const row = eten(container) as HTMLElement;
    // v5 §5: the one mark is the domain's identity shape (hexagon), the same in every state; no valence mark or class
    expect(Array.from(row.querySelectorAll(".mk"), (m) => m.className)).toEqual(["mk hx"]);
    expect(row.querySelector(".sev, [class*=bad], [class*=good], [class*=over]")).toBeNull();
  });

  it("while it loads: a static band block in the value cell, the row is still a link", async () => {
    serve(today({ "GET /api/food": (() => new Promise<Response>(() => undefined)) as unknown as () => Response }));
    const { container } = render(<TodayView />);
    await ready();
    const row = eten(container) as HTMLElement;
    expect(row.querySelector(".v3-fit-skel")).not.toBeNull();
    expect(within(row).getByRole("link")).toHaveAttribute("href", "/food");
  });

  it.each([
    ["an error answer", problem(500, "X")],
    ["no answer at all", new Error("down") as unknown as Response],
  ])("%s: an em dash, spoken 'niet geladen'; the rest of Vandaag is unaffected", async (_n, answer) => {
    serve(today({ "GET /api/food": answer }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(eten(container)?.querySelector(".v3-fit-none")).not.toBeNull());
    const none = eten(container)?.querySelector(".v3-fit-none") as HTMLElement;
    expect(none.querySelector("[aria-hidden]")?.textContent).toBe("—");
    expect(none.querySelector(".ui-sr")?.textContent).toBe("niet geladen");
  });
});
