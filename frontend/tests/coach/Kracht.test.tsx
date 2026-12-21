import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StrengthView } from "@/components/strength/StrengthView";
import type { Strength } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { nl } from "@/lib/i18n/nl";
import { advicePreview } from "@/lib/strength";
import hold from "../fixtures/adr0016/strength-hold.json";
import overview from "../fixtures/adr0015/strength-overview.json";
import { json, stubFetch, writes } from "../strength/helpers";
import { fixtures } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const HOLD_ID = "HOLD:DEADLIFT.ROMANIAN_DEADLIFT:99002075511";
const holdOverview = hold as unknown as Strength;
const ready = () => screen.findByRole("heading", { level: 2, name: "Oefeningen" });

describe("Kracht: Voor je lichaam (ADR 0016 suggestions.json)", () => {
  it("one row per spot above Oefeningen: part, mode word, link to the spot page", async () => {
    setActiveLang("nl");
    stubFetch((_m, path) => (path === "/api/strength" ? json(holdOverview) : undefined), { suggestions: fixtures.all });
    render(<StrengthView />);
    await ready();
    const heading = await screen.findByRole("heading", { level: 2, name: "Voor je lichaam" });
    expect(heading.compareDocumentPosition(screen.getByRole("heading", { level: 2, name: "Oefeningen" })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const rows = within(screen.getByRole("list", { name: "Plekken met oefeningen" })).getAllByRole("link");
    expect(rows.map((r) => r.getAttribute("href"))).toEqual([
      "/body/lower-back",
      "/body/hamstring-inner-right",
      "/body/middle-trapezius-left",
      "/body/knee-left",
      "/body/gastrocnemius-right",
    ]);
    // Line 1 the part, line 2 "mode · N oefeningen" (REST has no count: nothing to do there).
    expect(rows[0]).toHaveTextContent("Onderrug");
    expect(rows[0]).toHaveTextContent(/Rek en beweeg · \d oefening/);
    expect(rows[3]).toHaveTextContent("Rustig bewegen · 2 oefeningen");
    expect(rows[4]).toHaveTextContent("Laat rusten");
    expect(rows[4]).not.toHaveTextContent("oefening");
  });

  it("no open spot: no section, and a failed read leaves Kracht intact", async () => {
    setActiveLang("nl");
    stubFetch((_m, path) => (path === "/api/strength" ? json(holdOverview) : undefined));
    const { unmount } = render(<StrengthView />);
    await ready();
    expect(screen.queryByRole("heading", { name: "Voor je lichaam" })).toBeNull();
    unmount();

    vi.unstubAllGlobals();
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => Promise.resolve(path === "/api/strength" ? json(holdOverview) : json({ code: "BOOM" }, 500))),
    );
    render(<StrengthView />);
    await ready();
    expect(screen.queryByRole("heading", { name: "Voor je lichaam" })).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("Kracht: HOLD advice (ADR 0016 strength-hold.json)", () => {
  it("the HOLD row says to stay at the weight and why, in words that are never alarming", async () => {
    setActiveLang("nl");
    stubFetch((_m, path) => (path === "/api/strength" ? json(holdOverview) : undefined));
    const { container } = render(<StrengthView />);
    await ready();
    expect(screen.getByText("Blijf op 30 kg: onderrug is gevoelig")).toBeInTheDocument();
    const row = screen.getByText("Blijf op 30 kg: onderrug is gevoelig").closest("li") as HTMLElement;
    expect(row).toHaveTextContent("Romanian deadlift");
    // A hold is not a target to celebrate: the evidence says what you last lifted.
    expect(row).toHaveTextContent("Laatst 3 × 12 met 30 kg · 21 nov");
    expect(within(row).getByRole("button", { name: "Gedaan: romanian deadlift" })).toBeInTheDocument();
    expect(within(row).getByRole("button", { name: "Negeren: romanian deadlift" })).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/geblesseerd|pijnlijk|blessure|diagnose/i);
    // The other advice stays as it was.
    expect(screen.getByText("Dumbbell bench press 18 → 20 kg")).toBeInTheDocument();
    // Goblet squat is a HOLD too (ADR 0015 order): both HOLD rows say to stay and keep Gedaan / Negeren.
    expect(screen.getByText("Blijf op 16 kg: onderrug is gevoelig")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Negeren: goblet squat" })).toBeInTheDocument();
  });

  it("the deck counts only what can go heavier: a HOLD is not 'zwaarder'", async () => {
    setActiveLang("nl");
    stubFetch((_m, path) => (path === "/api/strength" ? json(holdOverview) : undefined));
    render(<StrengthView />);
    await ready();
    expect(document.querySelector(".ui-head-deck")).toHaveTextContent("1 oefening kan zwaarder. Pas 1 workout aan in Garmin Connect.");
  });

  it("Gedaan on a HOLD row removes it at once and sends PUT .../done for its id", async () => {
    setActiveLang("nl");
    const fn = stubFetch((method, path) => {
      if (method === "PUT") return json({ ...holdOverview, advice: holdOverview.advice.filter((a) => a.id !== HOLD_ID) });
      return path === "/api/strength" ? json(holdOverview) : undefined;
    });
    render(<StrengthView />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Gedaan: romanian deadlift" }));
    expect(screen.queryByText("Blijf op 30 kg: onderrug is gevoelig")).toBeNull();
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", `/api/strength/advice/${encodeURIComponent(HOLD_ID)}/done`, undefined]]));
  });

  it("English: 'Stay at 30 kg: lower back is sensitive'", async () => {
    stubFetch((_m, path) => (path === "/api/strength" ? json(holdOverview) : undefined));
    render(<StrengthView />);
    expect(await screen.findByText("Stay at 30 kg: lower back is sensitive")).toBeInTheDocument();
  });

  it("the Vandaag preview of a HOLD is one clause, as in the app: 'Romanian deadlift: blijf op 30 kg'", () => {
    setActiveLang("nl");
    const held = holdOverview.advice.find((a) => a.id === HOLD_ID)!;
    expect(advicePreview(nl.strength, held)).toBe("Romanian deadlift: blijf op 30 kg");
  });

  it("every ADR 0015 fixture advice carries part: null", () => {
    expect((overview as unknown as Strength).advice.every((a) => a.part === null)).toBe(true);
  });
});
