import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { BodyMap } from "@/components/body/BodyMap";
import { CheckInPanel } from "@/components/home/CheckInPanel";
import { PageError } from "@/components/home/PageState";
import { partLabel, partPhrase } from "@/lib/bodyParts";
import { followUpQuestion, spotState } from "@/lib/followUps";
import { setActiveLang } from "@/lib/i18n";
import { bodyLog } from "@/lib/painRows";
import { groupPatterns, progressText } from "@/lib/patterns";
import { body, painCalf, painLowerBack } from "../fixtures/home";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }) }));

describe("Dutch: body wording", () => {
  it("words a part naturally: one-word names join with linker/rechter, longer ones do not", () => {
    setActiveLang("nl");
    expect(partPhrase("knee-left")).toBe("linkerknie");
    expect(partLabel("knee-left")).toBe("Linkerknie");
    expect(partPhrase("lower-back")).toBe("onderrug");
    expect(partPhrase("front-deltoid-right")).toBe("rechter voorste schouder");
    expect(partPhrase("it-band-left")).toBe("linker IT-band");
    expect(partPhrase("not-a-part")).toBe("not a part");
  });

  it("asks the check-in question in Dutch word order", () => {
    setActiveLang("nl");
    const f = body.followUps[0];
    expect(followUpQuestion(f, "2026-11-20")).toBe("Gisteren had je onderrug spierpijn (na basketball). Vandaag?");
    expect(followUpQuestion({ ...f, last: { ...f.last, date: "2026-11-17", kind: "PAIN" } }, "2026-11-20")).toBe("Op dinsdag deed je onderrug pijn (na basketball). Vandaag?");
    expect(spotState(f, "2026-11-20")).toBe("spierpijn, matig, sinds do");
  });

  it("says the body-log rows and the progress line in Dutch", () => {
    setActiveLang("nl");
    const log = bodyLog([painLowerBack, painCalf], 5);
    expect(log.rows[0].text).toMatch(/^Onderrug (slechter|beter) /);
    expect(log.progress).toBe("Nog 1 heeft meer gegevens nodig. Dichtstbij: linker bovenste kuit na hardlopen, 2 van 5.");
    const items = [{ status: "NOT_ENOUGH_DATA", n: 2, min: 5, label: "linkerkuit na hardlopen" }];
    expect(progressText(groupPatterns(items))).toBe("Nog 1 heeft meer gegevens nodig. Dichtstbij: linkerkuit na hardlopen, 2 van 5.");
  });
});

describe("Dutch: components", () => {
  it("CheckInPanel shows the Dutch card, the answers and the Save label", async () => {
    setActiveLang("nl");
    render(<CheckInPanel followUps={body.followUps} tagOptions={body.tagOptions} checkin={null} today="2026-11-20" onSaved={vi.fn().mockResolvedValue(true)} />);
    expect(screen.getByRole("heading", { name: "Jouw ochtend" })).toBeInTheDocument();
    expect(screen.getAllByRole("radio").slice(0, 5).map((r) => r.closest("span")?.textContent)).toEqual(["Leeg", "Moe", "Oké", "Fris", "Vol"]);
    expect(screen.getByText("1 plek om te checken")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Energie opslaan" })).toBeDisabled();
    expect(screen.getByText("Kies je energie of beantwoord een plek om op te slaan.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "Hetzelfde" }));
    expect(screen.getByRole("button", { name: "Check-in opslaan (1 antwoord)" })).toBeEnabled();
  });

  it("BodyMap speaks Dutch: view switch, hint, marked list and a catalogue label", () => {
    setActiveLang("nl");
    render(<BodyMap entries={body.today} open={body.open} />);
    expect(screen.getByRole("heading", { name: "Je lichaam" })).toBeInTheDocument();
    expect(screen.getByRole("group", { name: "Weergave" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Voor" })).toBeInTheDocument();
    expect(screen.getByText("Gemarkeerd")).toBeInTheDocument();
    expect(screen.getByText("Alle 70 lichaamsdelen als lijst")).toBeInTheDocument();
    expect(screen.getAllByText("Linker bovenste kuit").length).toBeGreaterThan(0);
  });

  it("PageError keeps the Dutch retry button", () => {
    setActiveLang("nl");
    render(<PageError title="Vandaag" error={new Error("x")} onRetry={() => {}} fallback="Kon niet laden." />);
    expect(screen.getByRole("button", { name: "Probeer opnieuw" })).toBeInTheDocument();
  });
});
