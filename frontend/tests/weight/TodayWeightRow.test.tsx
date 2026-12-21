// ADR 0028 item 8: Vandaag's Gewicht readout (redesign 8.1) is a door to /gewicht; a failed read hides it.
import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { setActiveLang } from "@/lib/i18n";
import * as s from "../fixtures/status";
import { json, NO_WEIGHT, nextWeek, serve, weekResponse, weight, type Routes } from "../week/fixtures";
import { day, plain } from "../food/fixtures";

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
  "GET /api/food": json(day()),
  ...extra,
});
const row = (c: HTMLElement) =>
  Array.from(c.querySelectorAll(".v5-tiles .v3-fit")).find((r) => r.querySelector("dt")?.textContent === "Gewicht") as HTMLElement | undefined;

describe("Vandaag: the Gewicht row", () => {
  it("shows the latest weight after Eten (the second tile) and links to /gewicht, once on the page (V5-2)", async () => {
    serve(today({ "GET /api/weight": json(weight()) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(plain(row(container)?.querySelector(".v5-tile-val")?.textContent)).toBe("84,2 kg")); // the value; the sparkline's "doel 80" label sits under it (V5-2)
    expect(within(row(container) as HTMLElement).getByRole("link")).toHaveAttribute("href", "/gewicht");
    expect(container.querySelector(".v3-verdict dt")).toBeNull();
    const dts = Array.from(container.querySelectorAll(".v5-tiles dt")).map((d) => d.textContent);
    expect(dts).toEqual(["Eten", "Gewicht"]);
  });

  it("without weigh-ins the row stays as the door, with a dash (spoken: no weigh-ins)", async () => {
    serve(today({ "GET /api/weight": json(NO_WEIGHT) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(row(container)?.querySelector("dd")?.textContent).toContain("Nog geen weegmomenten in Garmin Connect."));
    expect(within(row(container) as HTMLElement).getByRole("link")).toHaveAttribute("href", "/gewicht");
  });

  it("a failed weight read hides the row; the rest of Vandaag stays", async () => {
    const fetch = serve(today({ "GET /api/weight": json({ code: "X" }, 500) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/weight"));
    await waitFor(() => expect(row(container)).toBeUndefined());
    expect(container.querySelector(".v5-tiles")).not.toBeNull(); // Eten stays
  });
});
