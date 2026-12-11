import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { FrequencyStrip } from "@/components/v2/FrequencyStrip";
import { SeverityMark, MetricMark } from "@/components/v2/Marks";
import type { JournalCard, JournalInsights } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";

const card = (item: JournalCard["item"], days: string[], status: JournalCard["status"] = "OK"): JournalCard => ({
  id: `JOURNAL:${item}`,
  item,
  status,
  strength: status === "OK" ? "CLEAR" : null,
  sampleSize: days.length,
  alsoWorkoutDays: 0,
  headline: null,
  groups: [],
  days,
});

const insights: JournalInsights = {
  minDays: 5,
  startedOn: "2026-10-01",
  cards: [
    card("SAUNA", ["2026-11-20", "2026-11-10", "2026-10-01"], "NOT_ENOUGH_DATA"),
    card("STRETCHING", ["2026-11-22", "2026-11-21", "2026-11-18", "2026-11-15", "2026-11-01", "2026-10-10"]),
    card("ALCOHOL", []),
  ],
};

describe("FrequencyStrip (v2 §7)", () => {
  it("draws 35 squares per logged item, today right, most logged first; data → What works, waiting → how many more", () => {
    const { container } = render(<FrequencyStrip journal={insights} today="2026-11-22" />);
    const rows = [...container.querySelectorAll(".v2-freq li")];
    expect(rows.map((r) => r.querySelector(".v2-freq-name")?.textContent)).toEqual(["Stretching or mobility", "Sauna"]);
    const squares = [...rows[0].querySelectorAll(".v2-freq-sq i")];
    expect(squares).toHaveLength(35);
    expect(squares[34]).toHaveAttribute("data-on"); // today, on the right
    expect(squares[33]).toHaveAttribute("data-on");
    expect(squares[32]).not.toHaveAttribute("data-on");
    expect(rows[0].querySelectorAll(".v2-freq-sq i[data-on]")).toHaveLength(5); // 2026-10-10 is outside the 5 weeks (from 19 Oct)
    expect(screen.getByRole("link", { name: "→ What works" })).toHaveAttribute("href", "/insights#JOURNAL%3ASTRETCHING");
    expect(rows[1]).toHaveTextContent("3× · 2 more times");
    expect(screen.getByRole("img", { name: "Sauna: 2 of the last 35 days" })).toBeInTheDocument();
  });

  it("says so when nothing was logged", () => {
    render(<FrequencyStrip journal={{ ...insights, cards: [] }} today="2026-11-22" />);
    expect(screen.getByText("Nothing logged in the last 5 weeks yet.")).toBeInTheDocument();
  });

  it("speaks Dutch", () => {
    setActiveLang("nl");
    const { container } = render(<FrequencyStrip journal={insights} today="2026-11-22" />);
    expect(container.querySelectorAll(".v2-freq li")[1]).toHaveTextContent("3× · nog 2 keer");
    expect(screen.getByRole("link", { name: "→ Wat werkt" })).toBeInTheDocument();
  });
});

describe("marks (v2 §7)", () => {
  it("MetricMark: one shape per metric; SeverityMark: ring, half, full in ink", () => {
    const { container } = render(
      <>
        <MetricMark metric="sleep" />
        <MetricMark metric="hrv" />
        <MetricMark metric="rhr" />
        <MetricMark metric="bb" />
        <MetricMark metric="load" />
        <SeverityMark severity="MILD" />
        <SeverityMark severity="MODERATE" />
        <SeverityMark severity="BAD" />
      </>,
    );
    expect([...container.querySelectorAll(".mk")].map((m) => m.className)).toEqual(["mk sq m-sleep", "mk ci m-hrv", "mk di m-rhr", "mk tr m-bb", "mk ba m-load"]);
    expect([...container.querySelectorAll(".sev")].map((m) => m.className)).toEqual(["sev", "sev half", "sev full"]);
    container.querySelectorAll(".mk, .sev").forEach((m) => expect(m).toHaveAttribute("aria-hidden", "true"));
  });
});
