import { JOURNAL_ITEMS } from "@/lib/journal";
import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { InsightsView } from "@/components/insights/InsightsView";
import { JournalCards } from "@/components/insights/JournalCards";
import userEvent from "@testing-library/user-event";
import { home } from "../fixtures/home";
import * as f from "../fixtures/insights";
import * as j from "../fixtures/journal";

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
function stub(insights: unknown, homeBody: unknown = home) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => json(url === "/api/home" ? homeBody : insights)),
  );
}

describe("JournalCards", () => {
  it("one row per card with data, ONE progress line for the waiting, footer with both lines", () => {
    const { container } = render(<JournalCards journal={j.journalInsights} />);
    expect(screen.getByRole("heading", { level: 2, name: "Journal" })).toBeInTheDocument();
    const rows = container.querySelectorAll("li.wk-item");
    expect(rows).toHaveLength(2);
    expect(rows[0].querySelector("summary")).toHaveTextContent("After alcohol: HRV 7.4 ms lower the next morning");
    expect(rows[1].querySelector("summary")).toHaveTextContent("Sports massage: no clear difference yet");
    expect(container.querySelectorAll(".ui-wait")).toHaveLength(1);
    expect(container.querySelector(".ui-wait")).toHaveTextContent("1 more needs data. Closest: sauna, 2 of 5 days. Each compared with the days you did not log it.");
    expect(container.textContent).not.toContain("JOURNAL:");
    // the page's one GUARDRAIL lives in InsightsView; the J3 line is inside the row's disclosure
    expect(container.querySelector("details")).toHaveTextContent("Days you did not log count as days without.");
    expect(container.querySelectorAll(".wk-intro")).toHaveLength(0);
  });

  it("a CLEAR card on fixed days has the sentence under its finding; a card without the field, or not clear, has none", () => {
    const { container } = render(
      <JournalCards journal={{ ...j.journalInsights, cards: [j.cardAlcoholFixedDays, { ...j.cardAlcohol, id: "JOURNAL:SAUNA", item: "SAUNA" }, j.cardMassageUnclearBig] }} />,
    );
    const rows = container.querySelectorAll("li.wk-item");
    const sentence = "This nearly always falls on fixed days of the week. It may also be those days.";
    expect(within(rows[0].querySelector("summary") as HTMLElement).getByText(sentence)).toBeVisible();
    expect(rows[0].querySelector("summary")).toHaveTextContent(`After alcohol: HRV 7.4 ms lower the next morning ${sentence}`);
    expect(rows[1].querySelector(".wk-fixed")).toBeNull();
    // not clear at 0.9 SD: no number in the sentence, the size stays behind the tap
    expect(rows[2].querySelector("summary")).toHaveTextContent("Sports massage: no clear difference yet");
    expect(rows[2].querySelector("summary")?.textContent).not.toMatch(/\d/);
    expect(rows[2].querySelector("details")).toHaveTextContent("0.9 SD");
  });

  it("caps visible rows at 5 with 'Show all N'", async () => {
    const cards = Array.from({ length: 7 }, (_, i) => ({ ...j.cardAlcohol, id: `JOURNAL:X${i}` }));
    const { container } = render(<JournalCards journal={{ ...j.journalInsights, cards }} />);
    expect(container.querySelectorAll("li.wk-item")).toHaveLength(5);
    await userEvent.click(screen.getByRole("button", { name: "Show all 7" }));
    expect(container.querySelectorAll("li.wk-item")).toHaveLength(7);
    expect(screen.queryByRole("button", { name: /Show all/ })).toBeNull();
  });

  it("disclosure: counts, size, 7-metric table with em dashes, workout days, dates", () => {
    const { container } = render(<JournalCards journal={j.journalInsights} />);
    const row = container.querySelector("li.wk-item") as HTMLElement;
    const details = row.querySelector("details") as HTMLElement;
    expect(details).not.toHaveAttribute("open");
    expect(details).toHaveTextContent("1.1 SD · 6 times");
    expect(details).toHaveTextContent("6 days with, 24 days without.");
    const body = within(details.querySelector("table") as HTMLElement).getAllByRole("row");
    expect(body).toHaveLength(8); // header + 7
    expect(within(body[1]).getAllByRole("cell").map((c) => c.textContent)).toEqual(["−6.9 ms", "+0.5 ms"]);
    expect(within(body[3]).getAllByRole("cell").map((c) => c.textContent)).toEqual(["—", "—"]);
    expect(details).toHaveTextContent("2 of these days also had a workout.");
    expect(details).toHaveTextContent("15 Nov, 8 Nov");
    const second = container.querySelectorAll("li.wk-item")[1];
    expect(second).not.toHaveTextContent("also had a workout");
  });

  it("caps the date list with 'and N earlier'", () => {
    render(<JournalCards journal={{ ...j.journalInsights, cards: [j.cardAlcoholManyDays] }} />);
    expect(screen.getByText("and 5 earlier")).toBeInTheDocument();
  });

  it("only waiting cards: no rows, just the progress line", () => {
    const { container } = render(<JournalCards journal={j.journalInsightsOnlyWaiting} />);
    expect(container.querySelectorAll("li")).toHaveLength(0);
    expect(container.querySelector(".ui-wait")).toHaveTextContent("2 more need data. Closest: travel, 4 of 5 days.");
    expect(container).not.toHaveTextContent("Each compared"); // no rows: nothing to compare yet
  });

  it("empty: ONE honest line, no footer", () => {
    const { container } = render(<JournalCards journal={j.journalInsightsEmpty} />);
    expect(container.querySelectorAll("p")).toHaveLength(1);
    expect(container).toHaveTextContent(
      "Nothing logged yet. Log what you did with the Journal row on Today; effects show after about 5 days with and 5 days without.",
    );
  });
});

describe("InsightsView with the journal", () => {
  it("shows the Journal section after the findings", async () => {
    stub({ ...f.insightsAll, journal: j.journalInsights });
    render(<InsightsView />);
    const h = await screen.findByRole("heading", { level: 2, name: "Journal" });
    expect(h).toBeInTheDocument();
    expect(screen.getByText(/After alcohol: HRV 7.4 ms lower/)).toBeInTheDocument();
    expect(screen.getByText(/1 more needs data. Closest: sauna/)).toBeInTheDocument();
  });

  it("no sessions yet: the journal still shows", async () => {
    stub({ ...f.insightsEmpty, journal: j.journalInsightsEmpty });
    render(<InsightsView />);
    expect(await screen.findByText(/Nothing logged yet/)).toBeInTheDocument();
  });

  it("body log rows say 'after sports massage' and never a raw JOURNAL: code", async () => {
    stub(
      { ...f.insightsAll, journal: j.journalInsights },
      { ...home, painPatterns: { minObservations: 5, parts: [j.painJournalHeadline] } },
    );
    const { container } = render(<InsightsView />);
    await screen.findByText("Lower back better the day after sports massage");
    expect(container).toHaveTextContent("It may be worth keeping sports massage in your week.");
    expect(container.textContent).not.toMatch(/JOURNAL:|NO_WORKOUT/);
  });
});

describe("JOURNAL: headline fixture (ADR 0010 section 7)", () => {
  it("the fixture pins JOURNAL:<ITEM> ids of catalogue items; no raw id reaches the page", () => {
    const { worse, better } = j.painJournalHeadline.headline;
    expect([worse, better]).toEqual(["JOURNAL:SAUNA", "JOURNAL:SPORTS_MASSAGE"]);
    for (const id of [worse, better]) expect(JOURNAL_ITEMS.some((i) => `JOURNAL:${i.id}` === id)).toBe(true);
  });
});
