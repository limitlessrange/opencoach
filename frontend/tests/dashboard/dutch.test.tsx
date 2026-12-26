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
import { CALL_LINE, callLine, callShort, reasonText } from "@/lib/call";
import { formatCode, formatLabel, formatSigned } from "@/lib/format";
import { loadError, plainError } from "@/lib/errors";
import { ApiError } from "@/lib/api";
import { dashboardInsufficient, dashboardOk } from "../fixtures/dashboard";
import { callEasy, callInsufficient } from "../fixtures/home";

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

describe("the call's wording in Dutch", () => {
  it("lines and short labels", () => {
    setActiveLang("nl");
    expect(CALL_LINE.GO).toBe("Een goede dag om hard te trainen.");
    expect(callLine(callInsufficient)).toBe("Nog niet genoeg gegevens voor een advies.");
    expect(callShort(callEasy)).toBe("Rustige dag");
    expect(callShort(callInsufficient)).toBe("Nog geen advies");
  });

  it("reasons are natural Dutch with Intl numbers", () => {
    setActiveLang("nl");
    const base = { effect: "LIMITS", cap: null } as const;
    const ctx = { level: "EASY" as const, today: "2026-11-20" };
    expect(reasonText({ ...base, code: "LOAD_HIGH", ratio: 1.45 }, ctx)).toBe("Je trainingsbelasting was de laatste tijd hoog (1,45 keer je normale, veilig tot 1,3)");
    expect(reasonText({ ...base, code: "ENERGY_LOW", energy: 2 }, ctx)).toBe("Je gaf aan dat je energie laag is (2 van 5)");
    expect(reasonText({ ...base, code: "ALL_IN_LINE" }, ctx)).toBe("Je herstelsignalen zijn zoals normaal");
    expect(reasonText({ ...base, code: "SIGN_WORSE", metric: "HRV", value: 48, usual: 53, delta: -5 }, ctx)).toBe("HRV was 5 ms lager dan normaal (48 tegenover 53)");
    expect(reasonText({ ...base, code: "COMPLAINT", kind: "STIFF", severity: "MILD", since: "2026-11-20", part: "KNEE_LEFT" }, ctx)).toMatch(/^Je .+ is een beetje stijf \(sinds vandaag\)$/);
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
