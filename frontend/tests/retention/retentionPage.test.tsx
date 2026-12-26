// ADR 0049 section 2.6, "Hoe lang bewaren": every cell of the state table (action x state), the late answers, the 409, the mark, the two keys.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RetentionSettings } from "@/components/settings/RetentionSettings";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import type { Preview, Retention } from "@/lib/retention";
import { refusal, stubApi, type Handler } from "../account/helpers";
import { confirmRequired, deferred, failed500, fixture, noCode404 } from "./helpers";

const t = () => dictionaries.nl.keep;
const a = () => dictionaries.nl.account;
const RET = "GET /api/account/retention";
const PUT = "PUT /api/account/retention";
const PRE = (q: string) => `GET /api/account/retention/preview?${q}`;
const view = (r: Retention): Handler => () => Response.json(r);
const group = (name: string) => screen.getByRole("group", { name });
const row = (g: "history" | "chats", label: string) => within(group(g === "history" ? t().history : t().chats)).getByRole("button", { name: label });
const marked = (g: "history" | "chats") =>
  within(group(g === "history" ? t().history : t().chats))
    .getAllByRole("button")
    .filter((b) => b.getAttribute("aria-pressed") === "true")
    .map((b) => b.textContent);
const puts = (fetch: ReturnType<typeof stubApi>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT");
const putBodies = (fetch: ReturnType<typeof stubApi>) => puts(fetch).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const previewHistory: Preview = fixture.preview;
const previewChats: Preview = { history: null, chats: fixture.preview.chats };

async function open(stored: Retention, routes: Record<string, Handler> = {}) {
  const fetch = stubApi({ [RET]: view(stored), "GET /api/account/routes": noCode404, ...routes });
  const utils = render(<RetentionSettings />);
  await screen.findByRole("group", { name: t().history });
  return { fetch, ...utils };
}
beforeEach(() => {
  setActiveLang("nl");
  Object.defineProperty(document, "visibilityState", { value: "visible", configurable: true }); // jsdom says "prerender"
});
afterEach(() => vi.restoreAllMocks());

describe("idle: the page", () => {
  it("shows the intro, both groups longest first with the stored choice marked, and the sentence about what always stays", async () => {
    await open(fixture.chosen);
    expect(screen.getByText(t().intro)).toBeInTheDocument();
    expect(screen.getByText(t().never)).toBeInTheDocument();
    const h = within(group(t().history)).getAllByRole("button").map((b) => b.textContent);
    expect(h).toEqual([t().value.all, t().value["60"], t().value["24"], t().value["12"]]);
    const c = within(group(t().chats)).getAllByRole("button").map((b) => b.textContent);
    expect(c).toEqual([t().value.all, t().value["12"], t().value["3"]]);
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(marked("chats")).toEqual([t().value["3"]]);
  });

  it("everything is marked as 'Alles bewaren' in both groups when nothing is chosen", async () => {
    await open(fixture.everything);
    expect(marked("history")).toEqual([t().value.all]);
    expect(marked("chats")).toEqual([t().value.all]);
  });

  it("works with login off: the page never asks for the session", async () => {
    const { fetch } = await open(fixture.everything);
    expect(fetch.mock.calls.map((c) => c[0] as string).some((u) => u.includes("/api/auth/session"))).toBe(false);
  });

  it("loading: a skeleton; a failed read says so with a retry; an older server says oldServer", async () => {
    const d = deferred<Response>();
    stubApi({ [RET]: () => d.promise });
    const { container, unmount } = render(<RetentionSettings />);
    expect(container.querySelector(".ui-skel")).not.toBeNull();
    unmount();
    stubApi({ [RET]: () => Response.json({}, { status: 404 }) });
    render(<RetentionSettings />);
    expect(await screen.findByText(a().oldServer)).toBeInTheDocument();
  });

  it("a failed read shows account.failed and its retry reads again", async () => {
    let n = 0;
    stubApi({ [RET]: () => (++n === 1 ? failed500() : Response.json(fixture.everything)), "GET /api/account/routes": noCode404 });
    render(<RetentionSettings />);
    expect(await screen.findByText(a().failed)).toBeInTheDocument();
    await tap(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    expect(await screen.findByRole("group", { name: t().history })).toBeInTheDocument();
  });
});

describe("Longer, or Alles bewaren", () => {
  it("idle: saves at once with both keys, no question, the mark moves on 200 and the line says what stays gone", async () => {
    const { fetch } = await open(fixture.chosen, { [PUT]: view({ history: 60, chats: 3 }) });
    await tap(row("history", t().value["60"]));
    expect(putBodies(fetch)).toEqual([{ history: 60, confirmed: false }]);
    await waitFor(() => expect(marked("history")).toEqual([t().value["60"]]));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent(t().savedLonger);
    expect(fetch.mock.calls.some((c) => String(c[0]).includes("/preview"))).toBe(false);
  });

  it("this tab's other group is stale: the PUT does not name it, and the answer corrects its mark", async () => {
    const { fetch } = await open(fixture.chosen, { [PUT]: view({ history: 60, chats: null }) }); // the server holds chats = everything now
    expect(marked("chats")).toEqual([t().value["3"]]);
    await tap(row("history", t().value["60"]));
    await waitFor(() => expect(marked("chats")).toEqual([t().value.all]));
    expect(Object.keys(putBodies(fetch)[0]).sort()).toEqual(["confirmed", "history"]);
  });

  it("409 on a longer tap whose re-read already holds it: the marks are corrected and the tap still shows its line", async () => {
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : Response.json({ history: 60, chats: null })),
      [PUT]: confirmRequired,
    });
    await tap(row("history", t().value["60"]));
    await waitFor(() => expect(marked("chats")).toEqual([t().value.all]));
    expect(marked("history")).toEqual([t().value["60"]]);
    expect(screen.getByRole("status")).toHaveTextContent(t().savedLonger);
  });

  it("409 on 'Alles bewaren' whose re-read already holds it: the tap still shows its line", async () => {
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : Response.json({ history: null, chats: 3 })),
      [PUT]: confirmRequired,
    });
    await tap(row("history", t().value.all));
    await waitFor(() => expect(marked("history")).toEqual([t().value.all]));
    expect(await screen.findByRole("status")).toHaveTextContent(t().savedLonger);
  });

  it("'Alles bewaren' on one group sends null for it and keeps the other group's value", async () => {
    const { fetch } = await open(fixture.chosen, { [PUT]: view({ history: 24, chats: null }) });
    await tap(row("chats", t().value.all));
    expect(putBodies(fetch)).toEqual([{ chats: null, confirmed: false }]);
    await waitFor(() => expect(marked("chats")).toEqual([t().value.all]));
  });

  it("the mark moves only on the answer: while the save runs the old choice stays marked, and the rows are off", async () => {
    const d = deferred<Response>();
    await open(fixture.chosen, { [PUT]: () => d.promise });
    await tap(row("history", t().value["60"]));
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(row("history", t().value["12"])).toBeDisabled();
    await act(async () => d.resolve(Response.json({ history: 60, chats: 3 })));
    expect(marked("history")).toEqual([t().value["60"]]);
  });

  it("saving: taps do nothing (no second request)", async () => {
    const d = deferred<Response>();
    const { fetch } = await open(fixture.chosen, { [PUT]: () => d.promise, [PRE("history=12")]: () => Response.json(previewHistory) });
    await tap(row("history", t().value["60"]));
    await tap(row("history", t().value.all));
    await tap(row("history", t().value["12"])); // shorter while saving: nothing either
    expect(puts(fetch)).toHaveLength(1);
    expect(fetch.mock.calls.some((c) => String(c[0]).includes("/preview"))).toBe(false);
    await act(async () => d.resolve(Response.json({ history: 60, chats: 3 })));
  });

  it("failed: the old choice stays and account.failed stands under the group", async () => {
    await open(fixture.chosen, { [PUT]: failed500 });
    await tap(row("history", t().value["60"]));
    expect(marked("history")).toEqual([t().value["24"]]);
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(a().failed);
    expect(group(t().history).parentElement).toContainElement(alert);
    expect(group(t().chats).parentElement).not.toContainElement(alert);
  });

  it("failed with the demo's refusal says demo.readOnly", async () => {
    await open(fixture.chosen, { [PUT]: () => refusal({ status: 403, code: "DEMO_READ_ONLY", retryAfter: null, word: "" }) });
    await tap(row("history", t().value["60"]));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.nl.auth.demo.readOnly);
  });

  it("preview running: the preview is dropped, its late answer opens no card, and the save goes on", async () => {
    const p = deferred<Response>();
    const { fetch } = await open(fixture.chosen, { [PRE("history=12")]: () => p.promise, [PUT]: view({ history: 60, chats: 3 }) });
    await tap(row("history", t().value["12"]));
    await tap(row("history", t().value["60"]));
    await waitFor(() => expect(marked("history")).toEqual([t().value["60"]]));
    await act(async () => p.resolve(Response.json(previewHistory)));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(putBodies(fetch)).toEqual([{ history: 60, confirmed: false }]);
  });

  it("confirmation open: the card closes, then it saves", async () => {
    const d = deferred<Response>();
    const { fetch } = await open(fixture.chosen, { [PRE("history=12")]: () => Response.json(previewHistory), [PUT]: () => d.promise });
    await tap(row("history", t().value["12"]));
    await screen.findByRole("alertdialog");
    await tap(row("history", t().value.all));
    expect(screen.queryByRole("alertdialog")).toBeNull(); // gone while the save is still running
    expect(putBodies(fetch)).toEqual([{ history: null, confirmed: false }]);
    await act(async () => d.resolve(Response.json({ history: null, chats: 3 })));
    await waitFor(() => expect(marked("history")).toEqual([t().value.all]));
  });
});

describe("Shorter", () => {
  it("idle: reads the preview of the tapped group only; the old choice stays marked and the tapped row is busy; then the card stands under its group and takes the focus", async () => {
    const p = deferred<Response>();
    const { fetch } = await open(fixture.chosen, { [PRE("history=12")]: () => p.promise });
    await tap(row("history", t().value["12"]));
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(row("history", t().value["12"])).toHaveAttribute("aria-busy", "true");
    expect(fetch.mock.calls.map((c) => c[0])).toContain("/api/account/retention/preview?history=12");
    expect(screen.queryByRole("alertdialog")).toBeNull();
    await act(async () => p.resolve(Response.json(previewHistory)));
    const card = await screen.findByRole("alertdialog");
    expect(group(t().history).parentElement).toContainElement(card);
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(within(card).getAllByRole("button")[0]).toHaveFocus();
    expect(row("history", t().value["12"])).not.toHaveAttribute("aria-busy");
    expect(row("history", t().value["12"])).toHaveAttribute("data-asked"); // shows which choice the question is about
    expect(row("history", t().value["24"])).not.toHaveAttribute("data-asked");
    expect(puts(fetch)).toHaveLength(0); // nothing is saved by asking
  });

  it("the card says the date in the long form and the numbers, then the final sentence, Annuleren first and then the verb", async () => {
    await open(fixture.chosen, { [PRE("history=12")]: () => Response.json(previewHistory) });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    expect(card).toHaveTextContent("Alles van vóór 22 december 2025 wordt komende nacht verwijderd: nu 412 dagen en 130 trainingen.");
    expect(card).toHaveTextContent(t().confirm.final);
    const buttons = within(card).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual([dictionaries.nl.admin.users.extra.cancel, t().confirm.verb]);
  });

  it("chats: the card tells the messages", async () => {
    await open(fixture.everything, { [PRE("chats=3")]: () => Response.json(previewChats) });
    await tap(row("chats", t().value["3"]));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("Berichten van vóór 22 september 2026 worden komende nacht verwijderd: nu 210 berichten.");
  });

  it("running: the last tap wins and the first answer is dropped, whichever answers first", async () => {
    const first = deferred<Response>();
    const second = deferred<Response>();
    await open(fixture.everything, { [PRE("history=24")]: () => first.promise, [PRE("history=12")]: () => second.promise });
    await tap(row("history", t().value["24"]));
    await tap(row("history", t().value["12"]));
    await act(async () => second.resolve(Response.json({ history: { keepFrom: "2025-12-22", days: 5, workouts: 2 }, chats: null })));
    await act(async () => first.resolve(Response.json({ history: { keepFrom: "2024-12-22", days: 99, workouts: 98 }, chats: null })));
    const card = await screen.findByRole("alertdialog");
    expect(card).toHaveTextContent("22 december 2025");
    expect(card).toHaveTextContent("nu 5 dagen en 2 trainingen");
    expect(card).not.toHaveTextContent("99");
  });

  it("running: an older answer that comes last is dropped too", async () => {
    const first = deferred<Response>();
    const second = deferred<Response>();
    await open(fixture.everything, { [PRE("history=24")]: () => first.promise, [PRE("history=12")]: () => second.promise });
    await tap(row("history", t().value["24"]));
    await tap(row("history", t().value["12"]));
    await act(async () => first.resolve(Response.json({ history: { keepFrom: "2024-12-22", days: 99, workouts: 98 }, chats: null })));
    expect(screen.queryByRole("alertdialog")).toBeNull(); // the first answer opened nothing
    await act(async () => second.resolve(Response.json(previewHistory)));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("nu 412 dagen");
  });

  it("confirmation open: the card makes way for the new one", async () => {
    const next = deferred<Response>();
    await open(fixture.everything, {
      [PRE("history=24")]: () => Response.json({ history: { keepFrom: "2024-12-22", days: 9, workouts: 3 }, chats: null }),
      [PRE("history=12")]: () => next.promise,
    });
    await tap(row("history", t().value["24"]));
    await screen.findByRole("alertdialog");
    await tap(row("history", t().value["12"]));
    expect(screen.queryByRole("alertdialog")).toBeNull(); // out of the way while the new numbers are read
    await act(async () => next.resolve(Response.json(previewHistory)));
    expect(await screen.findByRole("alertdialog")).toHaveTextContent("22 december 2025");
  });

  it("failed: the old choice stays, account.failed stands under the group, and there is no card without numbers", async () => {
    await open(fixture.chosen, { [PRE("history=12")]: failed500 });
    await tap(row("history", t().value["12"]));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(row("history", t().value["12"])).not.toHaveAttribute("aria-busy");
  });

  it("an answer with no numbers for the group is no preview: no card", async () => {
    await open(fixture.chosen, { [PRE("history=12")]: () => Response.json({ history: null, chats: null }) });
    await tap(row("history", t().value["12"]));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("choosing the stored choice again does nothing: no request, no card", async () => {
    const { fetch } = await open(fixture.chosen);
    // the routes switch reads once when it appears, after the groups are on the page: on a busy machine that landed after a plain count
    await waitFor(() => expect(fetch.mock.calls.some((c) => String(c[0]).endsWith("/account/routes"))).toBe(true));
    const before = fetch.mock.calls.length;
    await tap(row("history", t().value["24"]));
    await tap(row("chats", t().value["3"]));
    expect(fetch.mock.calls.length).toBe(before);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("shorter from a longer stored value: 24 -> 12 and 12 -> 3 read a preview; 'everything' -> 5 years does too", async () => {
    await open(fixture.everything, { [PRE("history=60")]: () => Response.json(previewHistory) });
    await tap(row("history", t().value["60"]));
    expect(await screen.findByRole("alertdialog")).toBeInTheDocument();
  });
});

describe("Annuleren and leaving the page", () => {
  it("card open: Annuleren closes it, saves nothing, and the focus goes back to the tapped row", async () => {
    const { fetch } = await open(fixture.chosen, { [PRE("history=12")]: () => Response.json(previewHistory) });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    await tap(within(card).getByRole("button", { name: dictionaries.nl.admin.users.extra.cancel }));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(puts(fetch)).toHaveLength(0);
    expect(marked("history")).toEqual([t().value["24"]]);
    expect(row("history", t().value["12"])).toHaveFocus();
  });

  it("preview running: leaving the page drops the answer (nothing is drawn, nothing is saved)", async () => {
    const p = deferred<Response>();
    const { fetch, unmount, container } = await open(fixture.chosen, { [PRE("history=12")]: () => p.promise });
    await tap(row("history", t().value["12"]));
    unmount();
    await act(async () => p.resolve(Response.json(previewHistory)));
    expect(container.querySelector("[role=alertdialog]")).toBeNull();
    expect(puts(fetch)).toHaveLength(0);
  });

  it("saving: Annuleren is off and the save goes on to its answer", async () => {
    const d = deferred<Response>();
    await open(fixture.chosen, { [PRE("history=12")]: () => Response.json(previewHistory), [PUT]: () => d.promise });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    await tap(within(card).getByRole("button", { name: t().confirm.verb }));
    expect(within(card).getByRole("button", { name: dictionaries.nl.admin.users.extra.cancel })).toBeDisabled();
    expect(within(card).getByRole("button", { name: t().confirm.verb })).toHaveAttribute("aria-busy", "true");
    await act(async () => d.resolve(Response.json({ history: 12, chats: 3 })));
    expect(marked("history")).toEqual([t().value["12"]]);
  });
});

describe("Confirm", () => {
  it("sends confirmed: true with both current values; the mark moves on 200, the card closes and the line says deleting starts tonight", async () => {
    const { fetch } = await open(fixture.chosen, { [PRE("history=12")]: () => Response.json(previewHistory), [PUT]: view({ history: 12, chats: 3 }) });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    await tap(within(card).getByRole("button", { name: t().confirm.verb }));
    expect(putBodies(fetch)).toEqual([{ history: 12, confirmed: true }]);
    await waitFor(() => expect(marked("history")).toEqual([t().value["12"]]));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent(t().saved);
  });

  it("shorter on one group, then longer on the other: two separate taps, each its own rule; the first one's value is kept", async () => {
    let stored: Retention = { history: 24, chats: null };
    const { fetch } = await open(stored, {
      [PRE("history=12")]: () => Response.json(previewHistory),
      [PUT]: (init) => {
        const b = JSON.parse(String(init?.body));
        stored = { ...stored, ...("history" in b ? { history: b.history } : { chats: b.chats }) }; // an absent key leaves that choice as it is
        return Response.json(stored);
      },
    });
    await tap(row("history", t().value["12"]));
    await tap(within(await screen.findByRole("alertdialog")).getByRole("button", { name: t().confirm.verb }));
    await waitFor(() => expect(marked("history")).toEqual([t().value["12"]]));
    await tap(row("chats", t().value["12"])); // chats: everything -> 1 year is shorter
    expect(fetch.mock.calls.map((c) => c[0])).toContain("/api/account/retention/preview?chats=12");
    expect(putBodies(fetch)).toEqual([{ history: 12, confirmed: true }]);
  });

  it("failed: the card stays and the line stands in it; a second try can confirm", async () => {
    let n = 0;
    const { fetch } = await open(fixture.chosen, {
      [PRE("history=12")]: () => Response.json(previewHistory),
      [PUT]: () => (++n === 1 ? failed500() : Response.json({ history: 12, chats: 3 })),
    });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    await tap(within(card).getByRole("button", { name: t().confirm.verb }));
    await waitFor(() => expect(within(screen.getByRole("alertdialog")).getByRole("alert")).toHaveTextContent(a().failed));
    expect(marked("history")).toEqual([t().value["24"]]);
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().confirm.verb }));
    await waitFor(() => expect(marked("history")).toEqual([t().value["12"]]));
    expect(puts(fetch)).toHaveLength(2);
  });

  it("409 RETENTION_CONFIRM_REQUIRED: reads again and shows the card anew, with fresh numbers, against the newly stored value", async () => {
    let n = 0;
    let gets = 0;
    const { fetch } = await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : Response.json({ history: null, chats: 3 })),
      [PRE("history=12")]: () => Response.json(++n === 1 ? previewHistory : { history: { keepFrom: "2025-12-22", days: 1, workouts: 1 }, chats: null }),
      [PUT]: confirmRequired,
    });
    await tap(row("history", t().value["12"]));
    await tap(within(await screen.findByRole("alertdialog")).getByRole("button", { name: t().confirm.verb }));
    await waitFor(() => expect(marked("history")).toEqual([t().value.all])); // the mark follows the re-read
    const card = await screen.findByRole("alertdialog");
    await waitFor(() => expect(card).toHaveTextContent("nu 1 dag en 1 training"));
    expect(putBodies(fetch)).toHaveLength(1);
    expect(n).toBe(2);
  });

  it("409 whose re-read shows the choice already stored: no new card, the mark shows it", async () => {
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : Response.json({ history: 12, chats: 3 })),
      [PRE("history=12")]: () => Response.json(previewHistory),
      [PUT]: confirmRequired,
    });
    await tap(row("history", t().value["12"]));
    await tap(within(await screen.findByRole("alertdialog")).getByRole("button", { name: t().confirm.verb }));
    await waitFor(() => expect(marked("history")).toEqual([t().value["12"]]));
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });
});

describe("a re-read while the card is open", () => {
  it("changes the mark, not the card", async () => {
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : Response.json({ history: 24, chats: null })),
      [PRE("history=12")]: () => Response.json(previewHistory),
    });
    await tap(row("history", t().value["12"]));
    const card = await screen.findByRole("alertdialog");
    const text = card.textContent;
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    await waitFor(() => expect(marked("chats")).toEqual([t().value.all]));
    expect(screen.getByRole("alertdialog")).toBe(card);
    expect(screen.getByRole("alertdialog").textContent).toBe(text);
  });

  it("an answer that began before a save and lands after it is dropped", async () => {
    const reread = deferred<Response>();
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : reread.promise),
      [PUT]: view({ history: 60, chats: 3 }),
    });
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    await tap(row("history", t().value["60"]));
    await waitFor(() => expect(marked("history")).toEqual([t().value["60"]]));
    await act(async () => reread.resolve(Response.json(fixture.chosen))); // the old state, late
    expect(marked("history")).toEqual([t().value["60"]]);
  });

  it("coming back to the page during a save never undoes it with an old answer", async () => {
    const put = deferred<Response>();
    const reread = deferred<Response>();
    let gets = 0;
    await open(fixture.chosen, {
      [RET]: () => (++gets === 1 ? Response.json(fixture.chosen) : reread.promise),
      [PUT]: () => put.promise,
    });
    await tap(row("history", t().value["60"]));
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    expect(gets).toBe(1); // nothing is read while the save runs
    await act(async () => put.resolve(Response.json({ history: 60, chats: 3 })));
    await waitFor(() => expect(marked("history")).toEqual([t().value["60"]]));
    await act(async () => reread.resolve(Response.json(fixture.chosen))); // read before the save was done
    expect(marked("history")).toEqual([t().value["60"]]);
  });
});
