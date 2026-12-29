import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { InsightCardView } from "@/components/insights/InsightCardView";
import { InsightsView } from "@/components/insights/InsightsView";
import { cardText } from "@/lib/insights";
import { home, homeEmpty, painLowerBack, patternBasketball } from "../fixtures/home";
import * as f from "../fixtures/insights";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
/** Routes by path. /api/home (the body log) answers with the fixture unless given; an Error is a network failure. */
function stub(insights: (Response | Error)[], homeRes: Response | Error = json(home)) {
  const queue = [...insights];
  const fn = vi.fn(async (url: string) => {
    const next = url === "/api/home" ? homeRes : queue.length > 1 ? queue.shift() : queue[0];
    if (next instanceof Error) throw next;
    return (next as Response).clone();
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

describe("InsightCardView", () => {
  const row = (card = f.cardTypeClear) => {
    const r = render(<ul><InsightCardView card={card} /></ul>);
    return r.container;
  };

  it("TYPE CLEAR: one row with the finding and a tally, arithmetic and sessions in a closed disclosure", () => {
    const container = row();
    const li = container.querySelector("li") as HTMLElement;
    expect(li).toHaveAttribute("id", "TYPE:yoga");
    const summary = li.querySelector("summary") as HTMLElement;
    expect(summary).toHaveTextContent("After Yoga: HRV 6.2 ms higher the next morning");
    expect(within(summary).getByText("6 of 7 times")).toBeInTheDocument();
    const details = li.querySelector("details") as HTMLElement;
    expect(details).not.toHaveAttribute("open");
    expect(details).toHaveTextContent("0.9 SD · 7 sessions");
    expect(details).toHaveTextContent("6 of 7 went the same way.");
    expect(details).toHaveTextContent("1 session left out: another session followed before the next morning.");
    expect(within(details).getByText("All 7 eligible sessions")).toBeInTheDocument();
    const links = within(details).getAllByRole("link");
    expect(links).toHaveLength(7);
    expect(links[0]).toHaveAttribute("href", "/workouts/1234567890");
    expect(links[0]).toHaveTextContent("Mon 16 Nov, 07:30");
  });

  it("uses no colour classes for valence: BETTER, WORSE and null look the same", () => {
    for (const card of [f.cardTypeClear, f.cardTypeWorse, f.cardTypeSmall]) {
      const { container, unmount } = render(<ul><InsightCardView card={card} /></ul>);
      expect(container.querySelector("[class*='better'], [class*='worse']")).toBeNull();
      unmount();
    }
  });

  it("TYPE SMALL: valence null still shows size and N", () => {
    const container = row(f.cardTypeSmall);
    expect(container).toHaveTextContent("After Cycling: sleep score not clearly different the next morning");
    expect(container).toHaveTextContent("0.2 SD · 9 sessions");
    expect(container).not.toHaveTextContent("left out");
  });

  it.each([
    [f.cardRecoveryMorning1, "After Walking: no clear dip the day after"],
    [f.cardRecoveryMorning2, "After Running: HRV back to your normal after 2 days"],
    [f.cardRecoveryNotWithin2, "After Cycling: some measures still below your normal two days after"],
  ])("RECOVERY %#: %s", (card, finding) => {
    const container = row(card);
    expect(container.querySelector("summary")).toHaveTextContent(finding);
    expect(screen.getByText(/^First morning: /)).toBeInTheDocument();
    expect(screen.getByText(/2 sessions left out/)).toBeInTheDocument();
    expect(container.querySelector("summary .ui-tally")).toBeNull();
  });

  it.each([
    [f.cardTypeUnclearBig, "After Cycling: sleep score not clearly different the next morning"],
    [f.cardRecoveryMorning1, "After Walking: no clear dip the day after"],
    [f.cardTimeOfDayUnclear, "Cycling in the evening or the morning: sleep score not clearly different the next morning"],
    [f.cardBackToBackUnclear, "Two Cycling days in a row: HRV not clearly different the next morning"],
  ])("not clear %#: the row claims nothing, no strip and no size mark, the numbers stay behind the tap", (card, finding) => {
    const container = row(card);
    const summary = container.querySelector("summary") as HTMLElement;
    expect(summary).toHaveTextContent(finding);
    expect(summary.querySelector(".wk-finding")?.textContent).not.toMatch(/\d/);
    expect(container.querySelector(".v2-es")).toBeNull(); // the strip with the mean outside the band
    expect(container.querySelector(".wk-mark")).toBeNull(); // the size dot on the track
    const details = container.querySelector("details") as HTMLElement;
    expect(within(details).getByText(/^No clear effect ·/)).toBeInTheDocument();
    expect(details).toHaveTextContent(/\d\.\d SD/); // the numbers behind the tap stay
    expect(container.querySelector(".wk-fixed")).toBeNull();
  });

  it.each(f.cardsFixedDays.map((c) => [c.kind, c] as const))(
    "%s CLEAR on fixed days: the sentence stands under the finding in the summary, visible without a tap, read right after the finding",
    (_, card) => {
      const container = row(card);
      const summary = container.querySelector("summary") as HTMLElement;
      const sentence = within(summary).getByText("This nearly always falls on fixed days of the week. It may also be those days.");
      expect(sentence).toBeVisible();
      expect(container.querySelector("details")).not.toHaveAttribute("open");
      expect(sentence.closest("details")?.querySelector(":scope > summary")).toBe(summary);
      // read out after the finding: the sentence follows the finding in the document, and a space keeps the two words apart
      const finding = summary.querySelector(".wk-finding") as HTMLElement;
      expect(finding.compareDocumentPosition(sentence) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(summary.textContent).toContain(`${finding.textContent} This nearly always`);
    },
  );

  it("fixedDays false and an answer without the field show no sentence", () => {
    expect(row({ ...f.cardTypeClear, fixedDays: false }).querySelector(".wk-fixed")).toBeNull();
    expect(row(f.cardTypeClear).querySelector(".wk-fixed")).toBeNull();
  });

  it("TIME_OF_DAY: both group sizes, sessions tagged with their group", () => {
    const container = row(f.cardTimeOfDay);
    expect(container).toHaveTextContent("evening 5, morning 6 sessions");
    const items = container.querySelectorAll("details li");
    expect(items[0]).toHaveTextContent("evening sessions");
    expect(items[1]).toHaveTextContent("morning sessions");
    expect(items[0].querySelector("a")).toHaveAttribute("href", "/workouts/11");
  });

  it("BACK_TO_BACK: N as times and the single-day comparison", () => {
    const container = row(f.cardBackToBack);
    expect(container).toHaveTextContent("6 times");
    expect(container).toHaveTextContent("After a single day: HRV 2.0 ms lower.");
  });

  it("session group null: no group tag", () => {
    expect(row().querySelector(".wk-group-tag")).toBeNull();
  });

  it("names the track ends in the disclosure and never says cause", () => {
    expect(row()).toHaveTextContent("lowerhigher");
    for (const card of f.allCards) expect(cardText(card).toLowerCase()).not.toContain("cause");
  });

  it("many occasions: the count in words instead of squares that would not fit a phone", () => {
    const wide = { ...f.cardTypeClear, headline: f.cardTypeClear.headline, groups: f.cardTypeClear.groups.map((g) => ({ ...g, effects: g.effects.map((e) => ({ ...e, sampleSize: 20, sameDirection: 15 })) })) };
    const container = row(wide);
    expect(container.querySelector("summary .ui-tally")).toBeNull();
    expect(container.querySelector("summary")).toHaveTextContent("15 of 20");
  });

  it("lists 20 sessions and 'and N earlier'", () => {
    const many = {
      ...f.cardTypeClear,
      sessions: Array.from({ length: 26 }, (_, i) => ({ id: 100 + i, startTimeLocal: "2026-10-01T07:00:00", group: null })),
    };
    const container = row(many);
    expect(container.querySelectorAll("details li")).toHaveLength(20);
    expect(screen.getByText("and 6 earlier")).toBeInTheDocument();
  });
});

describe("InsightsView", () => {
  it("shows the heading and a reserved loading area, then only findings with data grouped by kind in order", async () => {
    stub([json(f.insightsAll)]);
    const { container } = render(<InsightsView />);
    expect(screen.getByRole("heading", { level: 1, name: "What works for you" })).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Reading your history");
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    const h2s = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
    expect(h2s).toEqual(["By session type", "How long recovery takes", "Morning or evening", "Back-to-back days", "Journal", "Your body log"]);
    const type = container.querySelector("[aria-labelledby]") as HTMLElement;
    expect(Array.from(type.querySelectorAll("li.wk-item")).map((e) => e.id)).toEqual(["TYPE:yoga", "TYPE:basketball", "TYPE:cycling"]);
    // nothing is rendered for an item without data
    expect(container.querySelectorAll("[data-status='NOT_ENOUGH_DATA']")).toHaveLength(0);
    expect(container).not.toHaveTextContent("not enough data yet (");
    expect(screen.getAllByText("Patterns in your own data, not proof of cause and not medical advice.")).toHaveLength(1);
  });

  it("collapses every NOT_ENOUGH_DATA card into ONE progress line naming the closest", async () => {
    stub([json(f.insightsAll)]);
    render(<InsightsView />);
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    const waiting = screen.getAllByText(/^\d+ more need data\./);
    const line = waiting.find((e) => /Hiking/.test(e.textContent ?? ""));
    expect(waiting.filter((e) => /Closest: Hiking, 3 of 5\.$/.test(e.textContent ?? ""))).toHaveLength(1);
    expect(line).toHaveTextContent("4 more need data. Closest: Hiking, 3 of 5.");
  });

  it("says so, once, for a kind with no cards at all", async () => {
    stub([json({ ...f.insightsAll, cards: [f.cardTypeClear] })]);
    render(<InsightsView />);
    expect(await screen.findByText("No session type has both morning and evening sessions yet.")).toBeInTheDocument();
    expect(screen.getByText("No session type has back-to-back days yet.")).toBeInTheDocument();
  });

  it("a kind whose cards all wait has no section of its own", async () => {
    stub([json({ ...f.insightsAll, cards: [f.cardTypeClear, f.cardRecoveryNotEnough] })]);
    render(<InsightsView />);
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    expect(screen.queryByRole("heading", { level: 2, name: "How long recovery takes" })).not.toBeInTheDocument();
    expect(screen.getByText(/1 more needs data\. Closest: Basketball, first morning, 2 of 5\./)).toBeInTheDocument();
  });

  it("empty: a left-aligned line with minSessions, the body log still shown", async () => {
    stub([json(f.insightsEmpty)]);
    render(<InsightsView />);
    expect(await screen.findByText(/No sessions synced yet/)).toHaveTextContent("about 5 sessions");
    expect(screen.getByRole("heading", { level: 2, name: "Your body log" })).toBeInTheDocument();
  });

  it("uses minSessions from the response for 'n of min'", async () => {
    stub([json({ ...f.insightsAll, minSessions: 8, cards: [f.cardTypeClear, f.cardTypeNotEnough] })]);
    render(<InsightsView />);
    expect(await screen.findByText("1 more needs data. Closest: Hiking, 3 of 8.")).toBeInTheDocument();
  });

  it("opens the finding a #hash points at", async () => {
    window.location.hash = "#TYPE:basketball";
    stub([json(f.insightsAll)]);
    const { container } = render(<InsightsView />);
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    // The hash opens the finding in an effect after the first paint: wait for it (was timing-flaky under a full run).
    await waitFor(() => expect(container.querySelector("#TYPE\\:basketball details")).toHaveAttribute("open"));
    window.location.hash = "";
  });

  it("error 500: alert, then Retry loads the page", async () => {
    stub([json({ code: "X" }, 500), json(f.insightsAll)]);
    render(<InsightsView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not load your patterns");
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    await screen.findByRole("heading", { level: 2, name: "By session type" });
  });

  it("502 reads as backend unreachable", async () => {
    stub([json({ code: "X" }, 502)], json({ code: "X" }, 502));
    render(<InsightsView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach the server");
  });

  it("a network failure reads as backend unreachable", async () => {
    stub([new TypeError("fetch failed")], new TypeError("fetch failed"));
    render(<InsightsView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach the server");
  });

  it("body log failing leaves the findings and says so in its own section", async () => {
    stub([json(f.insightsAll)], json({ code: "X" }, 500));
    render(<InsightsView />);
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    expect(screen.getByText(/Could not load your body log patterns/)).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("body log: patterns with data one line each with a tally, the rest ONE progress line, the footer once", async () => {
    stub([json(f.insightsAll)]);
    render(<InsightsView />);
    await screen.findByRole("heading", { level: 2, name: "Your body log" });
    const log = screen.getByRole("heading", { level: 2, name: "Your body log" }).closest("section") as HTMLElement;
    const rows = within(log).getAllByRole("listitem");
    expect(rows.map((r) => r.querySelector("summary")?.textContent)).toEqual([
      "Lower back worse after basketball4 of 5 times",
      "Lower back better the day after strength training4 of 5 times",
    ]);
    expect(within(log).getByText("1 more needs data. Closest: left upper calf after running, 2 of 5.")).toBeInTheDocument();
    expect(within(log).getAllByText(/not a diagnosis/)).toHaveLength(1);
    expect(log).toHaveTextContent("2 of 5 tagged by you, 3 matched automatically.");
  });

  it("body log: many occasions read as words, not squares", async () => {
    const big = { ...home.painPatterns, parts: [{ ...painLowerBack, patterns: [{ ...patternBasketball, n: 30, worse: 22 }] }] };
    stub([json(f.insightsAll)], json({ ...home, painPatterns: big }));
    render(<InsightsView />);
    const log = (await screen.findByRole("heading", { level: 2, name: "Your body log" })).closest("section") as HTMLElement;
    expect(log.querySelector(".ui-tally")).toBeNull();
    expect(log.querySelector("summary")).toHaveTextContent("22 of 30");
  });

  it("Retry asks the backend again (both requests)", async () => {
    const fn = stub([json({ code: "X" }, 500), json(f.insightsAll)]);
    render(<InsightsView />);
    await screen.findByRole("alert");
    const before = fn.mock.calls.length;
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    await screen.findByRole("heading", { level: 2, name: "By session type" });
    expect(fn.mock.calls.length).toBeGreaterThan(before);
    expect(fn.mock.calls.filter(([u]) => u === "/api/insights")).toHaveLength(2);
  });

  it("body log with no parts: one honest line", async () => {
    stub([json(f.insightsAll)], json(homeEmpty));
    render(<InsightsView />);
    expect(await screen.findByText(/Patterns show up here once you have said how a body part felt/)).toBeInTheDocument();
  });
});
