// ADR 0023 section 9: a busy span with a sport reads "Yoga 19:00–20:00" (visible) and "Yoga 19:00 tot 20:00" (spoken).
import { render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import { setActiveLang } from "@/lib/i18n";
import { integrations, json, nextWeek, profile, serve, TODAY, weekResponse, weight, type Routes } from "./fixtures";
import type { BusyInterval } from "@/lib/api";
import { drawn } from "../drawnRange";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function routes(busy: BusyInterval[]): Routes {
  const current = weekResponse();
  return {
    "GET /api/week": json({ ...current, days: current.days.map((d) => (d.date === TODAY ? { ...d, busy } : d)) }),
    "GET /api/week?week=2026-W50": json(nextWeek()),
    "GET /api/integrations": json(integrations()),
    "GET /api/coach/profile": json(profile()),
    "GET /api/weight": json(weight()),
  };
}

async function todayGroup(busy: BusyInterval[]) {
  serve(routes(busy));
  const { container } = render(<WeekView />);
  await screen.findByRole("heading", { level: 1 });
  const li = container.querySelector(`.wk-days > li[data-date='${TODAY}']`) as HTMLElement;
  return { li, label: li.querySelector("[role=group]")?.getAttribute("aria-label") ?? "" };
}

describe("Week: busy spans with a sport", () => {
  it("shows the sport word in front of the time and speaks it", async () => {
    const { li, label } = await todayGroup([{ start: "19:00", end: "20:00", sport: "YOGA" }]);
    expect(li.querySelector(".wk-sportline")?.textContent).toBe(drawn("Yoga 19:00–20:00"));
    expect(label).toContain("Yoga 19:00 tot 20:00");
    expect(label).not.toContain("Bezet 19:00");
  });

  it("OTHER reads 'Sport', not 'Anders'", async () => {
    const { li, label } = await todayGroup([{ start: "18:00", end: "19:00", sport: "OTHER" }]);
    expect(li.querySelector(".wk-sportline")?.textContent).toBe(drawn("Sport 18:00–19:00"));
    expect(label).toContain("Sport 18:00 tot 19:00");
  });

  it("mixes sport and plain spans; a plain span (null or absent) keeps the old look and label", async () => {
    const { li, label } = await todayGroup([
      { start: "09:00", end: "17:30", sport: null },
      { start: "17:45", end: "18:00" },
      { start: "19:00", end: "20:00", sport: "YOGA" },
    ]);
    expect(li.querySelectorAll(".wk-sportline span")).toHaveLength(1);
    expect(li.querySelectorAll(".wk-busy")).toHaveLength(3);
    expect(label).toBe("Dinsdag 1 december, vandaag. Advies: Rustige dag. Bezet 09:00 tot 17:30. Bezet 17:45 tot 18:00. Yoga 19:00 tot 20:00.");
  });

  it("plain spans only: no sport line at all", async () => {
    const { li, label } = await todayGroup([{ start: "09:00", end: "17:30", sport: null }]);
    expect(li.querySelector(".wk-sportline")).toBeNull();
    expect(label).toContain("Bezet 09:00 tot 17:30.");
  });

  it("English: 'Yoga 19:00 to 20:00'", async () => {
    setActiveLang("en");
    const { label } = await todayGroup([{ start: "19:00", end: "20:00", sport: "YOGA" }]);
    expect(label).toContain("Yoga 19:00 to 20:00");
  });
});
