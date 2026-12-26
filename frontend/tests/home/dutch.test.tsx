import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { BodyMap } from "@/components/body/BodyMap";
import { PageError } from "@/components/home/PageState";
import { partLabel, partPhrase } from "@/lib/bodyParts";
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
  it("BodyMap speaks Dutch: front and back, hint, marked list and a catalogue label", () => {
    setActiveLang("nl");
    render(<BodyMap entries={body.today} open={body.open} />);
    expect(screen.getByRole("heading", { name: "Je lichaam" })).toBeInTheDocument();
    expect(screen.getByText("Voor")).toBeInTheDocument();
    expect(screen.getByText("Achter")).toBeInTheDocument();
    expect(screen.getByText("Een dikke rand is licht, gearceerd is matig, helemaal gevuld is ernstig.")).toBeInTheDocument();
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
