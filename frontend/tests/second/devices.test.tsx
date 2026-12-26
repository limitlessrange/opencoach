// ADR 0049 section 3.6, "Apparaten": the list, ending one and all others, the re-read after every answer, 404 SESSION_NOT_FOUND, 409 SESSION_IS_CURRENT,
// an older server, the gate (login off, mustChangePassword), late answers.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { DevicesSettings } from "@/components/settings/DevicesSettings";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionOff, sessionOn, stubApi, type Handler } from "../account/helpers";
import { deferred, noContent, problem, sessions } from "./helpers";

const t = () => dictionaries.nl.devices;
const a = () => dictionaries.nl.account;
const LIST = "GET /api/auth/sessions";
const SESSION = "GET /api/auth/session";
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const list = (s: typeof sessions.several): Handler => () => Response.json(s);
const without = (...ids: number[]) => ({ sessions: sessions.several.sessions.filter((s) => !ids.includes(s.id)) });
const calls = (fetch: ReturnType<typeof stubApi>, key: string) => fetch.mock.calls.filter((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}` === key).length;

async function open(routes: Record<string, Handler>) {
  const fetch = stubApi({ [SESSION]: sessionOn, ...routes });
  const utils = render(<DevicesSettings />);
  return { fetch, ...utils };
}
const ready = () => screen.findByText(t().intro);
const endButton = (name: string) => screen.getByRole("button", { name: `${t().end}: ${name}` });

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(sessions.now));
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("the list", () => {
  it("one row per device: the name, 'dit apparaat' behind the current, last used in words (today, yesterday, a date) and since, no clock time", async () => {
    await open({ [LIST]: list(sessions.several) });
    await ready();
    const items = screen.getAllByRole("listitem");
    expect(items).toHaveLength(4);
    expect(items[0]).toHaveTextContent(`Safari · Mac ${t().this}`);
    expect(items[0]).toHaveTextContent("Laatst gebruikt: vandaag");
    expect(items[0]).toHaveTextContent("Ingelogd sinds 20 december 2026");
    expect(items[1]).toHaveTextContent("iPhone");
    expect(items[1]).toHaveTextContent("Laatst gebruikt: vandaag");
    expect(items[2]).toHaveTextContent("Laatst gebruikt: gisteren");
    expect(items[3]).toHaveTextContent("Laatst gebruikt: 3 december 2026");
    expect(screen.queryByText(/\d:\d\d/)).toBeNull();
  });

  it("a null label of a web session reads 'Browser'", async () => {
    await open({ [LIST]: list(sessions.several) });
    await ready();
    expect(screen.getAllByRole("listitem")[3]).toHaveTextContent(`${t().web}`);
  });

  it("an app session without a label is called 'App'; a lone device says so and offers no end button", async () => {
    await open({ [LIST]: list(sessions.onlyThis) });
    await ready();
    expect(screen.getByRole("listitem")).toHaveTextContent(`${t().app} ${t().this}`);
    expect(screen.getByText(t().onlyThis)).toBeInTheDocument();
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("the current device has no end button; the others have one and there is 'Alle andere apparaten uitloggen'", async () => {
    await open({ [LIST]: list(sessions.several) });
    await ready();
    expect(screen.getAllByRole("button", { name: new RegExp(`^${t().end}:`) })).toHaveLength(3);
    expect(screen.queryByRole("button", { name: `${t().end}: Safari · Mac` })).toBeNull();
    expect(screen.getByRole("button", { name: t().endOthers })).toBeInTheDocument();
    expect(screen.queryByText(t().onlyThis)).toBeNull();
  });
});

describe("ending one device", () => {
  it("asks first (Annuleren has the focus), names the device, and sends nothing before the verb", async () => {
    const { fetch } = await open({ [LIST]: list(sessions.several) });
    await ready();
    await tap(endButton("iPhone"));
    const card = screen.getByRole("alertdialog");
    expect(within(card).getByText("iPhone wordt uitgelogd.")).toBeInTheDocument();
    expect(document.activeElement).toBe(within(card).getAllByRole("button")[0]);
    expect(within(card).getAllByRole("button")[0]).toHaveTextContent(dictionaries.nl.admin.users.extra.cancel);
    expect(calls(fetch, "DELETE /api/auth/sessions/38")).toBe(0);
  });

  it("Annuleren closes the card, ends nothing and gives the focus back to the button that opened it", async () => {
    const { fetch } = await open({ [LIST]: list(sessions.several) });
    await ready();
    const opener = endButton("iPhone");
    await tap(opener);
    await tap(within(screen.getByRole("alertdialog")).getAllByRole("button")[0]);
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(document.activeElement).toBe(opener);
    expect(calls(fetch, "DELETE /api/auth/sessions/38")).toBe(0);
  });

  it("the verb sends DELETE for that id, then reads the list again and the row is gone", async () => {
    let n = 0;
    const { fetch } = await open({
      [LIST]: () => Response.json(n++ === 0 ? sessions.several : without(38)),
      "DELETE /api/auth/sessions/38": noContent,
    });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    await waitFor(() => expect(screen.queryByText("iPhone")).toBeNull());
    expect(calls(fetch, "DELETE /api/auth/sessions/38")).toBe(1);
    expect(calls(fetch, LIST)).toBe(2);
    expect(screen.getAllByRole("listitem")).toHaveLength(3);
  });

  it("404 SESSION_NOT_FOUND counts as done: no error line, the list is read again", async () => {
    let n = 0;
    await open({
      [LIST]: () => Response.json(n++ === 0 ? sessions.several : without(38)),
      "DELETE /api/auth/sessions/38": () => problem(404, "SESSION_NOT_FOUND"),
    });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    await waitFor(() => expect(screen.queryByText("iPhone")).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("409 SESSION_IS_CURRENT says it failed and reads the list again", async () => {
    const { fetch } = await open({ [LIST]: list(sessions.several), "DELETE /api/auth/sessions/38": () => problem(409, "SESSION_IS_CURRENT") });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    await waitFor(() => expect(calls(fetch, LIST)).toBe(2));
  });

  it("an unreachable server says so and the row stays", async () => {
    await open({
      [LIST]: list(sessions.several),
      "DELETE /api/auth/sessions/38": () => {
        throw new TypeError("network");
      },
    });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().unreachable);
    expect(screen.getByText("iPhone")).toBeInTheDocument();
  });

  it("while one row ends it is busy and its button is off; another row's button still works", async () => {
    const hold = deferred<Response>();
    await open({ [LIST]: list(sessions.several), "DELETE /api/auth/sessions/38": () => hold.promise });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    expect(endButton("iPhone")).toBeDisabled();
    expect(screen.getAllByRole("listitem")[1]).toHaveAttribute("aria-busy", "true");
    expect(endButton("Chrome · Windows")).toBeEnabled();
    await act(async () => hold.resolve(noContent()));
  });

  it("a card for a device that is gone from the list closes when the list is read again", async () => {
    const second = deferred<Response>();
    let n = 0;
    await open({
      [LIST]: () => (n++ === 0 ? Response.json(sessions.several) : second.promise),
      "DELETE /api/auth/sessions/40": noContent,
    });
    await ready();
    await tap(endButton("Chrome · Windows"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end })); // its re-read hangs
    await tap(endButton("iPhone")); // a card for iPhone opens meanwhile
    expect(screen.getByRole("alertdialog")).toBeInTheDocument();
    await act(async () => second.resolve(Response.json(without(38, 40)))); // iPhone is gone too
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
  });
});

describe("ending all the others", () => {
  it("asks first, then POSTs end-others, reads the list again and is left with 'only this device'", async () => {
    let n = 0;
    const { fetch } = await open({
      [LIST]: () => Response.json(n++ === 0 ? sessions.several : sessions.onlyThis),
      "POST /api/auth/sessions/end-others": noContent,
    });
    await ready();
    await tap(screen.getByRole("button", { name: t().endOthers }));
    const card = screen.getByRole("alertdialog");
    expect(within(card).getByText(t().endOthersConfirm)).toBeInTheDocument();
    expect(calls(fetch, "POST /api/auth/sessions/end-others")).toBe(0);
    await tap(within(card).getByRole("button", { name: t().endOthers }));
    expect(await screen.findByText(t().onlyThis)).toBeInTheDocument();
    expect(calls(fetch, "POST /api/auth/sessions/end-others")).toBe(1);
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("while the question is open the button under it is off (one live verb); Annuleren gives it back with the focus", async () => {
    await open({ [LIST]: list(sessions.several) });
    await ready();
    const opener = screen.getByRole("button", { name: t().endOthers });
    await tap(opener);
    expect(opener).toBeDisabled();
    await tap(within(screen.getByRole("alertdialog")).getAllByRole("button")[0]);
    expect(opener).toBeEnabled();
    expect(opener).toHaveFocus();
  });

  it("a failed answer keeps the list and says why", async () => {
    await open({ [LIST]: list(sessions.several), "POST /api/auth/sessions/end-others": () => problem(500, null) });
    await ready();
    await tap(screen.getByRole("button", { name: t().endOthers }));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().endOthers }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(screen.getAllByRole("listitem")).toHaveLength(4);
  });
});

describe("late answers", () => {
  it("leaving the page before the answer: nothing reads the list again and nothing is drawn", async () => {
    const hold = deferred<Response>();
    const { fetch, unmount } = await open({ [LIST]: list(sessions.several), "DELETE /api/auth/sessions/38": () => hold.promise });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end }));
    unmount();
    await act(async () => hold.resolve(noContent()));
    expect(calls(fetch, LIST)).toBe(1);
  });

  it("two re-reads out of order: the newer list stays", async () => {
    const first = deferred<Response>();
    let n = 0;
    await open({
      [LIST]: () => {
        n++;
        if (n === 1) return Response.json(sessions.several);
        return n === 2 ? first.promise : Response.json(without(38, 40));
      },
      "DELETE /api/auth/sessions/38": noContent,
      "DELETE /api/auth/sessions/40": noContent,
    });
    await ready();
    await tap(endButton("iPhone"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end })); // re-read 2 hangs
    await tap(endButton("Chrome · Windows"));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().end })); // re-read 3 answers at once
    await waitFor(() => expect(screen.getAllByRole("listitem")).toHaveLength(2));
    await act(async () => first.resolve(Response.json(sessions.several))); // the older answer arrives last
    expect(screen.getAllByRole("listitem")).toHaveLength(2);
  });
});

describe("reads and the gate", () => {
  it("a failed read is the usual load error with a retry that reads again", async () => {
    let n = 0;
    await open({ [LIST]: () => (n++ === 0 ? problem(500, null) : Response.json(sessions.several)) });
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(a().failed);
    await tap(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    await ready();
    expect(screen.getAllByRole("listitem")).toHaveLength(4);
  });

  it("an unreachable server on the read says so", async () => {
    await open({
      [LIST]: () => {
        throw new TypeError("network");
      },
    });
    expect(await screen.findByRole("alert")).toHaveTextContent(a().unreachable);
  });

  it("an older server (404 without a code) says account.oldServer", async () => {
    await open({ [LIST]: () => problem(404, null) });
    expect(await screen.findByRole("alert")).toHaveTextContent(a().oldServer);
  });

  it("login off: no page and no read of the list", async () => {
    const fetch = stubApi({ [SESSION]: sessionOff });
    render(<DevicesSettings />);
    await waitFor(() => expect(calls(fetch, SESSION)).toBe(1));
    await act(async () => undefined);
    expect(calls(fetch, LIST)).toBe(0);
    expect(screen.queryByText(t().intro)).toBeNull();
  });

  it("a password change is due (mustChangePassword): no page and no read of the list", async () => {
    const fetch = stubApi({ [SESSION]: () => Response.json({ authEnabled: true, authenticated: true, user: { username: "anna", role: "USER", mustChangePassword: true } }) });
    render(<DevicesSettings />);
    await waitFor(() => expect(calls(fetch, SESSION)).toBe(1));
    await act(async () => undefined);
    expect(calls(fetch, LIST)).toBe(0);
    expect(screen.queryByText(t().intro)).toBeNull();
  });

  it("a failed session read is a load error with a retry, not 'login off'", async () => {
    stubApi({
      [SESSION]: () => {
        throw new TypeError("network");
      },
    });
    render(<DevicesSettings />);
    expect(await screen.findByRole("alert")).toHaveTextContent(a().unreachable);
  });
});

describe("Instellingen > Account: the row", () => {
  it("'Apparaten' leads to its page, between the password form and the log-out rows", async () => {
    stubApi({ [SESSION]: sessionOn });
    const { container } = render(<AccountCard />);
    const link = await screen.findByRole("link", { name: t().title });
    expect(link).toHaveAttribute("href", "/settings/apparaten");
    const rows = Array.from(container.querySelectorAll(".auth-actions > .auth-row")).map((r) => r.textContent);
    expect(rows.indexOf(t().title)).toBeLessThan(rows.indexOf(dictionaries.nl.auth.account.logout));
  });

  it("while a password change is due there is no row", async () => {
    const fetch = stubApi({ [SESSION]: () => Response.json({ authEnabled: true, authenticated: true, user: { username: "anna", role: "USER", mustChangePassword: true } }) });
    render(<AccountCard />);
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    await screen.findByRole("button", { name: dictionaries.nl.auth.account.logout });
    expect(screen.queryByRole("link", { name: t().title })).toBeNull();
  });
});
