import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ExplainedChart } from "@/components/v2/ExplainedChart";
import { SmallMultiples } from "@/components/v2/SmallMultiples";
import { MiniBand } from "@/components/v2/MiniBand";
import { setActiveLang } from "@/lib/i18n";
import { history, historyDays, historyWarming } from "../fixtures/history";

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

describe("ExplainedChart (v2 §7, §8)", () => {
  it("leads with one takeaway naming the superlative, then the plot named for assistive tech, then Wat zie je? with a key", () => {
    render(<ExplainedChart initial={history(28)} focusDate="2026-11-20" />);
    expect(screen.getByText("Today 46 ms, your lowest in 4 weeks.")).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "HRV, 4 weeks. Your usual 52–71 milliseconds. Today 46 milliseconds." })).toBeInTheDocument();
    expect(screen.getByText("your usual 52–71")).toBeInTheDocument();
    expect(screen.getByText("today 46 ms")).toBeInTheDocument();
    const see = screen.getByText("What do you see?").parentElement!;
    expect(see).toHaveTextContent(/Each dot is a day, the line the average of 7 days\. 28 days shown\./);
    expect(within(see).getByText("7-day average")).toBeInTheDocument();
  });

  it("offers the four fixed ranges; picking one reads /api/history for it and keeps the takeaway template", async () => {
    const fn = vi.fn((path: string) => Promise.resolve(json(history(historyDays(path)))));
    vi.stubGlobal("fetch", fn);
    render(<ExplainedChart initial={history(28)} focusDate="2026-11-20" />);
    const group = screen.getByRole("group", { name: "Period" });
    expect(within(group).getAllByRole("button").map((b) => b.textContent)).toEqual(["7 d", "4 w", "3 m", "1 y"]);
    expect(within(group).getByRole("button", { name: "4 weeks" })).toHaveAttribute("aria-pressed", "true");
    expect(fn).not.toHaveBeenCalled(); // the shared 28-day read is used as is
    fireEvent.click(within(group).getByRole("button", { name: "3 months" }));
    expect(await screen.findByText("Today 46 ms, your lowest in 3 months.")).toBeInTheDocument();
    expect(fn.mock.calls.map((c) => c[0])).toEqual(["/api/history?days=90"]);
  });

  it("an unreachable backend says so with a retry, never an empty chart", async () => {
    let fail = true;
    vi.stubGlobal("fetch", vi.fn(() => (fail ? Promise.reject(new TypeError("down")) : Promise.resolve(json(history(28))))));
    render(<ExplainedChart focusDate="2026-11-20" />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/Cannot reach the backend/);
    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(await screen.findByText(/^Today 46 ms/)).toBeInTheDocument();
  });

  it("while the usual is warming up there is no band and no band word (§10)", () => {
    const { container } = render(<ExplainedChart initial={historyWarming(28)} focusDate="2026-11-20" />);
    expect(container.querySelector(".bandr")).toBeNull();
    expect(screen.queryByText(/your usual \d/)).toBeNull();
    expect(screen.getByRole("img", { name: "HRV, 4 weeks. Today 46 milliseconds." })).toBeInTheDocument();
  });

  it("speaks Dutch: 'Vandaag 46 ms, je laagste in 4 weken.'", () => {
    setActiveLang("nl");
    render(<ExplainedChart initial={history(28)} focusDate="2026-11-20" />);
    expect(screen.getByText("Vandaag 46 ms, je laagste in 4 weken.")).toBeInTheDocument();
    expect(screen.getAllByRole("button").map((b) => b.textContent)).toEqual(["7 d", "4 w", "3 m", "1 j"]);
  });
});

describe("SmallMultiples (v2 §8.6)", () => {
  it("draws sleep, resting HR and Body Battery over 14 days, each with its shape, value and neutral word", () => {
    const { container } = render(<SmallMultiples history={history(28)} focusDate="2026-11-20" />);
    expect(screen.getByText("3 of the 3 outside your usual today.")).toBeInTheDocument();
    const rows = [...container.querySelectorAll(".v2-sm-row")];
    expect(rows.map((r) => r.querySelector(".v2-sm-lab")?.textContent)).toEqual(["Sleep", "Resting HR", "Body Battery"]);
    expect(rows.map((r) => r.querySelector(".v2-sm-lab .mk")?.className)).toEqual(["mk sq m-sleep", "mk di m-rhr", "mk tr m-bb"]);
    expect(rows[1].querySelector(".v2-sm-val")).toHaveTextContent("55 bpma bit above usual");
    expect(rows[0].querySelector(".v2-mini-today.sq")).not.toBeNull();
  });
});

describe("MiniBand", () => {
  it("draws the band with dashed-capable edges and today's mark in the metric shape; no band while warming up", () => {
    const range = { status: "BELOW" as const, low: 52, high: 71, source: "SD28" as const, nightsNeeded: null };
    const { container, rerender } = render(<MiniBand metric="rhr" values={[50, 51, null, 52, 53, 54, 58]} range={range} />);
    expect(container.querySelectorAll(".edge")).toHaveLength(2);
    expect(container.querySelector(".v2-mini-today.di")).not.toBeNull();
    expect(container.querySelectorAll("polyline")).toHaveLength(2); // split at the missing night
    rerender(<MiniBand metric="rhr" values={[50, 51]} range={{ ...range, status: "WARMING_UP", low: null, high: null }} />);
    expect(container.querySelector(".bandr")).toBeNull();
  });
});
