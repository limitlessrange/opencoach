// ADR 0046 section 2.3 (#41): the switch "Routes bewaren" on "Hoe lang bewaren": on/off, the question before turning off, busy, failed, an older server, the demo.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RetentionSettings } from "@/components/settings/RetentionSettings";
import { RoutesSwitch } from "@/components/settings/RoutesSwitch";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { stubApi, type Handler } from "../account/helpers";
import { problem } from "../second/helpers";
import { deferred, failed500, noCode404 } from "./helpers";

const t = () => dictionaries.nl.keep.routes;
const a = () => dictionaries.nl.account;
const GET = "GET /api/account/routes";
const PUT = "PUT /api/account/routes";
const on = (v: boolean): Handler => () => Response.json({ on: v });
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const puts = (fetch: ReturnType<typeof stubApi>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT");
const putBodies = (fetch: ReturnType<typeof stubApi>) => puts(fetch).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const sw = () => screen.getByRole("switch", { name: t().title }) as HTMLInputElement;

async function open(routes: Record<string, Handler>) {
  const fetch = stubApi(routes);
  render(<RoutesSwitch />);
  return fetch;
}
beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.restoreAllMocks());

describe("the switch is drawn", () => {
  it("on: checked, with its title and note", async () => {
    await open({ [GET]: on(true) });
    expect(await screen.findByRole("switch", { name: t().title })).toBeChecked();
    expect(screen.getByText(t().note)).toBeInTheDocument();
  });

  it("off: unchecked (a person with no row is off)", async () => {
    await open({ [GET]: on(false) });
    expect(await screen.findByRole("switch", { name: t().title })).not.toBeChecked();
  });

  it("an older server (404): no row at all", async () => {
    await open({ [GET]: noCode404 });
    await waitFor(() => expect(screen.queryByRole("switch")).toBeNull());
    expect(screen.queryByText(t().title)).toBeNull();
  });

  it("a read that fails (500): one line with a retry and no switch; the retry reads again and draws the switch", async () => {
    let calls = 0;
    await open({ [GET]: () => (++calls === 1 ? failed500() : Response.json({ on: true })) });
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(screen.queryByRole("switch")).toBeNull();
    await tap(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    expect(await screen.findByRole("switch", { name: t().title })).toBeChecked();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("a 404 WITH a code is not an older server: the line and a retry, no switch", async () => {
    await open({ [GET]: () => problem(404, "SOMETHING_ELSE") });
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: dictionaries.nl.home.retry })).toBeInTheDocument();
    expect(screen.queryByRole("switch")).toBeNull();
  });
});

describe("no definite answer to a write", () => {
  it.each([
    ["the network is gone", () => { throw new Error("offline"); }],
    ["a 502", () => problem(502, null)],
  ] as [string, Handler][])("%s: the server is read again, the switch follows it and the line stays", async (_n, failure) => {
    let reads = 0;
    const fetch = await open({ [GET]: () => Response.json({ on: ++reads === 1 ? false : true }), [PUT]: failure });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    await waitFor(() => expect(sw()).toBeChecked()); // the server did turn them on
    expect(screen.getByRole("alert")).toBeInTheDocument();
    expect(fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === undefined)).toHaveLength(2);
  });

  it("a definite refusal (500) is not read again", async () => {
    const fetch = await open({ [GET]: on(false), [PUT]: failed500 });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await screen.findByRole("alert");
    expect(fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === undefined)).toHaveLength(1);
  });
});

describe("the tab becomes visible again", () => {
  it("reads again and sets the switch from the server", async () => {
    let reads = 0;
    await open({ [GET]: () => Response.json({ on: ++reads === 1 }) });
    expect(await screen.findByRole("switch", { name: t().title })).toBeChecked();
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    await waitFor(() => expect(sw()).not.toBeChecked());
  });

  it("a read that began before a PUT and lands after it must not put the old value back", async () => {
    const hold = deferred<Response>();
    let reads = 0;
    await open({ [GET]: () => (++reads === 1 ? Response.json({ on: false }) : hold.promise), [PUT]: on(true) });
    await screen.findByRole("switch", { name: t().title });
    await act(async () => void document.dispatchEvent(new Event("visibilitychange"))); // the second read, held
    await tap(sw()); // turn on: the PUT answers on:true
    await waitFor(() => expect(sw()).toBeChecked());
    await act(async () => hold.resolve(Response.json({ on: false }))); // the old answer lands late
    expect(sw()).toBeChecked();
  });

  it("an 'off' that lands while the question is open closes the question", async () => {
    let reads = 0;
    await open({ [GET]: () => Response.json({ on: ++reads === 1 }) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(screen.getByRole("alertdialog")).toBeInTheDocument();
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
    expect(sw()).not.toBeChecked();
  });

  it("a 404 that lands while the question is open closes the question and the row goes", async () => {
    let reads = 0;
    await open({ [GET]: () => (++reads === 1 ? Response.json({ on: true }) : noCode404()) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(screen.getByRole("alertdialog")).toBeInTheDocument();
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
    expect(screen.queryByRole("switch")).toBeNull();
  });
});

describe("on the page", () => {
  it("'Hoe lang bewaren' carries the switch, above the sentence about what always stays", async () => {
    stubApi({ "GET /api/account/retention": () => Response.json({ history: null, chats: null }), [GET]: on(true) });
    render(<RetentionSettings />);
    const s = await screen.findByRole("switch", { name: t().title });
    const never = screen.getByText(dictionaries.nl.keep.never);
    expect(s.compareDocumentPosition(never) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe("the periods cannot be read", () => {
  it("the error stands and the routes switch is still there under it", async () => {
    stubApi({ "GET /api/account/retention": failed500, [GET]: on(true) });
    render(<RetentionSettings />);
    expect(await screen.findByRole("switch", { name: t().title })).toBeChecked();
    expect(screen.getByRole("alert")).toHaveTextContent(a().failed);
  });

  it("both reads fail: two retries, the routes one is described by its heading, and each retries only its own read", async () => {
    const RET = "GET /api/account/retention";
    const fetch = stubApi({ [RET]: failed500, [GET]: failed500 });
    render(<RetentionSettings />);
    await waitFor(() => expect(screen.getAllByRole("button", { name: dictionaries.nl.home.retry })).toHaveLength(2));
    const retries = screen.getAllByRole("button", { name: dictionaries.nl.home.retry });
    const heading = screen.getByRole("heading", { name: t().title });
    expect(retries[1]).toHaveAccessibleDescription(t().title);
    expect(heading).toBeVisible();
    const gets = (k: string) => fetch.mock.calls.filter((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}` === k).length;
    expect([gets(RET), gets(GET)]).toEqual([1, 1]);
    await tap(retries[1]);
    expect([gets(RET), gets(GET)]).toEqual([1, 2]);
    await tap(screen.getAllByRole("button", { name: dictionaries.nl.home.retry })[0]);
    expect([gets(RET), gets(GET)]).toEqual([2, 2]);
  });
});

describe("turning on", () => {
  it("sends {on:true} with no question and checks the switch when the server answered", async () => {
    const fetch = await open({ [GET]: on(false), [PUT]: on(true) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await waitFor(() => expect(sw()).toBeChecked());
    expect(putBodies(fetch)).toEqual([{ on: true }]);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("the focus is on the switch again after turning on", async () => {
    const d = deferred<Response>();
    await open({ [GET]: on(false), [PUT]: () => d.promise });
    await screen.findByRole("switch", { name: t().title });
    sw().focus();
    await tap(sw());
    sw().blur(); // a disabled switch loses the focus while it saves
    expect(sw()).not.toHaveFocus();
    await act(async () => d.resolve(Response.json({ on: true })));
    expect(sw()).toBeChecked();
    expect(sw()).toHaveFocus();
  });

  it("busy: the switch is disabled and does not move until the answer, a second tap sends nothing", async () => {
    const d = deferred<Response>();
    const fetch = await open({ [GET]: on(false), [PUT]: () => d.promise });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(sw()).toBeDisabled();
    expect(sw()).not.toBeChecked();
    await tap(sw());
    expect(puts(fetch)).toHaveLength(1);
    await act(async () => d.resolve(Response.json({ on: true })));
    expect(sw()).toBeChecked();
    expect(sw()).not.toBeDisabled();
  });

  it("failed: the old value stays and a line says so", async () => {
    await open({ [GET]: on(false), [PUT]: failed500 });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(sw()).not.toBeChecked();
    expect(sw()).not.toBeDisabled();
  });

  it("the demo refuses: its own line, the value stays", async () => {
    await open({ [GET]: on(false), [PUT]: () => problem(403, "DEMO_READ_ONLY") });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.nl.auth.demo.readOnly);
    expect(sw()).not.toBeChecked();
  });
});

describe("turning off", () => {
  it("asks first (routes.confirm, Annuleren first, then the verb) and sends nothing yet; the switch stays on", async () => {
    const fetch = await open({ [GET]: on(true), [PUT]: on(false) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    const q = screen.getByRole("alertdialog");
    expect(within(q).getByText(t().confirm)).toBeInTheDocument();
    const buttons = within(q).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual([dictionaries.nl.admin.users.extra.cancel, t().confirmVerb]);
    expect(buttons[0]).toHaveFocus();
    expect(sw()).toBeChecked();
    expect(puts(fetch)).toHaveLength(0);
  });

  it("Annuleren closes it with nothing sent and the focus back on the switch", async () => {
    const fetch = await open({ [GET]: on(true), [PUT]: on(false) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: dictionaries.nl.admin.users.extra.cancel }));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(sw()).toBeChecked();
    expect(sw()).toHaveFocus();
    expect(puts(fetch)).toHaveLength(0);
  });

  it("the verb sends {on:false, confirmed:true}, unchecks the switch and closes the question", async () => {
    const fetch = await open({ [GET]: on(true), [PUT]: on(false) });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(screen.getByRole("button", { name: t().confirmVerb }));
    await waitFor(() => expect(sw()).not.toBeChecked());
    expect(putBodies(fetch)).toEqual([{ on: false, confirmed: true }]);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("busy: both buttons are disabled while the PUT is on its way, and the switch stays on until the answer", async () => {
    const d = deferred<Response>();
    const fetch = await open({ [GET]: on(true), [PUT]: () => d.promise });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(screen.getByRole("button", { name: t().confirmVerb }));
    const q = screen.getByRole("alertdialog");
    within(q).getAllByRole("button").forEach((b) => expect(b).toBeDisabled());
    expect(sw()).toBeChecked();
    await tap(within(q).getByRole("button", { name: t().confirmVerb }));
    expect(puts(fetch)).toHaveLength(1);
    await act(async () => d.resolve(Response.json({ on: false })));
    expect(sw()).not.toBeChecked();
  });

  it("failed: the question closes, the switch stays on, a line says so", async () => {
    await open({ [GET]: on(true), [PUT]: failed500 });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(screen.getByRole("button", { name: t().confirmVerb }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(sw()).toBeChecked();
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("the demo refuses the PUT: its line, the switch stays on", async () => {
    await open({ [GET]: on(true), [PUT]: () => problem(403, "DEMO_READ_ONLY") });
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(screen.getByRole("button", { name: t().confirmVerb }));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.nl.auth.demo.readOnly);
    expect(sw()).toBeChecked();
  });

  it("a late answer after the page was left changes nothing and throws nothing", async () => {
    const d = deferred<Response>();
    const fetch = stubApi({ [GET]: on(true), [PUT]: () => d.promise });
    const { unmount } = render(<RoutesSwitch />);
    await screen.findByRole("switch", { name: t().title });
    await tap(sw());
    await tap(screen.getByRole("button", { name: t().confirmVerb }));
    unmount();
    await act(async () => d.resolve(Response.json({ on: false })));
    expect(puts(fetch)).toHaveLength(1);
  });
});
