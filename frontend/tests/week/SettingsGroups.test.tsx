// ADR 0028 item 9: Instellingen as the app's root: Account · Coach · Koppelingen · Gegevens · Taal · Beheer (admin) · Over.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "@/app/settings/page";
import { dictionaryFor, setActiveLang } from "@/lib/i18n";
import { integrations, json, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/settings",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/lib/i18n/server", () => ({ serverT: async () => dictionaryFor("nl"), titleMeta: async () => ({ title: "" }) }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const session = (role: "ADMIN" | "USER") => json({ authEnabled: true, authenticated: true, user: { username: "x", role, mustChangePassword: false } });
const routes = (role: "ADMIN" | "USER"): Routes => ({
  "GET /api/auth/session": session(role),
  "GET /api/integrations": json(integrations()),
  "GET /api/admin/setup": json({ mealie: { defaultUrl: null, managedBy: null } }),
  "GET /api/admin/users": json([]),
});

/** The group words and card titles in page order (every h2). */
const order = () => screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
const index = (names: string[]) => names.map((n) => order().indexOf(n));
const rendered = async (role: "ADMIN" | "USER") => {
  serve(routes(role));
  render(await SettingsPage());
  await waitFor(() => expect(screen.getByRole("link", { name: /^Coach/ })).toHaveTextContent("Aan"));
};

describe("Settings regrouped as the app (ADR 0028 item 9)", () => {
  it("a user sees Account, Coach, Koppelingen, Gegevens, Taal, Over in that order and no Beheer", async () => {
    await rendered("USER");
    await screen.findByRole("heading", { level: 2, name: "Account" });
    expect(order()[0]).toBe("Account");
    const names = ["Coach", "Koppelingen", "Gegevens", "Taal", "Over"];
    const at = index(names);
    expect(at.every((i) => i >= 0)).toBe(true);
    expect([...at].sort((a, b) => a - b)).toEqual(at);
    expect(order()).not.toContain("Beheer");
    expect(screen.queryByRole("heading", { level: 2, name: "Gebruikers" })).toBeNull();
  });

  it("an admin also sees Beheer (users, the Mealie default) between Taal and Over", async () => {
    await rendered("ADMIN");
    await screen.findByRole("heading", { level: 2, name: "Beheer" });
    const names = ["Coach", "Koppelingen", "Gegevens", "Taal", "Beheer", "Over"];
    const at = index(names);
    expect(at.every((i) => i >= 0)).toBe(true);
    expect([...at].sort((a, b) => a - b)).toEqual(at);
    const beheer = order().indexOf("Beheer");
    expect(order().indexOf("Over")).toBeGreaterThan(beheer + 1); // cards sit between the group word and Over
    expect(await screen.findByRole("heading", { level: 2, name: "Mealie-adres voor deze server" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 2, name: "Gebruikers" })).toBeInTheDocument();
  });

  it("every previous setting is still reachable: coach, setup, koppelingen, language, sync, Garmin key, Over text", async () => {
    await rendered("USER");
    const hrefs = screen.getAllByRole("link").map((l) => l.getAttribute("href"));
    expect(hrefs).toEqual(expect.arrayContaining(["/settings/coach", "/setup", "/settings/koppelingen"]));
    expect(screen.getByRole("radio", { name: "Nederlands" })).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "English" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 2, name: "Synchronisatie" })).toBeInTheDocument();
    expect(screen.getByText("Lettertype")).toBeInTheDocument();
    expect(screen.getByText(/^Je gegevens staan op de server waar deze app draait, niet bij een bedrijf\. Geen analyse, geen reclame\..*Zoekwoorden en barcodes gaan naar Open Food Facts\.$/)).toBeInTheDocument();
    expect(document.body.textContent).not.toContain("eigen netwerk");
  });

  it("Koppelingen shows Agenda's and Mealie rows to the Koppelingen page", async () => {
    await rendered("USER");
    expect(screen.getByRole("link", { name: /^Agenda's/ })).toHaveAttribute("href", "/settings/koppelingen");
    expect(screen.getByRole("link", { name: /^Mealie/ })).toHaveAttribute("href", "/settings/koppelingen");
  });

  it("Coach and Koppelingen share one read of the integrations, and Gegevens is one heading (review)", async () => {
    const fetch = serve(routes("USER"));
    render(await SettingsPage());
    await waitFor(() => expect(screen.getByRole("link", { name: /^Coach/ })).toHaveTextContent("Aan"));
    expect(fetch.calls().filter((c) => c === "GET /api/integrations")).toHaveLength(1);
    expect(order().filter((h) => h === "Gegevens")).toHaveLength(1);
  });
});
