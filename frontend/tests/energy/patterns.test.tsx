// ADR 0034 section 10 and design section 9.3 (E10): "Wat je ziet in je gegevens" at /energie/gegevens. The bodies are the backend's contract
// fixtures (docs/adr/0034-fixtures: energy-patterns-ok, -learning, -consent-missing); a test that needs another shape takes the real
// file and changes one value in the test.
process.env.TZ = "Europe/Amsterdam";

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { StrictMode } from "react";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { EnergyPatternsView } from "@/components/energy/EnergyPatterns";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie/gegevens", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;
type Body = Record<string, unknown>;
type Call = { method: string; path: string };

function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

/** The server: `patterns` answers the reads in order (the last one repeats); `categories` fails when null. */
function backend(patterns: (Body | Response | Error | Promise<Response | Error>)[], opts: { categories?: Body | null; consent?: (body: unknown) => Response } = {}) {
  const calls: Call[] = [];
  let n = 0;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      calls.push({ method, path });
      if (method === "GET" && path === "/api/energy/patterns") {
        const a = patterns[Math.min(n++, patterns.length - 1)];
        const r = await a;
        if (r instanceof Error) throw r;
        return (r instanceof Response ? r : json(r)).clone();
      }
      if (method === "GET" && path === "/api/energy/categories") return opts.categories === null ? json({ code: "X" }, 500) : json(opts.categories ?? fixture("energy-categories"));
      if (method === "POST" && path === "/api/energy/consent") return (opts.consent ?? (() => json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T13:55:00Z" })))(init?.body);
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  return { calls, reads: () => calls.filter((c) => c.method === "GET" && c.path === "/api/energy/patterns").length };
}
const ok = () => fixture("energy-patterns-ok") as unknown as Body;
const loaded = async () => {
  const view = render(<EnergyPatternsView />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
afterEach(() => vi.unstubAllGlobals());

describe("empty rows of the patterns page", () => {
  it("a progress row with no days yet is not drawn", async () => {
    const body = ok() as { progress: { item: unknown; sampleSize: number }[] };
    body.progress = body.progress.map((p, i) => (i === 0 ? { ...p, sampleSize: 0 } : p));
    const drawn = body.progress.filter((p) => p.sampleSize >= 1).length;
    backend([body as unknown as Body]);
    const { container } = await loaded();
    expect(drawn).toBeGreaterThan(0);
    expect(container.querySelectorAll(".ed-prog")).toHaveLength(drawn);
  });

  it("with no logging days the logging-days sentence is absent", async () => {
    backend([ok()]);
    const first = await loaded();
    expect(first.container.textContent).toMatch(/You logged something on \d+ days/);
    first.unmount();
    backend([{ ...ok(), loggingDays: 0, lookback: { weeks: 26, loggingDays: 0 } }]);
    const { container } = await loaded();
    expect(container.textContent).not.toMatch(/You logged something on/);
  });

  it("nothing logged in the last 8 weeks but something in the 26: the sentence stays", async () => {
    backend([{ ...ok(), loggingDays: 0, lookback: { weeks: 26, loggingDays: 40 } }]);
    await loaded();
    expect(screen.getByText("You logged something on 40 days. This page looks back 26 weeks.")).toBeInTheDocument();
  });
});

describe("the patterns page", () => {
  it("the patterns page always shows the samenhang note", async () => {
    // with cards
    backend([ok()]);
    const withCards = await loaded();
    const note = screen.getByText(e["energy.patterns.note"]);
    expect(note).toBeVisible();
    expect(note.closest("details")).toBeNull(); // never in a disclosure
    // it is the first thing in the page's content, before the count and the cards
    const main = withCards.container.querySelector("main") as HTMLElement;
    expect(main.querySelector(".ed-pnote")).toBe(main.querySelector("p"));
    // D17: it heads both columns, so it is a child of the page, not of the first column
    expect(main.querySelector(".ed-pnote")?.parentElement).toBe(main);
    withCards.unmount();
    // with no card at all
    backend([fixture("energy-patterns-learning") as unknown as Body]);
    const learning = await loaded();
    expect(screen.getByText(e["energy.patterns.note"])).toBeVisible();
    expect(screen.getByText(b["battery.patterns.empty"])).toBeInTheDocument(); // ADR 0035 7.7: the new empty line, not the fatigue one
    expect(screen.queryByText(e["energy.patterns.empty"])).not.toBeInTheDocument();
    expect(screen.getByText("Not enough days yet for rest: 1 of 5.")).toBeInTheDocument(); // REST is in progress with one day
    learning.unmount();
  });

  it("a card is one ruled row: the item, the sentence, the count; the page names no strength and no number but the days", async () => {
    backend([ok()]);
    const { container } = await loaded();
    const rows = container.querySelectorAll(".ed-find");
    const cards = within(container.querySelector("#ed-cards-h")!.closest("section") as HTMLElement);
    expect(cards.getByRole("heading", { name: e["energy.patterns.cards.title"] })).toBeInTheDocument();
    expect(cards.getByText("Visit")).toBeInTheDocument();
    expect(cards.getByText("On days with a visit your energy usually dropped further.")).toBeInTheDocument(); // LOWEST_SAME WORSE
    expect(cards.getByText("8 days with, 23 days without.")).toBeInTheDocument();
    expect(rows.length).toBe(1 + 2); // one card and two moment effects, all rows of one list grammar
    expect(container.textContent).not.toMatch(/CLEAR|effectSd|-3\.3|6\.8/);
    expect(screen.getByText("You logged something on 59 days. This page looks back 26 weeks.")).toBeInTheDocument();
  });

  it("an old server (no lookback, or a malformed one) says 8 weeks with the old logging days", async () => {
    const body = ok() as { lookback?: unknown };
    delete body.lookback;
    backend([body]);
    const first = await loaded();
    expect(screen.getByText("You logged something on 30 days. This page looks back 8 weeks.")).toBeInTheDocument();
    first.unmount();
    backend([{ ...ok(), lookback: { weeks: "26", loggingDays: 59 } }]);
    await loaded();
    expect(screen.getByText("You logged something on 30 days. This page looks back 8 weeks.")).toBeInTheDocument();
  });

  it("own, journal and stress items draw no icon, only the label; a category and a nap keep theirs", async () => {
    const body = ok() as { cards: { item: Record<string, unknown> }[] };
    const card = body.cards[0];
    const item = (i: Record<string, unknown>) => ({ ...card, item: { code: null, ownCategory: null, name: null, ...i } });
    body.cards = [
      item({ kind: "OWN", ownCategory: 1, name: "Wandelen" }),
      item({ kind: "JOURNAL", code: "COFFEE" }),
      item({ kind: "GARMIN", code: "GARMIN_STRESS" }),
      item({ kind: "CATEGORY", code: "VISIT" }),
      item({ kind: "GARMIN", code: "GARMIN_NAP" }),
    ];
    backend([body as unknown as Body]);
    const { container } = await loaded();
    const labs = Array.from(container.querySelectorAll("#ed-cards-h + ul .ed-lab"));
    expect(labs).toHaveLength(5);
    expect(labs.map((l) => l.querySelectorAll("svg").length)).toEqual([0, 0, 0, 1, 1]);
    expect(labs[0]).toHaveTextContent("Wandelen");
  });

  it("the moment effects say it in the person's words, with the names of own items", async () => {
    backend([ok()]);
    await loaded();
    const section = screen.getByRole("heading", { name: e["energy.patterns.effects.title"] }).closest("section") as HTMLElement;
    const list = within(section);
    expect(list.getByText("After a visit your energy was on average 6 lower than usual for that time (8 times).")).toBeInTheDocument();
    expect(list.getByText("After Lezen your energy was on average 3 higher than usual for that time (6 times).")).toBeInTheDocument();
    expect(section.querySelectorAll(".ed-find")).toHaveLength(2); // ADR 0034 19.10: Nap (3 times) and Wandelen (4 times) are not listed
  });

  it("an effect that went the other way says less; a zero mean (an older server) says as usual", async () => {
    const body = ok() as { momentEffects: { extraMean: number }[] };
    body.momentEffects[0].extraMean = 5;
    body.momentEffects[1].extraMean = 0;
    backend([body as unknown as Body]);
    await loaded();
    expect(screen.getByText("After a visit your energy was on average 5 higher than usual for that time (8 times).")).toBeInTheDocument();
    expect(screen.getByText("After Lezen your energy was on average as usual for that time (6 times).")).toBeInTheDocument();
  });

  it("the progress lines show the days so far, and say it once to a screen reader", async () => {
    backend([ok()]);
    const { container } = await loaded();
    const section = screen.getByRole("heading", { name: e["energy.patterns.progress.title"] }).closest("section") as HTMLElement;
    const prog = Array.from(section.querySelectorAll(".ed-prog"));
    expect(prog.map((p) => p.querySelector("span")?.textContent)).toEqual(["Wandelen", "Nap", "Nap (Garmin)"]);
    // the visible label is hidden too: the .ed-sr sentence already names the item
    expect(prog[0].querySelector("span")).toHaveAttribute("aria-hidden", "true");
    expect(prog[0].querySelectorAll(".ed-tally i")).toHaveLength(5);
    expect(prog[0].querySelectorAll(".ed-tally i[data-on]")).toHaveLength(4); // the tally is shapes: filled = days
    expect(prog[0].querySelector(".ed-c")).toHaveTextContent("4 of 5");
    expect(prog[0].querySelector(".ed-sr")).toHaveTextContent("Not enough days yet for Wandelen: 4 of 5.");
    // the drawn tally and the "n of 5" are hidden from a screen reader: it hears the fixed sentence only
    expect(prog[0].querySelector(".ed-tally")).toHaveAttribute("aria-hidden", "true");
    expect(prog[0].querySelector(".ed-c")).toHaveAttribute("aria-hidden", "true");
    expect(within(section).getByText(e["energy.patterns.how"])).toBeInTheDocument();
    expect(container.querySelectorAll(".ed-prog")).toHaveLength(3);
  });

  it("progress lines list at most five items", async () => {
    const body = ok() as { progress: { item: unknown; sampleSize: number }[] };
    const first = body.progress[0];
    body.progress = Array.from({ length: 8 }, (_, i) => ({ ...first, sampleSize: 4 - (i % 4) }));
    backend([body as unknown as Body]);
    const { container } = await loaded();
    expect(container.querySelectorAll(".ed-prog")).toHaveLength(5);
  });

  it("own items are named by the body itself: the page reads no categories", async () => {
    const api = backend([ok()]);
    const { container } = await loaded();
    expect(container.textContent).toMatch(/Wandelen/);
    expect(api.calls.some((c) => c.path.startsWith("/api/energy/categories"))).toBe(false);
  });

  it("an own item with no name is left out rather than shown without one", async () => {
    const body = ok() as { progress: { item: { name: string | null } }[]; momentEffects: { item: { kind: string; name: string | null } }[] };
    body.progress[0].item.name = null;
    body.momentEffects.find((m) => m.item.kind === "OWN")!.item.name = null;
    backend([body as unknown as Body]);
    const { container } = await loaded();
    expect(container.textContent).not.toMatch(/Wandelen|After Lezen/);
    expect(container.querySelectorAll(".ed-find")).toHaveLength(1 + 1); // the card and the visit; the nameless own effect is gone
    expect(container.querySelectorAll(".ed-prog")).toHaveLength(2); // Nap and Nap (Garmin)
    expect(screen.getByText(e["energy.patterns.note"])).toBeVisible();
  });

  it("only CLEAR cards are drawn: a card of another strength has no sentence", async () => {
    const body = ok() as { cards: { strength: string }[] };
    body.cards.push({ ...body.cards[0], strength: "SMALL" });
    backend([body as unknown as Body]);
    const { container } = await loaded();
    expect(container.querySelectorAll("#ed-cards-h ~ ul .ed-find")).toHaveLength(1);
  });

  it("no moment effects but cards (#337): the page keeps its cards and draws no 'after your moments' section; with nothing at all it shows only the invitation", async () => {
    backend([{ ...ok(), momentEffects: [] }]);
    const first = await loaded();
    expect(screen.getByText("8 days with, 23 days without.")).toBeInTheDocument();
    expect(first.container.querySelectorAll(".ed-find")).toHaveLength(1);
    expect(screen.queryByRole("heading", { name: e["energy.patterns.effects.title"] })).not.toBeInTheDocument();
    first.unmount();
    backend([{ ...ok(), cards: [], momentEffects: [], unclear: [], progress: [] }]);
    const { container } = await loaded();
    expect(screen.getByText(b["battery.patterns.empty"])).toBeInTheDocument();
    expect(container.querySelectorAll(".ed-find")).toHaveLength(0);
    expect(screen.queryByRole("heading", { name: e["energy.patterns.effects.title"] })).not.toBeInTheDocument();
    expect(container.querySelector("main")).toHaveAttribute("data-state", "OK");
  });

  it("a journal item is named with its journal words", async () => {
    const body = ok() as { cards: { item: unknown }[] };
    body.cards[0].item = { kind: "JOURNAL", code: "ALCOHOL", ownCategory: null };
    backend([body as unknown as Body]);
    await loaded();
    expect(screen.getByText("Alcohol")).toBeInTheDocument();
    expect(screen.getByText("On days with alcohol your energy usually dropped further.")).toBeInTheDocument();
  });
});

describe("the unclear section and the how line (ADR 0034 19.3-19.6)", () => {
  const unclear = () => fixture("energy-patterns-unclear") as unknown as Body;
  const howCount = (c: HTMLElement) => c.textContent!.split(e["energy.patterns.how"]).length - 1;
  const headings = (c: HTMLElement) => Array.from(c.querySelectorAll("h2")).map((h) => h.textContent);

  it("one line of names in the server's order, after the moments and before the progress, with the how line once under the progress", async () => {
    backend([unclear()]);
    const { container } = await loaded();
    expect(headings(container)).toEqual([e["energy.patterns.cards.title"], e["energy.measured.title"], e["energy.patterns.effects.title"], e["energy.patterns.unclear.title"], e["energy.patterns.progress.title"]]);
    const section = screen.getByRole("heading", { name: e["energy.patterns.unclear.title"] }).closest("section") as HTMLElement;
    expect(section.querySelectorAll("p")).toHaveLength(1); // the names only: the how line sits under the progress
    expect(within(section).getByText("Groceries, Hardlopen, Nap (Garmin)")).toBeInTheDocument();
    expect(section.querySelector("ul, li, svg")).toBeNull();
    expect(screen.getByText(e["energy.patterns.since"].replace("{weeks}", "26").replace("{n}", "59"))).toBeInTheDocument();
    expect(howCount(container)).toBe(1);
    const progress = screen.getByRole("heading", { name: e["energy.patterns.progress.title"] }).closest("section") as HTMLElement;
    expect(within(progress).getByText(e["energy.patterns.how"])).toBeInTheDocument();
  });

  it("with no progress the how line sits under the unclear section; with neither it is absent", async () => {
    backend([{ ...unclear(), progress: [] }]);
    const first = await loaded();
    const section = screen.getByRole("heading", { name: e["energy.patterns.unclear.title"] }).closest("section") as HTMLElement;
    expect(within(section).getByText(e["energy.patterns.how"])).toBeInTheDocument();
    expect(howCount(first.container)).toBe(1);
    first.unmount();
    backend([{ ...unclear(), progress: [], unclear: [] }]);
    const none = await loaded();
    expect(howCount(none.container)).toBe(0);
    expect(headings(none.container)).not.toContain(e["energy.patterns.unclear.title"]);
  });

  it("with progress only (an empty unclear list) the how line is once under the progress", async () => {
    backend([{ ...ok(), unclear: [] }]);
    const { container } = await loaded();
    expect(headings(container)).not.toContain(e["energy.patterns.unclear.title"]);
    expect(howCount(container)).toBe(1);
  });

  it("an own item without a name is left out, an archived own item is named, a malformed row is dropped", async () => {
    const body = unclear() as { unclear: unknown[] };
    const own = (n: number, name: string | null) => ({ item: { kind: "OWN", code: null, ownCategory: n, name } });
    body.unclear = [own(5, null), own(6, "Oud project"), { item: { kind: "NOPE" } }, { nothing: 1 }, { item: { kind: "CATEGORY", code: "NAP", ownCategory: null, name: null } }];
    backend([body]);
    const { container } = await loaded();
    expect(container.querySelector(".ed-unclear")).toHaveTextContent(/^Oud project, Nap$/);
  });

  it("no cards beside unclear items never asks to log more; without unclear items the invitation stays", async () => {
    backend([{ ...unclear(), cards: [] }]);
    const first = await loaded();
    expect(screen.getByText(e["energy.patterns.none"])).toBeInTheDocument();
    expect(screen.queryByText(b["battery.patterns.empty"])).not.toBeInTheDocument();
    first.unmount();
    backend([{ ...unclear(), cards: [], unclear: [] }]);
    await loaded();
    expect(screen.getByText(b["battery.patterns.empty"])).toBeInTheDocument();
    expect(screen.queryByText(e["energy.patterns.none"])).not.toBeInTheDocument();
  });

  it("an unclear list that is only nameless own items or blank codes draws no section", async () => {
    const body = unclear() as { unclear: unknown[] };
    const own = (name: string | null) => ({ item: { kind: "OWN", code: null, ownCategory: 5, name } });
    body.unclear = [own(null), own(" "), { item: { kind: "CATEGORY", code: "", ownCategory: null, name: null } }];
    backend([body]);
    const { container } = await loaded();
    expect(headings(container)).not.toContain(e["energy.patterns.unclear.title"]);
  });

  it("an old server (no unclear key) draws no section; a malformed unclear counts as none", async () => {
    const body = unclear() as { unclear?: unknown };
    delete body.unclear;
    backend([body]);
    const first = await loaded();
    expect(headings(first.container)).not.toContain(e["energy.patterns.unclear.title"]);
    first.unmount();
    backend([{ ...unclear(), unclear: "x" }]);
    const second = await loaded();
    expect(headings(second.container)).not.toContain(e["energy.patterns.unclear.title"]);
  });
});

describe("states of the patterns page", () => {
  it("while the first read is on its way the page shows a skeleton, then the data", async () => {
    const held = gate();
    backend([held.promise]);
    const { container } = render(<EnergyPatternsView />);
    expect(container.querySelector("[aria-busy]")).not.toBeNull();
    expect(screen.getByRole("heading", { level: 1, name: e["energy.patterns.title"] })).toBeInTheDocument();
    held.release(json(ok()));
    await waitFor(() => expect(container.querySelector("[aria-busy]")).toBeNull());
    expect(screen.getByText(e["energy.patterns.note"])).toBeInTheDocument();
  });

  it("a failed read, also an unreachable backend, says so once and Opnieuw reads again", async () => {
    const api = backend([new TypeError("network"), ok()]);
    render(<EnergyPatternsView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(e["energy.error"]);
    expect(screen.queryByText(e["energy.patterns.note"])).not.toBeInTheDocument(); // no half page
    fireEvent.click(screen.getByRole("button", { name: e["energy.retry"] }));
    expect(await screen.findByText(e["energy.patterns.note"])).toBeInTheDocument();
    expect(api.reads()).toBe(2);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("a non-contract body is an error, not an empty page", async () => {
    backend([{ state: "SOMETHING" } as Body]);
    render(<EnergyPatternsView />);
    expect(await screen.findByRole("alert")).toBeInTheDocument();
  });

  it("the page reads once and does not poll", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval"], shouldAdvanceTime: true });
    try {
      const api = backend([ok()]);
      await loaded();
      await act(async () => void (await vi.advanceTimersByTimeAsync(20 * 60_000)));
      expect(api.reads()).toBe(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it("consent missing shows the agreements door and no data; agreeing reads again and shows the page", async () => {
    // the server answers CONSENT_MISSING until the consent is posted, then the patterns (the state after the POST)
    const api = backend([fixture("energy-patterns-consent-missing") as unknown as Body, ok()]);
    render(<EnergyPatternsView />);
    const read = await screen.findByRole("button", { name: e["energy.consentMissing.read"] });
    expect(screen.queryByText(e["energy.patterns.note"])).not.toBeInTheDocument();
    expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument();
    read.focus();
    fireEvent.click(read);
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByRole("heading", { name: e["energy.consent.title"] })).toHaveFocus();
    fireEvent.click(dialog.getByRole("button", { name: e["energy.consent.agree"] }));
    expect(await screen.findByText(e["energy.patterns.note"])).toBeInTheDocument();
    expect(api.calls.filter((c) => c.method === "POST" && c.path === "/api/energy/consent")).toHaveLength(1);
    expect(api.reads()).toBe(2);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("Niet nu closes the consent sheet and returns the focus to the button that opened it", async () => {
    backend([fixture("energy-patterns-consent-missing") as unknown as Body]);
    render(<EnergyPatternsView />);
    const read = await screen.findByRole("button", { name: e["energy.consentMissing.read"] });
    read.focus();
    fireEvent.click(read);
    fireEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: e["energy.consent.later"] }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: e["energy.consentMissing.read"] })).toHaveFocus();
  });

  it("deferred reads answering out of order: the older answer never applies", async () => {
    // StrictMode sends two reads at mount (as `next dev` does): read 1 is held and answers last with the older body
    const first = gate();
    const second = gate();
    const api = backend([first.promise, second.promise]);
    const { container } = render(
      <StrictMode>
        <EnergyPatternsView />
      </StrictMode>,
    );
    await waitFor(() => expect(api.reads()).toBe(2));
    second.release(json(ok())); // the newer read answers first: the page with its card
    await waitFor(() => expect(container.querySelector("[aria-busy]")).toBeNull());
    expect(container.querySelectorAll(".ed-find").length).toBeGreaterThan(0);
    first.release(json(fixture("energy-patterns-learning"))); // the older answer: no cards
    await act(async () => undefined);
    await act(async () => undefined);
    expect(container.querySelectorAll(".ed-find").length).toBeGreaterThan(0);
    expect(screen.queryByText(b["battery.patterns.empty"])).not.toBeInTheDocument();
  });

  it("a failed read after the page was shown keeps the page (the error shows only while nothing was shown)", async () => {
    // the page is shown, then Niet nu / agree is not involved: a second read that fails (after the consent) changes nothing
    const api = backend([fixture("energy-patterns-consent-missing") as unknown as Body, new TypeError("network")]);
    render(<EnergyPatternsView />);
    fireEvent.click(await screen.findByRole("button", { name: e["energy.consentMissing.read"] }));
    fireEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: e["energy.consent.agree"] }));
    await waitFor(() => expect(api.reads()).toBe(2));
    await act(async () => undefined);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: e["energy.consentMissing.read"] })).toBeInTheDocument();
  });
});

describe("the batteries insights (ADR 0035 6.1, 7.7)", () => {
  const okBatteries = () => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0035-fixtures/battery-patterns-ok.json"), "utf8")) as { cards: { headline: { metric: string } }[] } & Body;

  it("the three-card fixture draws three sentences: BODY_NEXT and MIND_SAME from the batteries words, FATIGUE_NEXT from the energy words", async () => {
    backend([okBatteries()]);
    const { container } = await loaded();
    expect(container.querySelectorAll("#ed-cards-h + ul .ed-find")).toHaveLength(3);
    const text = container.textContent ?? "";
    expect(text).toContain("you usually gave Body a lower score"); // BODY_NEXT WORSE
    expect(text).toContain("you usually gave Mind a lower score"); // MIND_SAME WORSE
    expect(text).toContain("you were usually more tired"); // FATIGUE_NEXT WORSE
    expect(text).not.toMatch(/energy\.patterns\.|undefined/); // never a raw key
  });

  it("a card with a metric this client does not know is still dropped", async () => {
    const body = okBatteries();
    const bodyCard = body.cards.find((c) => c.headline.metric === "BODY_NEXT");
    if (!bodyCard) throw new Error("the fixture has no BODY_NEXT card");
    bodyCard.headline.metric = "SOMETHING_NEW";
    backend([body]);
    const { container } = await loaded();
    expect(container.textContent).not.toContain("you usually gave Body"); // the BODY_NEXT card
    expect(container.textContent).toContain("you usually gave Mind a lower score");
  });
});
