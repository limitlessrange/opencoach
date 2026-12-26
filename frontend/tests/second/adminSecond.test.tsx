// ADR 0049 section 3.6 (Gebruikers and Veiligheid rows): an admin sees who has a second step, takes it away on request, and the Veiligheid item has words for OK and ACT.
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SecuritySettings } from "@/components/settings/SecuritySettings";
import { UsersCard } from "@/components/settings/UsersCard";
import { getSecurity, listUsers, securityVerdict, type AdminUser, type Security } from "@/lib/admin";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { stubApi } from "../account/helpers";
import { noContent, problem, second } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/settings/veiligheid", useSearchParams: () => new URLSearchParams() }));

const en = dictionaries.en;
const w = en.second;
const sec = en.admin.security;
const SAM = second.adminUser as AdminUser;
const OWNER: AdminUser = { ...SAM, id: 1, username: "owner", role: "ADMIN", secondFactor: true };
const sessionOwner = () => Response.json({ authEnabled: true, authenticated: true, user: { username: "owner", role: "ADMIN" } });
const rowOf = (name: string) => screen.getByRole("rowheader", { name: new RegExp(name) }).closest("tr") as HTMLElement;
const callsOf = (fn: ReturnType<typeof stubApi>, key: string) => fn.mock.calls.filter((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}` === key);

beforeEach(() => setActiveLang("en"));
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("Gebruikers: the second step", () => {
  it("a user with a second step shows second.adminOn and second.adminReset; one without shows neither", async () => {
    stubApi({
      "GET /api/auth/session": sessionOwner,
      "GET /api/admin/users": () => Response.json([OWNER, SAM, { ...SAM, id: 3, username: "kim", secondFactor: false }]),
    });
    render(<UsersCard />);
    await screen.findByRole("table");
    expect(within(rowOf("sam")).getByText(w.adminOn)).toBeInTheDocument();
    expect(within(rowOf("sam")).getByRole("button", { name: w.adminReset })).toBeInTheDocument();
    expect(within(rowOf("kim")).queryByText(w.adminOn)).toBeNull();
    expect(within(rowOf("kim")).queryByRole("button", { name: w.adminReset })).toBeNull();
  });

  it("your own row shows second.adminOn but no reset", async () => {
    stubApi({ "GET /api/auth/session": sessionOwner, "GET /api/admin/users": () => Response.json([OWNER, SAM]) });
    render(<UsersCard />);
    await screen.findByRole("table");
    expect(within(rowOf("owner")).getByText(w.adminOn)).toBeInTheDocument();
    expect(within(rowOf("owner")).queryByRole("button", { name: w.adminReset })).toBeNull();
  });

  it("an older server that sends no secondFactor reads as off: no badge, no button", async () => {
    const { secondFactor: _gone, ...old } = SAM; // eslint-disable-line @typescript-eslint/no-unused-vars
    stubApi({ "GET /api/auth/session": sessionOwner, "GET /api/admin/users": () => Response.json([OWNER, old]) });
    render(<UsersCard />);
    await screen.findByRole("table");
    expect(within(rowOf("sam")).queryByText(w.adminOn)).toBeNull();
    expect(within(rowOf("sam")).queryByRole("button", { name: w.adminReset })).toBeNull();
    expect((await listUsers())[1].secondFactor).toBe(false);
  });

  it("tap second.adminReset: asks with the name first (nothing sent), cancel closes it", async () => {
    const fn = stubApi({ "GET /api/auth/session": sessionOwner, "GET /api/admin/users": () => Response.json([OWNER, SAM]) });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: w.adminReset }));
    expect(screen.getByText(w.adminResetConfirm.replaceAll("{name}", "sam"))).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: en.admin.users.extra.cancel }));
    expect(screen.queryByText(w.adminResetConfirm.replaceAll("{name}", "sam"))).toBeNull();
    expect(callsOf(fn, "DELETE /api/admin/users/2/second-factor")).toHaveLength(0);
  });

  it("confirm: DELETE .../second-factor, then the list is read again and the row is without badge and button", async () => {
    let off = false;
    const fn = stubApi({
      "GET /api/auth/session": sessionOwner,
      "GET /api/admin/users": () => Response.json([OWNER, { ...SAM, secondFactor: !off }]),
      "DELETE /api/admin/users/2/second-factor": () => {
        off = true;
        return noContent();
      },
    });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: w.adminReset }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: w.adminReset }));
    await waitFor(() => expect(within(rowOf("sam")).queryByText(w.adminOn)).toBeNull());
    expect(callsOf(fn, "DELETE /api/admin/users/2/second-factor")).toHaveLength(1);
    await waitFor(() => expect(callsOf(fn, "GET /api/admin/users")).toHaveLength(2));
    expect(within(rowOf("sam")).queryByRole("button", { name: w.adminReset })).toBeNull();
  });

  it("409 CANNOT_CHANGE_SELF: the server's words, the row keeps its state", async () => {
    stubApi({
      "GET /api/auth/session": sessionOwner,
      "GET /api/admin/users": () => Response.json([OWNER, SAM]),
      "DELETE /api/admin/users/2/second-factor": () => problem(409, "CANNOT_CHANGE_SELF"),
    });
    render(<UsersCard />);
    await screen.findByRole("table");
    fireEvent.click(within(rowOf("sam")).getByRole("button", { name: w.adminReset }));
    fireEvent.click(within(screen.getByRole("group")).getByRole("button", { name: w.adminReset }));
    expect(await screen.findByRole("alert")).toHaveTextContent(en.admin.err.CANNOT_CHANGE_SELF);
    expect(within(rowOf("sam")).getByText(w.adminOn)).toBeInTheDocument();
  });
});

describe("Veiligheid: the second step item (ADR 0049 section 3.2)", () => {
  const wire = (secondFactor: unknown) => ({ loginRole: { state: "OK" }, backup: { state: "OK", lastAt: "2026-12-14T02:15:04Z" }, secondFactor, version: "0.1.0" });
  const serve = (secondFactor: unknown) =>
    stubApi({ "GET /api/admin/security": () => Response.json(wire(secondFactor)), "GET /api/auth/session": sessionOwner });
  const item = () => screen.getByRole("heading", { level: 2, name: sec.secondFactor.title }).closest("section") as HTMLElement;

  it("OK: the state word and security.secondFactor.ok with the admin count", async () => {
    serve(second.security.ok);
    render(<SecuritySettings />);
    await screen.findByText(sec.intro);
    expect(within(item()).getByText(sec.state.ok)).toBeInTheDocument();
    expect(within(item()).getByText(sec.secondFactor.ok.replace("{n}", "2"))).toBeInTheDocument();
  });

  it("ACT: security.secondFactor.act with how many lack it and how many there are", async () => {
    serve(second.security.act);
    render(<SecuritySettings />);
    await screen.findByText(sec.intro);
    expect(within(item()).getByText(sec.state.act)).toBeInTheDocument();
    expect(within(item()).getByText(sec.secondFactor.act.replace("{without}", "1").replace("{n}", "2"))).toBeInTheDocument();
  });

  it("an older server (NOT_AVAILABLE) keeps its words", async () => {
    serve(second.security.olderServer);
    render(<SecuritySettings />);
    await screen.findByText(sec.intro);
    expect(within(item()).getByText(sec.state.notAvailable)).toBeInTheDocument();
    expect(within(item()).getByText(sec.secondFactor.notAvailable.replace("{n}", "2"))).toBeInTheDocument();
  });

  it("getSecurity reads the three states and adminsWithout; a count that is missing is null", async () => {
    serve(second.security.act);
    expect((await getSecurity()).secondFactor).toEqual({ state: "ACT", unrecognised: false, admins: 2, adminsWithout: 1 });
    serve(second.security.olderServer);
    expect((await getSecurity()).secondFactor).toMatchObject({ state: "NOT_AVAILABLE", adminsWithout: null });
  });

  it("the verdict counts a second step in ACT as one item needing action", () => {
    const base: Security = {
      loginRole: { state: "OK", unrecognised: false },
      backup: { state: "OK", unrecognised: false, lastAt: null },
      secondFactor: { state: "ACT", unrecognised: false, admins: 2, adminsWithout: 1 },
      version: "1",
    };
    expect(securityVerdict(base, "OK")).toEqual({ kind: "act", n: 1 });
    expect(securityVerdict({ ...base, secondFactor: { ...base.secondFactor, state: "OK" } }, "OK")).toEqual({ kind: "ok" });
  });
});
