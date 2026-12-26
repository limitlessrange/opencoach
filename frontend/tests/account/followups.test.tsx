// #45 review fixes: a failed session read is not "login off", and a refused download comes back as ?failed=<code>.
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DeleteAccount } from "@/components/settings/DeleteAccount";
import { ExportSettings } from "@/components/settings/ExportSettings";
import { DataGroup } from "@/components/settings/SettingsGroups";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionOn, stubApi } from "./helpers";

const t = () => dictionaries.nl.account;
beforeEach(() => {
  setActiveLang("nl");
  window.history.replaceState(null, "", "/settings/downloaden");
});
afterEach(() => vi.restoreAllMocks());

const down = () => {
  throw new TypeError("network");
};

describe("a failed session read", () => {
  it("download page: says so with a retry that reads again and draws the form after a good answer", async () => {
    let n = 0;
    stubApi({ "GET /api/auth/session": () => (++n === 1 ? down() : sessionOn()) });
    render(<ExportSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(t().unreachable);
    expect(screen.queryByLabelText(t().password)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    expect(await screen.findByLabelText(t().password)).toBeInTheDocument();
  });

  it("delete page: says so with a retry", async () => {
    let n = 0;
    stubApi({ "GET /api/auth/session": () => (++n === 1 ? down() : sessionOn()), "GET /api/account": () => Response.json({ delete: "ALLOWED" }) });
    render(<DeleteAccount />);
    expect(await screen.findByRole("alert")).toHaveTextContent(t().unreachable);
    fireEvent.click(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    expect(await screen.findByLabelText(t().password)).toBeInTheDocument();
  });

  it("the rows stay hidden", async () => {
    const fetch = stubApi({ "GET /api/auth/session": down, "GET /api/account/retention": () => Response.json({ history: null, chats: null }) });
    render(<DataGroup>{null}</DataGroup>);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    await new Promise((r) => setTimeout(r, 0));
    expect(screen.queryByRole("link", { name: t().export.title })).toBeNull();
  });
});

describe("the line of a refused download", () => {
  const open = async (search: string) => {
    window.history.replaceState(null, "", `/settings/downloaden${search}`);
    stubApi({ "GET /api/auth/session": sessionOn });
    render(<ExportSettings />);
    await screen.findByLabelText(t().password);
  };

  it("?failed=EXPORT_BUSY shows err.EXPORT_BUSY once and cleans the address", async () => {
    await open("?failed=EXPORT_BUSY");
    expect(screen.getByRole("alert")).toHaveTextContent(t().err.EXPORT_BUSY);
    await waitFor(() => expect(window.location.search).toBe(""));
  });

  it("any other code, known or not, shows export.failed and is never echoed", async () => {
    await open("?failed=EXPORT_TICKET_GONE");
    expect(screen.getByRole("alert")).toHaveTextContent(t().export.failed);
    expect(document.body.textContent).not.toContain("EXPORT_TICKET_GONE");
    await waitFor(() => expect(window.location.search).toBe(""));
  });

  it("an unknown code: export.failed, nothing of it on the page", async () => {
    await open("?failed=%3Cb%3Ehack%3C%2Fb%3E");
    expect(screen.getByRole("alert")).toHaveTextContent(t().export.failed);
    expect(document.body.textContent).not.toContain("hack");
  });

  it("no mark, no line", async () => {
    await open("");
    expect(screen.queryByRole("alert")).toBeNull();
  });
});
