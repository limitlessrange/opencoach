// D79 section 1: Meldingen is a group with one row on the settings root, between Coach and Koppelingen; its value follows the state.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SettingsPage from "@/app/settings/page";
import MeldingenPage from "@/app/settings/meldingen/page";
import { dictionaryFor, setActiveLang } from "@/lib/i18n";
import type { NotificationDevice, NotificationSettings } from "@/lib/api";
import { integrations, json, serve, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/settings",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/lib/i18n/server", () => ({ serverT: async () => dictionaryFor("nl"), titleMeta: async () => ({ title: "" }) }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(2026, 11, 2, 10, 0, 0));
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const settings = (over: Partial<NotificationSettings> = {}): NotificationSettings => ({
  enabled: true,
  types: { workout: true, weighIn: true, bodyCheck: true, garmin: true, week: false, energyLow: false },
  weighCadence: "WEEKLY",
  suggestedWeighCadence: "WEEKLY",
  weighDays: [],
  quietFrom: "21:30",
  quietTo: "07:00",
  dailyCap: 2,
  details: false,
  pausedUntil: null,
  language: "nl",
  ...over,
});
const device = (enabled = true): NotificationDevice => ({ id: 1, label: "iPhone · beginscherm", enabled, createdAt: "2026-12-01T09:00:00", lastSuccessAt: null, lastFailureAt: null });

const routes = (s: NotificationSettings | Response, devices: NotificationDevice[]): Routes => ({
  "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "x", role: "USER", mustChangePassword: false } }),
  "GET /api/integrations": json(integrations()),
  "GET /api/notifications/settings": s instanceof Response ? s : json(s),
  "GET /api/notifications/devices": json(devices),
});
const meldingen = () => screen.getByRole("link", { name: /^Meldingen/ });
const open = async (r: Routes) => {
  serve(r);
  render(await SettingsPage());
};

describe("Instellingen > Meldingen row", () => {
  it("sits between Coach and Koppelingen and opens /settings/meldingen", async () => {
    await open(routes(settings(), [device()]));
    await waitFor(() => expect(meldingen()).toHaveTextContent("Aan"));
    expect(meldingen()).toHaveAttribute("href", "/settings/meldingen");
    const order = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
    expect(order.indexOf("Coach")).toBeLessThan(order.indexOf("Meldingen"));
    expect(order.indexOf("Meldingen")).toBeLessThan(order.indexOf("Koppelingen"));
  });

  it("value: Uit when everything is off", async () => {
    await open(routes(settings({ enabled: false }), [device()]));
    await waitFor(() => expect(meldingen()).toHaveTextContent("Uit"));
  });

  it("value: Stil tot ... while paused", async () => {
    await open(routes(settings({ pausedUntil: "2026-12-03T07:00:00" }), [device()]));
    await waitFor(() => expect(meldingen()).toHaveTextContent("Stil tot morgen 07:00"));
  });

  it("value: Nog niet aan without an enabled device", async () => {
    await open(routes(settings(), [device(false)]));
    await waitFor(() => expect(meldingen()).toHaveTextContent("Nog niet aan"));
  });

  it("a failing read leaves the row without a value (the page still opens)", async () => {
    await open(routes(json({ code: "X" }, 500), []));
    await waitFor(() => expect(meldingen()).toBeInTheDocument());
    expect(meldingen()).toHaveTextContent(/^Meldingen$/);
  });
});

describe("the Meldingen page", () => {
  it("is titled Meldingen with the back link to Instellingen", async () => {
    serve(routes(settings(), [device()]));
    render(await MeldingenPage());
    expect(screen.getByRole("heading", { level: 1, name: "Meldingen" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Instellingen/ })).toHaveAttribute("href", "/settings");
    expect(await screen.findByText("Aan op 1 apparaat.")).toBeInTheDocument();
  });
});
