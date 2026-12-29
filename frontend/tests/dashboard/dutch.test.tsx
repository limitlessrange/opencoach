import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { DayBodyRows } from "@/components/dashboard/DayBody";
import { DatePicker } from "@/components/dashboard/DatePicker";
import { MetricGroups } from "@/components/dashboard/MetricGroups";
import { ReadinessCard } from "@/components/dashboard/ReadinessCard";
import { Sparkline } from "@/components/dashboard/Sparkline";
import { YourMorning } from "@/components/dashboard/YourMorning";
import { Tally } from "@/components/ui/Tally";
import { setActiveLang } from "@/lib/i18n";
import { formatCode, formatLabel, formatSigned } from "@/lib/format";
import { loadError, plainError } from "@/lib/errors";
import { ApiError } from "@/lib/api";
import { dashboardInsufficient, dashboardOk } from "../fixtures/dashboard";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }) }));

describe("day details in Dutch", () => {
  it("the readiness card speaks Dutch: band, instruction, factors, scoring", () => {
    setActiveLang("nl");
    render(<ReadinessCard readiness={dashboardOk.readiness} isToday={false} />);
    expect(screen.getByRole("heading", { name: "Gereedheid" })).toBeInTheDocument();
    expect(screen.getByText("Gereed")).toBeInTheDocument();
    expect(screen.getByText("Een dag om hard te gaan.")).toBeInTheDocument();
    expect(screen.getByLabelText("Bijdragen aan de gereedheidsscore van 100")).toBeInTheDocument();
    expect(screen.getByText("Zo is dit berekend")).toBeInTheDocument();
    expect(screen.getByText(/Dekking 100%/)).toBeInTheDocument();
  });

  it("the card without a score says so in Dutch", () => {
    setActiveLang("nl");
    render(<ReadinessCard readiness={dashboardInsufficient.readiness} isToday />);
    expect(screen.getByText("Geen advies vandaag.")).toBeInTheDocument();
  });

  it("the metric groups use Dutch labels, Intl numbers and neutral Dutch words", () => {
    setActiveLang("nl");
    render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(screen.getByRole("region", { name: "Je laatste slaap" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Vandaag tot nu toe" })).toBeInTheDocument();
    const labels = [...document.querySelectorAll(".mrow-label")].map((l) => l.textContent);
    expect(labels).toContain("Slaapscore");
    expect(labels).toContain("Rusthartslag");
    expect(labels).toContain("Stappen");
    expect(screen.getByText("Lopende totalen. Ze groeien overdag en worden pas morgen beoordeeld.")).toBeInTheDocument();
    expect(screen.getAllByText("28-daggemiddelden").length).toBe(2);
    expect(document.body.textContent).toMatch(/\d,\d/);
  });

  it("the date picker and the body rows use Dutch", () => {
    setActiveLang("nl");
    render(
      <>
        <DatePicker heading="donderdag 19 november" date="2026-11-19" isToday={false} onPrevious={vi.fn()} onNext={vi.fn()} onToday={vi.fn()} />
        <DayBodyRows entries={[]} />
        <Tally on={2} n={5} />
      </>,
    );
    expect(screen.getByRole("group", { name: "Kies dag" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Vorige dag" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Vandaag" })).toBeInTheDocument();
    expect(screen.getByText(/Lichaam: niets vastgelegd voor deze dag/)).toBeInTheDocument();
    expect(screen.getByText("2 van 5 keer")).toBeInTheDocument();
  });

  it("the morning and the sparkline use Dutch", () => {
    setActiveLang("nl");
    render(
      <>
        <YourMorning day={{ ...dashboardOk, checkin: null }} isToday />
        <Sparkline days={[]} />
      </>,
    );
    expect(screen.getByText("Jouw ochtend")).toBeInTheDocument();
    expect(screen.getByText("Hoe is je energie vandaag?")).toBeInTheDocument();
    expect(screen.getByText("Niets vastgelegd in de afgelopen 7 dagen")).toBeInTheDocument();
  });
});

describe("Dutch formatters and errors", () => {
  it("formatLabel and formatCode give Dutch names, unknown codes stay humanised", () => {
    setActiveLang("nl");
    expect(formatLabel("EXCELLENT", ["EXCELLENT", "GOOD"])).toBe("Uitstekend");
    expect(formatCode("SUCCESS")).toBe("Gelukt");
    expect(formatCode("HRV")).toBe("HRV");
    expect(formatCode("NEW_STREAM_KIND")).toBe("New stream kind");
    expect(formatCode("constructor")).toBe("Constructor");
  });

  it("signed numbers use the Dutch decimal comma and a real minus", () => {
    setActiveLang("nl");
    expect(formatSigned(3.6)).toBe("+3,6");
    expect(formatSigned(-2.1)).toBe("−2,1");
  });

  it("errors are Dutch and the unreachable case is still recognised", () => {
    setActiveLang("nl");
    const unreachable = new ApiError("x", null);
    // ADR 0048 §3 (R31): in words for anyone, the hint once
    expect(plainError(unreachable, "Mislukt.")).toBe("Kan de server niet bereiken.");
    expect(loadError(unreachable, "Mislukt.")).toBe("Kan de server niet bereiken. Probeer het zo nog eens.");
    expect(loadError(new ApiError("x", 500), "Mislukt.")).toBe("Mislukt.");
  });
});
