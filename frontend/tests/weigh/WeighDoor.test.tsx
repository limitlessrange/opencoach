// D80 section 1: the Weegdagen door on Gewicht, after the "Afvallen of aankomen" door.
import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, plain, serve } from "../food/fixtures";
import { profile, weight } from "../week/fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => vi.restoreAllMocks());

const open = async (p: ReturnType<typeof profile>) => {
  serve({ "GET /api/weight": json(weight()), "GET /api/coach/profile": json(p), "GET /api/food": json(day()), "GET /api/food/target/history?weeks=8": json(history()) });
  render(<WeightView />);
  await screen.findByRole("heading", { level: 1, name: "Gewicht" });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
};

describe("Gewicht: the Weegdagen door", () => {
  it("opens the profile form at the picker, shows the days, and comes after the pace door", async () => {
    await open(profile({ weighDays: [1, 3, 5] }));
    const door = screen.getByRole("link", { name: /^Weegdagen/ });
    expect(door).toHaveAttribute("href", "/settings/coach?edit=weighDays&from=gewicht");
    expect(plain(door.textContent)).toBe("WeegdagenMa, wo, vr");
    const pace = screen.getByRole("link", { name: /^Afvallen of aankomen/ });
    expect(pace.compareDocumentPosition(door) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("no days: 'Geen vaste dagen'", async () => {
    await open(profile({ weighDays: [] }));
    expect(plain(screen.getByRole("link", { name: /^Weegdagen/ }).textContent)).toBe("WeegdagenGeen vaste dagen");
  });

  it("an older server (no weighDays): no door", async () => {
    await open(profile());
    expect(screen.queryByRole("link", { name: /^Weegdagen/ })).toBeNull();
  });
});
