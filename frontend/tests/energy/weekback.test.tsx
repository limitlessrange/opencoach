// ADR 0034 section 1.2: with six tabs (Energie, Eten, Week) Week leaves the phone bar, so its page carries the way back to
// Vandaag (hidden from 700 px by CSS); with five tabs it has none.
import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import { refreshFunctions } from "@/lib/functions";
import { setActiveLang } from "@/lib/i18n";
import { functionsAllOn } from "../functions/fixtures";
import { integrations, json, profile, serve, weekResponse, weight, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div /> }));

beforeEach(() => setActiveLang("nl"));

const routes = (functions: unknown): Routes => ({
  "GET /api/functions": json(functions),
  "GET /api/week": json(weekResponse()),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
});

describe("the Week page with six tabs", () => {
  it("has a back link to Vandaag, phone only", async () => {
    serve(routes(functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 })));
    await refreshFunctions();
    render(<WeekView />);
    const back = await screen.findByRole("link", { name: /Vandaag/ });
    expect(back).toHaveAttribute("href", "/");
    expect(back).toHaveClass("ui-back-phone");
  });

  it("has none with five tabs (Energie off): Week is in the bar", async () => {
    serve(routes(functionsAllOn()));
    await refreshFunctions();
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.queryByRole("link", { name: /Vandaag/ })).not.toBeInTheDocument();
  });
});
