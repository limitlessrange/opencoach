import { render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StrengthLine } from "@/components/status/TodayView";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import { setActiveLang } from "@/lib/i18n";
import { fixtures, json, stubFetch } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), useSearchParams: () => new URLSearchParams() }));

describe("Vandaag strength line", () => {
  it("shows one line linking to /workouts/strength when advice is open", async () => {
    setActiveLang("nl");
    stubFetch(() => json(fixtures.overview));
    render(<StrengthLine />);
    const link = await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
    expect(link).toHaveTextContent("Dumbbell bench press 18 → 20 kg en 1 ander voorstel");
    expect(link).toHaveAttribute("href", "/workouts/strength");
    expect(screen.getAllByRole("link")).toHaveLength(1);
  });

  it("says 1 exercise in the singular", async () => {
    stubFetch(() => json({ ...fixtures.overview, advice: fixtures.overview.advice.slice(0, 1) }));
    render(<StrengthLine />);
    expect(await screen.findByRole("link", { name: /Strength: 1 suggestion(?!s)/ })).toBeInTheDocument();
  });

  it.each([
    ["no advice", () => json(fixtures.empty)],
    ["exercises but no open advice", () => json({ ...fixtures.overview, advice: [] })],
    ["a server error", () => json({}, 500)],
    ["an unreachable backend", () => new Error("down")],
  ])("is silent with %s", async (_name, answer) => {
    const fn = stubFetch(answer);
    const { container } = render(<StrengthLine />);
    await waitFor(() => expect(fn).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(container).toBeEmptyDOMElement();
  });
});

describe("Trainingen door", () => {
  it("links to Kracht from the workouts list", async () => {
    stubFetch((_m, path) => (path === "/api/strength" ? json(fixtures.empty) : json({ workouts: [], nextBefore: null, types: [] })));
    render(<WorkoutList />);
    expect(await screen.findByRole("link", { name: /Strength/ })).toHaveAttribute("href", "/workouts/strength");
  });

  it("previews the open suggestions once /api/strength answers, as the app's door does", async () => {
    stubFetch((_m, path) => (path === "/api/strength" ? json(fixtures.overview) : json({ workouts: [], nextBefore: null, types: [] })));
    render(<WorkoutList />);
    expect(await screen.findByRole("link", { name: /2 suggestions open/ })).toHaveAttribute("href", "/workouts/strength");
  });
});
