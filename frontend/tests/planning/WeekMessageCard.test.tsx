// ADR 0051 step 2, sections 3 (H16, H19-H22, H28, H29), 6.3 and 9.2, and the look (c): what the message about the week shows for every kind and
// state, where it stands on a Sunday and on a Monday, and that there is one message, not three. The taps are in WeekMessageStates.test.tsx.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PreviewSyncContext } from "@/components/onboarding/WeekStrip";
import { TodayView } from "@/components/status/TodayView";
import type { FixedWeekMeal, WeekResponse } from "@/lib/api";
import { registerDictionary, setActiveLang } from "@/lib/i18n";
import { nl } from "@/lib/i18n/nl";
import { announceRefresh, onRefresh } from "@/lib/refresh";
import { localTime } from "@/lib/status";
import * as f from "../fixtures/status";
import { json } from "../week/fixtures";
import { MONDAY, SUNDAY } from "./harness";
import { btn, card, changeProposal, comeBack, face, held, inCard, link, line, plain, scrollTo, setHidden, settle, stubClock, tap, text, visit, W, waitFace, weekFixture, weekServer, WK } from "./weekHarness";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => new URLSearchParams() }));

const MONDAY_10 = `${MONDAY}T10:00:00`;
const rowsOf = () => [...(card()?.querySelectorAll(".wm-rows > li") ?? [])];
/** What the eye reads in a row, part by part. */
const seen = (li: Element) => ["wm-day", "wm-time", "wm-name", "wk-line"].map((c) => plain(li.querySelector(`.${c}`)?.textContent).trim());
const spoken = (li: Element) => plain(li.querySelector(".ui-sr")?.textContent);
const eyebrow = () => plain(card()?.querySelector(".cn-eyebrow")?.textContent);
const before = (a: Element | null, b: Element | null) => expect((a as Element).compareDocumentPosition(b as Element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
const at = (iso: string) => localTime(iso);
const noteReady = { status: "READY", date: SUNDAY, partOfDay: "EVENING", text: "Slaap lekker.", writtenAt: "2027-01-10T18:00:00Z" };
const monday = (over: Parameters<typeof weekServer>[1] = {}, proposals?: ReturnType<typeof changeProposal>[]) => {
  vi.setSystemTime(new Date(MONDAY_10));
  return weekServer("monday", over, { today: MONDAY, proposals });
};

beforeEach(() => {
  localStorage.clear();
  stubClock();
  scrollTo(0);
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  scrollTo(0);
  setHidden(false);
});

describe("PROPOSAL, OPEN (section 6.3)", () => {
  it("eyebrow, title, the coach's words, the week in rows, both answers and the link to that week, in this order", async () => {
    weekServer("open");
    await visit();
    const week = weekFixture("open");
    expect(eyebrow()).toBe(`From your coach · ${at("2027-01-10T17:05:11Z")}`);
    expect(plain(inCard().getByRole("heading", { level: 2 }).textContent)).toBe("Week proposal, 11 – 17 January");
    expect(inCard().getByText(week.draft?.focus as string)).toBeInTheDocument();
    expect(rowsOf().map(seen)).toEqual([
      ["Mon", "18:00", "Hardlopen", "Easy · 35 min"],
      ["Tue", "19:30", "Basketbal", "Hard · 90 min · fixed session"],
      ["Thu", "18:00", "Krachttraining", "Normal · 45 min"],
      ["Sat", "10:00", "Langere duurloop", "Normal · 60 min"],
    ]);
    expect(inCard().getAllByRole("button").map((b) => b.textContent)).toEqual([WK()["draft.accept"], W()["week.msg.skip"]]);
    expect(btn(WK()["draft.accept"])).toHaveClass("wk-primary");
    expect(btn(W()["week.msg.skip"])).toHaveClass("ui-btn2");
    expect(link(W()["week.msg.look"])).toHaveAttribute("href", "/week?week=2027-W02");
    before(card()?.querySelector(".cn-eyebrow") as Element, card()?.querySelector("h2") as Element);
    before(card()?.querySelector(".wm-rows") as Element, card()?.querySelector(".wm-btns") as Element);
    before(card()?.querySelector(".wm-btns") as Element, link(W()["week.msg.look"]));
  });

  it("the rows are a list without buttons, each read out as one sentence, a fixed session with its words", async () => {
    weekServer("open");
    await visit();
    expect(inCard().getAllByRole("listitem")).toHaveLength(4);
    expect(card()?.querySelectorAll(".wm-rows button, .wm-rows a")).toHaveLength(0);
    expect(spoken(rowsOf()[0])).toBe("Monday 11 January, 18:00, Hardlopen, easy, 35 minutes");
    expect(spoken(rowsOf()[1])).toBe("Tuesday 12 January, 19:30, Basketbal, hard, 90 minutes, fixed session");
    expect(rowsOf()[0].querySelector(".wm-row")).toHaveAttribute("aria-hidden", "true");
  });

  it("in Dutch the words of section 9.2 and the days of the look", async () => {
    registerDictionary("nl", nl);
    setActiveLang("nl");
    weekServer("open");
    await visit();
    expect(eyebrow()).toBe(`Van je coach · ${at("2027-01-10T17:05:11Z")}`);
    expect(plain(inCard().getByRole("heading", { level: 2 }).textContent)).toBe("Weekvoorstel, 11 – 17 januari");
    expect(rowsOf().map((r) => seen(r)[0])).toEqual(["Ma", "Di", "Do", "Za"]);
    expect(inCard().getAllByRole("button").map((b) => b.textContent)).toEqual(["Neem dit plan", "Niet deze week"]);
    expect(spoken(rowsOf()[0])).toBe("maandag 11 januari, 18:00, Hardlopen, rustig, 35 minuten");
  });

  it("without the coach: the weekday and time, no coach text, the reason under the rows; a sore spot has its line (H28, H29)", async () => {
    const week = weekFixture("open-rules");
    weekServer({ ...week, draft: { ...(week.draft as NonNullable<WeekResponse["draft"]>), focus: "words of nobody" } });
    await visit();
    expect(eyebrow()).toBe(`Sunday ${at("2027-01-10T17:00:04Z")}`);
    expect(text()).not.toContain("words of nobody");
    expect(inCard().getByText(W()["week.msg.eased"])).toBeInTheDocument();
    const foot = card()?.querySelector(".wm-foot") as HTMLElement;
    expect(foot.textContent).toBe(WK()["draft.fallback.off"]);
    before(card()?.querySelector(".wm-rows") as Element, foot);
  });

  it("with the coach there is no line about a sore spot and none about a fallback", async () => {
    weekServer("open");
    await visit();
    expect(inCard().queryByText(W()["week.msg.eased"])).toBeNull();
    expect(card()?.querySelector(".wm-foot")).toBeNull();
  });

  it("a plan with meals says so under the rows; one meal in the singular; a fixed meal is not counted (H22)", async () => {
    const week = weekFixture("meals");
    const s = weekServer(week);
    await visit();
    const line = inCard().getByText("With 2 meals. You can see them in Week.");
    before(card()?.querySelector(".wm-rows") as Element, line);
    let kept = 0;
    const own: FixedWeekMeal = { id: null, fixed: true, fixedMealId: "f1", slot: "LUNCH", recipeId: null, recipeName: "Kwark", kcal: 300 };
    s.state.week = { ...week, days: week.days.map((d) => ({ ...d, meals: d.meals.map((m) => (kept++ === 0 ? m : own)) })) };
    await comeBack();
    expect(text()).toContain("With 1 meal. You can see it in Week.");
  });

  it("while the verdict shows 'Fetch now' the black button is the lighter one (M6)", async () => {
    weekServer("open", { "GET /api/status": () => json({ ...f.nightPending, date: SUNDAY }) });
    await visit();
    expect(screen.getAllByRole("button", { name: /Fetch now/ }).some((b) => b.closest(".v3-verdict, .v5-hero, header, section") !== null)).toBe(true);
    expect(btn(WK()["draft.accept"])).toHaveClass("ui-btn2");
    expect(btn(WK()["draft.accept"])).not.toHaveClass("wk-primary");
  });
});

describe("EMPTY, FIXED, PAUSE (H19, H20, H28): the words of who speaks, and no choice where there is none", () => {
  const withCoach = (w: WeekResponse): WeekResponse => ({ ...w, coach: { available: true, enabled: true, providerName: "Gemini" } });

  it("EMPTY by the rules: 'we', the link 'Choose days' to the fixed sessions, no button, no row", async () => {
    weekServer("empty");
    await visit();
    expect(eyebrow()).toBe(`Sunday ${at("2027-01-10T17:00:04Z")}`);
    expect(inCard().getByRole("heading", { level: 2 })).toBeInTheDocument();
    expect(inCard().getByText(W()["week.msg.empty.rules"])).toBeInTheDocument();
    expect(link(W()["week.msg.empty.link"])).toHaveAttribute("href", "/settings/coach?edit=fixed");
    expect(inCard().queryAllByRole("button")).toHaveLength(0);
    expect(rowsOf()).toHaveLength(0);
  });

  it("EMPTY with the coach: 'I'", async () => {
    weekServer(withCoach(weekFixture("empty")));
    await visit();
    expect(eyebrow()).toBe(`From your coach · ${at("2027-01-10T17:00:04Z")}`);
    expect(inCard().getByText(W()["week.msg.empty.coach"])).toBeInTheDocument();
  });

  it("FIXED on a Sunday: next week and the number, only 'Your week', no row", async () => {
    weekServer("fixed");
    await visit();
    expect(inCard().getByText(`Next week has your 2 fixed sessions. ${W()["week.msg.fixed.nothing.rules"]}`)).toBeInTheDocument();
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week?week=2027-W02");
    expect(inCard().queryAllByRole("button")).toHaveLength(0);
    expect(rowsOf()).toHaveLength(0);
  });

  it("FIXED with one session, with the coach, on a Monday: 'this week', singular, 'I'", async () => {
    vi.setSystemTime(new Date(MONDAY_10));
    weekServer(withCoach(weekFixture("fixed-one")), {}, { today: MONDAY });
    await visit();
    expect(inCard().getByText(`${W()["week.msg.fixed.this.one"]} ${W()["week.msg.fixed.nothing.coach"]}`)).toBeInTheDocument();
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week");
  });

  it("PAUSE: the eyebrow, one line and 'Send again'; no title", async () => {
    weekServer("pause");
    await visit();
    expect(inCard().queryByRole("heading")).toBeNull();
    expect(inCard().getByText(W()["week.msg.pause.coach"])).toBeInTheDocument();
    expect(inCard().getAllByRole("button").map((b) => b.textContent)).toEqual([W()["planning.resume"]]);
  });

  it("PAUSE without the coach: 'we'", async () => {
    weekServer({ ...weekFixture("pause"), coach: { available: false, enabled: false, providerName: null } });
    await visit();
    expect(inCard().getByText(W()["week.msg.pause.rules"])).toBeInTheDocument();
  });

  it("EMPTY goes once days were chosen: coming back finds no message", async () => {
    const s = weekServer("empty");
    await visit();
    expect(card()?.dataset.kind).toBe("EMPTY");
    s.state.week = { ...weekFixture("empty"), message: null };
    await comeBack();
    expect(card()).toBeNull();
  });
});

describe("TAKEN and SKIPPED as the server sends them (another device, a reload)", () => {
  it("TAKEN: the first session still to do, 'Your week' and 'Never mind'", async () => {
    weekServer("taken");
    await visit();
    expect(plain(line()?.textContent)).toContain("Your plan is set. Your first session is tomorrow at 18:00: Hardlopen.");
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week?week=2027-W02");
    expect(btn(W()["week.msg.taken.undo"])).toBeInTheDocument();
  });

  it("SKIPPED: the line, 'View it after all' and 'Never send again' (not green, S5)", async () => {
    weekServer("skipped");
    await visit();
    expect(line()?.textContent).toContain(W()["week.msg.skipped"]);
    expect(inCard().getAllByRole("button").map((b) => b.textContent)).toEqual([W()["week.msg.skipped.undo"], W()["week.msg.stop"]]);
    expect(btn(W()["week.msg.stop"])).toHaveClass("wk-del");
  });
});

describe("nothing to draw", () => {
  it.each([
    ["running (GENERATING)", () => weekFixture("running")],
    ["an own draft", () => weekFixture("none")],
    ["an older server without `message`", () => {
      const { message: _drop, ...w } = weekFixture("open");
      void _drop;
      return w as WeekResponse;
    }],
    ["a kind this client does not know", () => ({ ...weekFixture("open"), message: { ...weekFixture("open").message, kind: "SOMETHING" } }) as unknown as WeekResponse],
    ["a state this client does not know", () => ({ ...weekFixture("open"), message: { ...weekFixture("open").message, state: "LATER" } }) as unknown as WeekResponse],
    ["a state named like an object's own", () => ({ ...weekFixture("open"), message: { ...weekFixture("open").message, state: "constructor" } }) as unknown as WeekResponse],
    ["OPEN about another plan than the served draft", () => ({ ...weekFixture("open"), message: { ...weekFixture("open").message, planId: 999 } }) as WeekResponse],
    ["FIXED without a number", () => ({ ...weekFixture("fixed"), message: { ...weekFixture("fixed").message, fixedCount: null } }) as WeekResponse],
  ])("%s: no card", async (_name, week) => {
    weekServer(week());
    await visit();
    expect(card()).toBeNull();
  });

  it("the picture of Vandaag in the setup has no card", async () => {
    const s = weekServer("open");
    render(
      <PreviewSyncContext.Provider value={{ status: null }}>
        <TodayView />
      </PreviewSyncContext.Provider>,
    );
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(s.fetch.calls()).toContain("GET /api/week?week=2027-W02"));
    await settle();
    expect(card()).toBeNull();
  });

  it("Weekplan off: no card", async () => {
    const s = weekServer("open");
    s.state.help = { ...s.state.help, week: { on: false, why: null } };
    const { refreshFunctions } = await import("@/lib/functions");
    await refreshFunctions();
    await visit();
    expect(card()).toBeNull();
  });
});

describe("the place and when it is put in (H22, M10)", () => {
  it("Sunday: directly after the verdict, before the plan and the check-in", async () => {
    weekServer("open");
    await visit();
    before(screen.getByRole("heading", { level: 1 }), card());
    before(card(), screen.getByRole("heading", { name: /How do you feel|How are you feeling/ }));
    const stack = document.querySelector(".v5-stack") as HTMLElement;
    expect([...stack.children].indexOf(card() as HTMLElement)).toBe(1);
  });

  it("Monday: in the next-step place, after the open check-in, with its day in the eyebrow", async () => {
    monday();
    await visit();
    before(screen.getByRole("heading", { name: /How do you feel|How are you feeling/ }), card());
    expect(eyebrow()).toBe(`From your coach · Sunday ${at("2027-01-10T17:05:11Z")}`);
    expect(link(W()["week.msg.look"])).toHaveAttribute("href", "/week");
  });

  it("a session of today that is over is not a row; with none left the text and the buttons stand alone", async () => {
    vi.setSystemTime(new Date(`${MONDAY}T18:36:00`));
    const s = weekServer("monday", {}, { today: MONDAY });
    await visit();
    expect(rowsOf().map((r) => seen(r)[0])).toEqual(["Tue", "Thu", "Sat"]);
    s.state.week = { ...weekFixture("monday"), days: weekFixture("monday").days.map((d) => (d.date === MONDAY ? d : { ...d, workouts: [] })) };
    await comeBack();
    expect(card()?.querySelector(".wm-rows")).toBeNull();
    expect(btn(WK()["draft.accept"])).toBeInTheDocument();
  });

  it("a session of today that still runs is a row", async () => {
    vi.setSystemTime(new Date(`${MONDAY}T18:20:00`));
    weekServer("monday", {}, { today: MONDAY });
    await visit();
    expect(rowsOf().map((r) => seen(r)[0])).toEqual(["Mon", "Tue", "Thu", "Sat"]);
  });

  it("Monday with a change proposal: that one stands, the message is not put in (H10)", async () => {
    monday({}, [changeProposal()]);
    await visit();
    await waitFor(() => expect(document.querySelector(".wk-today-props")).not.toBeNull());
    expect(card()).toBeNull();
  });

  it("an open page: a read by itself (an announcement) puts nothing in; coming back does", async () => {
    const s = weekServer("running");
    await visit();
    s.become("open");
    act(() => announceRefresh(["week"]));
    await settle();
    expect(card()).toBeNull();
    await comeBack();
    await waitFace("open");
  });

  it("the tab was hidden while the job ran: coming back shows the message", async () => {
    const s = weekServer("running");
    await visit();
    expect(card()).toBeNull();
    setHidden(true);
    document.dispatchEvent(new Event("visibilitychange"));
    const read = s.reads();
    s.become("open");
    await settle();
    expect(s.reads()).toBe(read); // a hidden tab reads nothing
    await comeBack();
    expect(face()).toBe("open");
    expect(s.reads()).toBe(read + 2); // both weeks
  });

  it("scrolled down it is not put in; at the next such read at the top it is", async () => {
    const s = weekServer("running");
    await visit();
    s.become("open");
    scrollTo(300);
    await comeBack();
    expect(card()).toBeNull();
    scrollTo(0);
    await comeBack();
    expect(face()).toBe("open");
  });

  it("the refresh button of the top line reads both weeks once its run is over, and puts the message in", async () => {
    const run = (id: number) => ({ enabled: true, disabledReason: null, running: false, lastRun: { id, trigger: "MANUAL", status: "SUCCEEDED", startedAt: "2027-01-10T17:29:00Z", finishedAt: "2027-01-10T17:30:00Z", error: null }, streams: [] });
    let started = false;
    const s = weekServer("running", {
      "POST /api/sync": () => {
        started = true;
        return json({ result: "STARTED" }, 202);
      },
      "GET /api/sync/status": () => json(run(started ? 2 : 1)),
    });
    await visit();
    s.become("open");
    const read = s.reads();
    vi.useFakeTimers({ now: new Date(`${SUNDAY}T18:31:00`) });
    fireEvent.click(document.querySelector(".v4-sync") as HTMLElement);
    await act(async () => void (await vi.advanceTimersByTimeAsync(4000)));
    expect(s.reads()).toBe(read + 2);
    expect(face()).toBe("open");
  });

  it.each([
    ["running", undefined],
    ["open", "taken"],
  ] as const)("the re-read after a check-in puts nothing in, but changes a card that stands (%s)", async (first, after) => {
    const s = weekServer(first, { "PUT /api/checkin/today": json({ date: SUNDAY, energy: 3, updatedAt: "2027-01-10T17:31:00Z" }) });
    await visit();
    s.become(after ?? "open");
    const read = s.reads();
    vi.useFakeTimers({ now: new Date(`${SUNDAY}T18:31:00`) });
    fireEvent.click(screen.getAllByRole("radio")[2]);
    await act(async () => void (await vi.advanceTimersByTimeAsync(6000)));
    expect(s.fetch.calls()).toContain("PUT /api/checkin/today");
    expect(s.reads()).toBe(read + 2);
    expect(face()).toBe(after);
  });

  it("another re-read of the page (its status) leaves the weeks alone", async () => {
    const s = weekServer("running");
    await visit();
    s.become("open");
    const read = s.reads();
    act(() => announceRefresh(["today"]));
    await settle();
    expect(s.reads()).toBe(read);
    expect(card()).toBeNull();
  });
});

describe("one message, not three (H21)", () => {
  it("on a Sunday the page draws no coach note beside it, also one it already holds", async () => {
    const s = weekServer("running", { "GET /api/coach/note": json(noteReady) });
    await visit();
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
    s.become("open");
    await comeBack();
    expect(face()).toBe("open");
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });

  it("on a Monday the coach note stays", async () => {
    monday({ "GET /api/coach/note": json({ ...noteReady, date: MONDAY }) });
    await visit();
    expect(face()).toBe("open");
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
  });

  it("a tap on Monday on Sunday's open page: the card keeps Sunday's place, and Monday's note stands", async () => {
    const s = weekServer("open", { "GET /api/coach/note": () => json(s.state.today === MONDAY ? { ...noteReady, date: MONDAY } : { status: "NONE" }) });
    await visit();
    vi.setSystemTime(new Date(MONDAY_10));
    s.state.today = MONDAY;
    await tap(btn(WK()["draft.accept"]));
    await comeBack();
    expect(face()).toBe("taken");
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
  });

  describe("the evening note comes back when the Sunday message goes to nothing: asked for once", () => {
    const NOTE = "GET /api/coach/note";
    /** The server's rule: no evening note while it serves a message. */
    const withNote = (first: Parameters<typeof weekServer>[0], over: Parameters<typeof weekServer>[1] = {}) => {
      const s = weekServer(first, { [NOTE]: () => json(s.state.week.message ? { status: "NONE" } : noteReady), ...over });
      const asked = () => s.fetch.calls().filter((c) => c === NOTE).length;
      const gone = () => {
        s.state.week = { ...s.state.week, message: null };
      };
      return { s, asked, gone };
    };
    const note = () => screen.queryByTestId("coach-note");
    const run = (id: number) => ({ enabled: true, disabledReason: null, running: false, lastRun: { id, trigger: "MANUAL", status: "SUCCEEDED", startedAt: "2027-01-10T17:29:00Z", finishedAt: "2027-01-10T17:30:00Z", error: null }, streams: [] });
    const syncing = () => {
      let started = false;
      return {
        "POST /api/sync": () => {
          started = true;
          return json({ result: "STARTED" }, 202);
        },
        "GET /api/sync/status": () => json(run(started ? 2 : 1)),
      };
    };
    const refresh = async () => {
      vi.useFakeTimers({ now: new Date(`${SUNDAY}T18:31:00`) });
      fireEvent.click(document.querySelector(".v4-sync") as HTMLElement);
      await act(async () => void (await vi.advanceTimersByTimeAsync(4000)));
    };

    it("the refresh button", async () => {
      const { asked, gone } = withNote("open", syncing());
      await visit();
      expect(note()).toBeNull();
      const before = asked();
      gone();
      await refresh();
      expect(card()).toBeNull();
      expect(note()).toBeInTheDocument();
      expect(asked()).toBe(before + 1);
    });

    it("a line that stays asks nothing", async () => {
      const { asked, gone } = withNote("skipped", syncing());
      await visit();
      const before = asked();
      gone();
      await refresh();
      expect(face()).toBe("skipped");
      expect(asked()).toBe(before);
    });

    it.each([
      ["an answer refused", "open", "POST /api/week/plans/412/accept", () => btn(WK()["draft.accept"])],
      ["an undo refused", "skipped", "POST /api/week/plans/412/reopen", () => btn(W()["week.msg.skipped.undo"])],
    ] as const)("%s, and no message any more", async (_n, first, route, button) => {
      const { asked, gone } = withNote(first, { [route]: () => json({ status: 404, code: "PLAN_NOT_FOUND" }, 404) });
      await visit();
      const before = asked();
      gone();
      await tap(button());
      expect(card()).toBeNull();
      expect(note()).toBeInTheDocument();
      expect(asked()).toBe(before + 1);
    });

    it("coming back to the tab reads the note by itself: no second read", async () => {
      const { asked, gone } = withNote("open");
      await visit();
      const before = asked();
      gone();
      await comeBack();
      expect(card()).toBeNull();
      expect(note()).toBeInTheDocument();
      expect(asked()).toBe(before + 1);
      gone();
      act(() => announceRefresh(["week"])); // a later read, with nothing that goes
      await settle();
      expect(asked()).toBe(before + 1);
    });

    it("after coming back once, a read of its own asks again when the message goes then", async () => {
      const { asked, gone } = withNote("open");
      await visit();
      await comeBack();
      const before = asked();
      gone();
      act(() => announceRefresh(["week"]));
      await settle();
      expect(card()).toBeNull();
      expect(asked()).toBe(before + 1);
    });

    it.each([
      ["the tab comes back", () => comeBack(MONDAY_10)],
      [
        "the page gets the focus",
        async () => {
          vi.setSystemTime(new Date(MONDAY_10));
          act(() => void window.dispatchEvent(new Event("focus")));
          await settle();
        },
      ],
    ])("Monday without a message, %s: one read", async (_n, wake) => {
      const { s, asked, gone } = withNote("open");
      await visit();
      const before = asked();
      gone();
      s.state.today = MONDAY;
      await wake();
      expect(card()).toBeNull();
      expect(asked()).toBe(before + 1);
    });

    it("Monday, a tap that failed and then no message any more: the new day's own read is the only one", async () => {
      const { s, asked, gone } = withNote("open", { "POST /api/week/plans/412/accept": () => new Error("network") });
      await visit();
      const before = asked();
      vi.setSystemTime(new Date(MONDAY_10));
      s.state.today = MONDAY;
      await tap(btn(WK()["draft.accept"]));
      gone();
      act(() => void window.dispatchEvent(new Event("focus")));
      await settle();
      expect(card()).toBeNull();
      expect(asked()).toBe(before + 1);
    });

    it("open over midnight without a message: Sunday's evening note makes place for what Monday has", async () => {
      const s = weekServer("running", { [NOTE]: () => json(s.state.today === MONDAY ? { status: "NONE" } : noteReady) });
      await visit();
      expect(note()).toBeInTheDocument();
      const asked = () => s.fetch.calls().filter((c) => c === NOTE).length;
      const before = asked();
      s.state.today = MONDAY;
      vi.setSystemTime(new Date(MONDAY_10));
      act(() => void window.dispatchEvent(new Event("focus")));
      await settle();
      expect(note()).toBeNull();
      expect(asked()).toBe(before + 1);
    });

    it("Monday's card hid no note, so its end asks nothing", async () => {
      const s = monday({ [NOTE]: json({ ...noteReady, date: MONDAY }) });
      await visit();
      const asked = () => s.fetch.calls().filter((c) => c === NOTE).length;
      const before = asked();
      s.state.week = { ...s.state.week, message: null };
      act(() => announceRefresh(["week"]));
      await settle();
      expect(card()).toBeNull();
      expect(asked()).toBe(before);
    });

    it("leaving the page asks nothing, also with a refused answer still on its way", async () => {
      const { h, route } = held();
      const { asked, gone } = withNote("open", { "POST /api/week/plans/412/accept": route });
      const r = await visit();
      const before = asked();
      await tap(btn(WK()["draft.accept"]));
      gone();
      // the page's own reader goes with the page, so the request itself is listened to
      const heard = vi.fn();
      const off = onRefresh("note", heard);
      r.unmount();
      await h.release(json({ status: 404, code: "PLAN_NOT_FOUND" }, 404));
      off();
      expect(heard).not.toHaveBeenCalled();
      expect(asked()).toBe(before);
    });
  });

  it("the door never leads to the Sunday proposal: not beside the message, not after it, and a draft of the person's own has it", async () => {
    const s = weekServer("open");
    const r = await visit();
    expect(screen.queryByRole("link", { name: /proposal is ready/i })).toBeNull();
    r.unmount();
    s.state.week = { ...weekFixture("open"), message: null }; // help switched off, or after Monday (H26)
    const again = await visit();
    expect(screen.queryByRole("link", { name: /proposal is ready/i })).toBeNull();
    again.unmount();
    s.become("none");
    await visit();
    expect(await screen.findByRole("link", { name: /proposal is ready/i })).toHaveAttribute("href", "/week?week=2027-W02");
  });
});

describe("the wide window (look c)", () => {
  it("Sunday: top right, above the tiles, in the coach note's place", async () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q.includes("min-width"), media: q, addEventListener: () => {}, removeEventListener: () => {}, addListener: () => {}, removeListener: () => {} }));
    weekServer("open");
    await visit();
    const right = document.querySelector(".v5-col-r") as HTMLElement;
    expect(within(right).getByTestId("week-message")).toBe(right.firstElementChild);
  });
});
