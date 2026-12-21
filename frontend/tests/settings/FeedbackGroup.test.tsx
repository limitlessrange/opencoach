// ADR 0032 section 1: the Instellingen row shows only when GET /api/feedback says available.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "@/app/settings/page";
import { FeedbackGroup } from "@/components/settings/SettingsGroups";
import { dictionaryFor, setActiveLang } from "@/lib/i18n";
import { integrations, json, problem, serve, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/settings",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/lib/i18n/server", () => ({ serverT: async () => dictionaryFor("nl"), titleMeta: async () => ({ title: "" }) }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const row = () => screen.queryByRole("link", { name: "Feedback geven" });
const session = json({ authEnabled: true, authenticated: true, user: { username: "x", role: "USER", mustChangePassword: false } });

describe("Instellingen > Feedback row", () => {
  it("the row shows only when available (loading, false, failure, network error -> nothing)", async () => {
    // loading: the read never answers
    serve({ "GET /api/feedback": (() => new Promise(() => undefined)) as unknown as () => Response });
    const loading = render(<FeedbackGroup />);
    expect(row()).toBeNull();
    expect(screen.queryByText("Feedback")).toBeNull();
    loading.unmount();

    for (const answer of [json({ available: false, screenshots: false, dailyLimit: 5 }), problem(500, "X"), problem(401, "UNAUTHENTICATED"), new Error("down")]) {
      serve({ "GET /api/feedback": answer });
      const view = render(<FeedbackGroup />);
      await new Promise((r) => setTimeout(r, 20));
      expect(row()).toBeNull();
      expect(screen.queryByRole("alert")).toBeNull();
      view.unmount();
    }

    serve({ "GET /api/feedback": json({ available: true, screenshots: true, dailyLimit: 5 }) });
    render(<FeedbackGroup />);
    expect(await screen.findByRole("link", { name: "Feedback geven" })).toHaveAttribute("href", "/settings/feedback");
    expect(screen.getByRole("heading", { level: 2, name: "Feedback" })).toBeInTheDocument();
  });

  it("sits directly above Over on the settings root", async () => {
    const r: Routes = {
      "GET /api/auth/session": session,
      "GET /api/integrations": json(integrations()),
      "GET /api/feedback": json({ available: true, screenshots: true, dailyLimit: 5 }),
    };
    serve(r);
    render(await SettingsPage());
    await waitFor(() => expect(row()).not.toBeNull());
    const order = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
    expect(order.indexOf("Feedback")).toBeGreaterThan(-1);
    expect(order[order.indexOf("Feedback") + 1]).toBe(dictionaryFor("nl").settings.groups.about);
  });
});
