import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { InsightCardView } from "@/components/insights/InsightCardView";
import { InsightsView } from "@/components/insights/InsightsView";
import { JournalCards } from "@/components/insights/JournalCards";
import { setActiveLang } from "@/lib/i18n";
import { cardText, findingText, groupLabel, metricChange } from "@/lib/insights";
import { journalDays, journalProgress } from "@/lib/journalInsights";
import { home } from "../fixtures/home";
import * as f from "../fixtures/insights";
import * as j from "../fixtures/journal";

describe("insights in Dutch", () => {
  it("metric changes, units and directions are Dutch with a decimal comma", () => {
    setActiveLang("nl");
    expect(metricChange("HRV", 6.2)).toBe("HRV 6,2 ms hoger");
    expect(metricChange("RESTING_HR", -1.1)).toBe("rusthartslag 1,1 bpm lager");
    expect(metricChange("SLEEP_DURATION", -600)).toBe("slaapduur 10 min korter");
    expect(metricChange("SLEEP_SCORE", 0.01)).toBe("slaapscore ongeveer gelijk");
    expect(groupLabel("EVENING")).toBe("avondsessies");
  });

  it("an unclear session finding names the metric", () => {
    setActiveLang("nl");
    expect(findingText(f.cardTypeSmall)).toBe("Na fietsen: slaapscore niet duidelijk anders de volgende ochtend");
  });

  it("a session finding reads as Dutch", () => {
    setActiveLang("nl");
    const container = render(<ul><InsightCardView card={f.cardTypeClear} /></ul>).container;
    const li = container.querySelector("li") as HTMLElement;
    expect(li.querySelector("summary")).toHaveTextContent("Na yoga: HRV 6,2 ms hoger de volgende ochtend");
    expect(li.querySelector("details")).toHaveTextContent("0,9 SD · 7 sessies");
    expect(li.querySelector("details")).toHaveTextContent("6 van 7 gingen dezelfde kant op.");
    expect(cardText(f.cardTypeNotEnough)).toContain("nog te weinig gegevens");
  });

  it("the journal section reads as Dutch, with Dutch short dates", () => {
    setActiveLang("nl");
    const { container } = render(<JournalCards journal={j.journalInsights} />);
    expect(screen.getByRole("heading", { level: 2, name: "Dagboek" })).toBeInTheDocument();
    const rows = container.querySelectorAll("li.wk-item");
    expect(rows[0].querySelector("summary")).toHaveTextContent("Na alcohol: HRV 7,4 ms lager de volgende ochtend");
    expect(rows[1].querySelector("summary")).toHaveTextContent("Sportmassage: nog geen duidelijk verschil");
    expect(container.querySelector(".ui-wait")).toHaveTextContent("Nog 1 heeft meer gegevens nodig. Dichtstbij: sauna, 2 van 5 dagen.");
    expect(within(rows[0] as HTMLElement).getByRole("columnheader", { name: "Zonder" })).toBeInTheDocument();
    expect(journalProgress(j.journalInsights)).toContain("Dichtstbij");
    expect(journalDays(j.cardAlcohol).shown.every((d) => !/[A-Z]/.test(d.replace(/^\d+ /, "")))).toBe(true);
  });

  it("the page speaks Dutch: header, empty state", async () => {
    setActiveLang("nl");
    vi.stubGlobal("fetch", vi.fn(async (url: string) => new Response(JSON.stringify(url === "/api/home" ? home : f.insightsEmpty), { status: 200 })));
    render(<InsightsView />);
    expect(await screen.findByText(/Nog geen sessies gesynchroniseerd/)).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: "Wat werkt voor jou" })).toBeInTheDocument();
  });
});
