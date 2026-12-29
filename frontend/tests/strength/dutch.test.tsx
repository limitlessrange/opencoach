import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ExerciseView } from "@/components/strength/ExerciseView";
import { StrengthView } from "@/components/strength/StrengthView";
import { setActiveLang } from "@/lib/i18n";
import { fixtures, json, stubFetch } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

describe("Dutch Kracht", () => {
  it("the overview speaks Dutch: the example advice sentence, Gedaan / Negeren, the exercise rows", async () => {
    setActiveLang("nl");
    stubFetch(() => json(fixtures.overview));
    render(<StrengthView />);
    expect(await screen.findByRole("heading", { level: 1, name: "Kracht" })).toBeInTheDocument();
    expect(await screen.findByText("2 oefeningen kunnen zwaarder.")).toBeInTheDocument();
    expect(document.querySelector(".ui-head-deck")).toHaveTextContent("2 oefeningen kunnen zwaarder. Pas 1 workout aan in Garmin Connect.");
    expect(screen.getByText("Werk ‘Kracht Blok 1 - Dag B’ bij")).toBeInTheDocument();
    expect(screen.getByText("Dumbbell bench press 18 → 20 kg")).toBeInTheDocument();
    expect(screen.getByText(/3 × 12 gehaald · 21 nov/)).toBeInTheDocument();
    expect(screen.getByText("Volgende keer zwaarder")).toBeInTheDocument();
    expect(screen.getByText("Goblet squat 16 → 18 kg")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "Voorstellen" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Aangepast: Kracht Blok 1 - Dag B" })).toHaveTextContent("Aangepast");
    expect(screen.getByRole("button", { name: "Gedaan: goblet squat" })).toHaveTextContent("Gedaan");
    expect(screen.getByRole("button", { name: "Negeren: dumbbell bench press" })).toHaveTextContent("Negeren");
    const rows = within(screen.getByRole("list", { name: "Oefeningen" })).getAllByRole("link");
    // the bench press is pinned in the real fixture (K16): it sits under Vastgezet, not under Oefeningen
    const pinned = within(screen.getByRole("list", { name: "Vastgezet" })).getAllByRole("link");
    expect(pinned).toHaveLength(1);
    expect(pinned[0].querySelector(".kr-pin-max")?.textContent?.replace(/ /g, " ")).toBe("geschat max 25 kg");
    expect(rows).toHaveLength(4);
    expect(rows[0]).toHaveTextContent("9 trainingen · laatst 21 nov");
    expect(rows[0]).toHaveTextContent("gelijk");
    expect(rows[1]).toHaveTextContent("2 trainingen");
    expect(rows[1]).toHaveTextContent("voorstel open");
    expect(rows[2]).toHaveTextContent("Eigen gewicht");
  });

  it("the empty state, the settings form and the range control are Dutch", async () => {
    setActiveLang("nl");
    stubFetch(() => json(fixtures.empty));
    const { unmount } = render(<StrengthView />);
    expect(await screen.findByText(/Sets die je op je horloge opneemt verschijnen hier/)).toBeInTheDocument();
    unmount();
    stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey="BENCH_PRESS.DUMBBELL_BENCH_PRESS" />);
    expect(await screen.findByRole("heading", { level: 2, name: "Herhalingen en sets" })).toBeInTheDocument();
    expect(screen.getByText("Uit je Garmin-workout")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Opslaan" })).toBeInTheDocument();
    expect(screen.getByLabelText("Herhalingen: minimaal")).toBeInTheDocument();
    expect(within(screen.getByRole("radiogroup", { name: "Periode" })).getAllByRole("radio").map((r) => r.textContent)).toEqual(["3 m", "6 m", "1 j"]);
    expect(screen.getByRole("region", { name: "Zwaarste gewicht, 6 maanden" })).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Zwaarste gewicht per training: van 16 naar 18 kg in 9 trainingen" })).toBeInTheDocument();
    expect(screen.getAllByText("Kracht Blok 1 - Dag B").length).toBeGreaterThan(0);
  });
});
