import { cleanup, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { JournalPrompts } from "@/components/journal/JournalPrompts";
import { JournalView } from "@/components/journal/JournalView";
import type { Home } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { JOURNAL_GROUPS, itemInfo } from "@/lib/journal";
import { heartRateClause, journalRow, momentDetail, momentQuestion, momentTitleParts } from "@/lib/journalText";
import { home } from "../fixtures/home";
import { entry, journalEmpty, journalFull, momentRelaxed, momentStress } from "../fixtures/journal";

const nav = vi.hoisted(() => ({ query: "" }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(nav.query),
}));

const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { "content-type": "application/json" } });

describe("journal in Dutch", () => {
  it("catalogue labels and group names follow the active language", () => {
    setActiveLang("nl");
    expect(itemInfo("SPORTS_MASSAGE").name).toBe("Sportmassage");
    expect(itemInfo("COLD_EXPOSURE").inline).toBe("een koude douche of ijsbad");
    expect(JOURNAL_GROUPS.map((g) => g.name)).toEqual(["Herstelzorg", "Leefstijl", "Stress en stemming"]);
  });

  it("the journal row and the moment sentences are natural Dutch with Intl numbers", () => {
    setActiveLang("nl");
    expect(journalRow(journalEmpty)).toBe("Vandaag nog niets genoteerd");
    expect(journalRow(journalFull)).toBe("Vandaag: Sauna · Gisteren: Sportmassage, Alcohol");
    expect(momentQuestion(momentStress)).toBe("Een stressvol moment om 09:30 (−6 Body Battery). Wat was het?");
    expect(momentTitleParts(momentRelaxed)[0]).toBe("Heel ontspannen");
    expect(momentQuestion(momentRelaxed)).toBe("Heel ontspannen 15:10–16:00 (+12 Body Battery). Hartslag 12 bpm onder normaal voor dat moment. Wat was het?");
    expect(momentDetail(momentRelaxed)).toBe("+12 Body Battery, hartslag 12 bpm onder normaal");
    const hr = { ...momentRelaxed, heartRate: { mean: 70, usual: 66.6, delta: 3.4 } };
    expect(heartRateClause(hr)).toBe("Hartslag 3,4 bpm boven normaal voor dat moment.");
  });

  it("the check-in prompts speak Dutch", () => {
    setActiveLang("nl");
    render(<JournalPrompts moments={[momentRelaxed]} onJournal={() => Promise.resolve(true)} yesterdayLink log={journalFull} />);
    expect(screen.getByText("Wat was het?")).toBeInTheDocument();
    expect(screen.getByText("Gisteren: nog iets toe te voegen?")).toBeInTheDocument();
    expect(screen.getByText("Dagboek")).toBeInTheDocument();
  });

  it("the sheet speaks Dutch: header, hint, chips, Done", async () => {
    setActiveLang("nl");
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ ...home, journal: { ...journalEmpty, today: { date: "2026-11-22", entries: [entry("SAUNA", "2026-11-22")] } } } satisfies Home))));
    render(<JournalView />);
    expect(await screen.findByRole("button", { name: "Sportmassage" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Klaar" })).toBeNull(); // only from the check-in (ADR 0028 item 10)
    cleanup();
    nav.query = "from=check-in";
    render(<JournalView />);
    expect(await screen.findByRole("button", { name: "Sportmassage" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1, name: "Dagboek" })).toBeInTheDocument();
    expect(screen.getByText("Tik aan wat je deed. Het wordt direct opgeslagen; tik nogmaals om het te verwijderen.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "Herstelzorg" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Klaar" })).toBeInTheDocument();
  });
});
