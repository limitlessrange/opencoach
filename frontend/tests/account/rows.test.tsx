// ADR 0049 section 1.4 "Where": the two rows, drawn only with login on; the login page says "Je account is verwijderd." once.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { LoginForm } from "@/components/auth/LoginForm";
import { DataGroup } from "@/components/settings/SettingsGroups";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionOff, sessionOn, stubApi } from "./helpers";

const route = vi.hoisted(() => ({ search: "" }));
vi.mock("next/navigation", () => ({
  usePathname: () => "/settings",
  useSearchParams: () => new URLSearchParams(route.search),
}));

const t = () => dictionaries.nl.account;
beforeEach(() => {
  setActiveLang("nl");
  route.search = "";
  window.history.replaceState(null, "", "/");
});
afterEach(() => vi.restoreAllMocks());

describe("Instellingen > Account: the last row", () => {
  it("login on: 'Account verwijderen' is the last row, below 'Overal uitloggen', and leads to its page", async () => {
    stubApi({ "GET /api/auth/session": sessionOn });
    const { container } = render(<AccountCard />);
    const link = await screen.findByRole("link", { name: t().delete.title });
    expect(link).toHaveAttribute("href", "/settings/account-verwijderen");
    const rows = Array.from(container.querySelectorAll(".auth-actions > .auth-row")).map((r) => r.textContent);
    expect(rows[rows.length - 1]).toBe(t().delete.title);
    expect(rows).toContain(dictionaries.nl.auth.account.logoutAll);
    expect(rows.indexOf(dictionaries.nl.auth.account.logoutAll)).toBeLessThan(rows.indexOf(t().delete.title));
  });

  it("login off: the card is not drawn, so neither is the row", async () => {
    const fetch = stubApi({ "GET /api/auth/session": sessionOff });
    render(<AccountCard />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    expect(screen.queryByRole("link", { name: t().delete.title })).toBeNull();
  });
});

describe("Instellingen > Gegevens: the download row", () => {
  it("login on: 'Je gegevens downloaden' leads to its page", async () => {
    stubApi({ "GET /api/auth/session": sessionOn });
    render(<DataGroup>{null}</DataGroup>);
    const link = await screen.findByRole("link", { name: t().export.title });
    expect(link).toHaveAttribute("href", "/settings/downloaden");
  });

  it("login off: no row", async () => {
    const fetch = stubApi({ "GET /api/auth/session": sessionOff });
    render(<DataGroup>{null}</DataGroup>);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(screen.queryByRole("link", { name: t().export.title })).toBeNull();
  });

  it("a failed session read draws no row (nothing is asked of a server that does not answer)", async () => {
    const fetch = stubApi({
      "GET /api/auth/session": () => {
        throw new TypeError("network");
      },
    });
    render(<DataGroup>{null}</DataGroup>);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(screen.queryByRole("link", { name: t().export.title })).toBeNull();
  });
});

describe("the login page after a delete", () => {
  const loggedOut = () => stubApi({ "GET /api/auth/session": () => Response.json({ authEnabled: true, authenticated: false, user: null }) });

  it("says 'Je account is verwijderd.' once: the mark leaves the address, so a reload shows no line", async () => {
    loggedOut();
    route.search = "deleted=1";
    window.history.replaceState(null, "", "/login?deleted=1");
    const first = render(<LoginForm />);
    expect(screen.getByRole("status")).toHaveTextContent(t().delete.done);
    await waitFor(() => expect(window.location.search).toBe(""));
    first.unmount();
    route.search = window.location.search; // the reload reads the cleaned address
    render(<LoginForm />);
    expect(screen.queryByText(t().delete.done)).toBeNull();
  });

  it("an ordinary login page has no such line", () => {
    loggedOut();
    render(<LoginForm />);
    expect(screen.queryByText(t().delete.done)).toBeNull();
  });

  it("keeps the rest of the address (next) when the mark goes", async () => {
    loggedOut();
    route.search = "deleted=1&next=%2Fday";
    window.history.replaceState(null, "", "/login?deleted=1&next=%2Fday");
    render(<LoginForm />);
    await waitFor(() => expect(window.location.search).toBe("?next=%2Fday"));
  });
});
