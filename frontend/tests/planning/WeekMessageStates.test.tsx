// ADR 0051 section 8.3: every cell of the state table of the message about the week has its test here, named "row | column". What a kind or a
// state looks like is in WeekMessageCard.test.tsx; the counter over reads, taps and answers by itself in WeekCounter.test.tsx.
import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { WeekResponse } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { empty, json, problem, type Routes } from "../week/fixtures";
import { MONDAY, SUNDAY, TUESDAY, withPlanning, yesView } from "./harness";
import {
  btn,
  card,
  changeProposal,
  comeBack,
  face,
  failed,
  held,
  inCard,
  line,
  link,
  noBtn,
  notADraft,
  O,
  P,
  plain,
  refusal,
  rest,
  scrollTo,
  setHidden,
  settle,
  stubClock,
  tap,
  text,
  visit,
  W,
  weekFixture,
  weekServer,
  WK,
} from "./weekHarness";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => new URLSearchParams() }));

const ACCEPT = "POST /api/week/plans/412/accept";
const SKIP = "POST /api/week/plans/412/skip";
const REOPEN = "POST /api/week/plans/412/reopen";
const LOOKED = "PUT /api/week/plans/412/looked";
const PLANNING = "PUT /api/functions/planning";
const NEXT = "GET /api/week?week=2027-W02";

const take = () => btn(WK()["draft.accept"]);
const skip = () => btn(W()["week.msg.skip"]);
const undoTaken = () => btn(W()["week.msg.taken.undo"]);
const undoSkipped = () => btn(W()["week.msg.skipped.undo"]);
const stop = () => btn(W()["week.msg.stop"]);
const back = () => btn(W()["week.msg.stopped.undo"]);
const retry = () => btn(O()["fn.retry"]);
/** A click on a link without leaving the page (jsdom does not navigate). */
const follow = async (el: HTMLElement) => {
  let went = false;
  const stopIt = (e: Event) => {
    went = !e.defaultPrevented;
    e.preventDefault();
  };
  window.addEventListener("click", stopIt);
  await act(async () => el.click());
  window.removeEventListener("click", stopIt);
  await settle();
  return went;
};
const noMessage = (w: WeekResponse): WeekResponse => ({ ...w, message: null });
const monday = (first: Parameters<typeof weekServer>[0] = "monday", over: Routes = {}, proposals: ReturnType<typeof changeProposal>[] = []) => {
  vi.setSystemTime(new Date(`${MONDAY}T10:00:00`));
  return weekServer(first, over, { today: MONDAY, proposals });
};
/** Runs a route's failure `times` times, then the server's own answer. */
const failing = (times: number, bad: () => Response | Error, good: () => Response) => {
  let n = 0;
  return () => (n++ < times ? bad() : good());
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

describe('"Neem dit plan"', () => {
  it("OPEN | accepts the plan; the line names the first session; the focus is on the line", async () => {
    const s = weekServer("open");
    await visit();
    await tap(take());
    expect(s.calls()).toEqual([ACCEPT]);
    expect(face()).toBe("taken");
    expect(plain(line()?.textContent)).toContain("Your plan is set. Your first session is tomorrow at 18:00: Hardlopen.");
    expect(document.activeElement).toBe(line());
  });

  it("running | a second tap and 'Not this week' do nothing, both buttons rest; the link works", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    expect(take()).toHaveAttribute("aria-disabled", "true");
    expect(take()).toHaveAttribute("aria-busy", "true");
    expect(skip()).toHaveAttribute("aria-disabled", "true");
    expect(skip()).not.toHaveAttribute("aria-busy");
    await tap(take());
    await tap(skip());
    expect(s.calls()).toEqual([ACCEPT]);
    expect(await follow(link(W()["week.msg.look"]))).toBe(true);
    await h.release(json(s.become("taken")));
    expect(face()).toBe("taken");
  });

  it("failed | tapping it again asks again and the error line goes", async () => {
    const s = weekServer("open", { [ACCEPT]: failing(1, () => problem(500, "INTERNAL_ERROR"), () => json(s.become("taken"))) });
    await visit();
    await tap(take());
    expect(failed()).not.toBeNull();
    await tap(take());
    expect(s.calls()).toEqual([ACCEPT, ACCEPT]);
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
  });
});

describe('"Niet deze week"', () => {
  it("OPEN | skips; the line stands at once with the focus; then both weeks are read", async () => {
    const s = weekServer("open");
    await visit();
    const read = s.reads();
    await tap(skip());
    expect(s.calls()).toEqual([SKIP]);
    expect(face()).toBe("skipped");
    expect(line()?.textContent).toContain(W()["week.msg.skipped"]);
    expect(document.activeElement).toBe(line());
    expect(s.reads()).toBe(read + 2);
  });

  it("running | ignored", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [SKIP]: route });
    await visit();
    await tap(skip());
    await tap(skip());
    await tap(take());
    expect(s.calls()).toEqual([SKIP]);
    s.become("skipped");
    await h.release(empty(204));
    expect(face()).toBe("skipped");
  });

  it("failed | after a failed accept it is its own call", async () => {
    const s = weekServer("open", { [ACCEPT]: () => problem(503, "DOWN") });
    await visit();
    await tap(take());
    await tap(skip());
    expect(s.calls()).toEqual([ACCEPT, SKIP]);
    expect(face()).toBe("skipped");
  });
});

describe('"Bekijk in Week" and "Je week"', () => {
  it("OPEN | opens that week and tells the server that it was looked at; a lost call says nothing", async () => {
    const s = weekServer("open", { [LOOKED]: new Error("network") });
    await visit();
    expect(await follow(link(W()["week.msg.look"]))).toBe(true);
    expect(s.calls()).toEqual([LOOKED]);
    expect(face()).toBe("open");
    expect(failed()).toBeNull();
  });

  it("running | opens the week without `looked`; the call goes on", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [SKIP]: route });
    await visit();
    await tap(skip());
    expect(await follow(link(W()["week.msg.look"]))).toBe(true);
    expect(s.calls()).toEqual([SKIP]);
    s.become("skipped");
    await h.release(empty(204));
    expect(face()).toBe("skipped");
  });

  it("failed | opens the week, the error stays", async () => {
    const s = weekServer("open", { [ACCEPT]: () => problem(500, "INTERNAL_ERROR") });
    await visit();
    await tap(take());
    expect(await follow(link(W()["week.msg.look"]))).toBe(true);
    expect(s.calls()).toEqual([ACCEPT]);
    expect(failed()).not.toBeNull();
  });

  it("TAKEN | 'Your week' opens that week and sends nothing", async () => {
    const s = weekServer("taken");
    await visit();
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week?week=2027-W02");
    expect(await follow(link(W()["week.msg.week"]))).toBe(true);
    expect(s.calls()).toEqual([]);
  });
});

describe('"Toch niet" and "Toch bekijken"', () => {
  it("TAKEN | reopens with the answer it takes back; the card is back with the focus on the button tapped first", async () => {
    const s = weekServer("open");
    await visit();
    await tap(take());
    await tap(undoTaken());
    expect(s.calls()).toEqual([ACCEPT, REOPEN]);
    expect(s.bodies("/api/week/plans/412/reopen")).toEqual([{ answer: "TAKEN" }]);
    expect(face()).toBe("open");
    expect(document.activeElement).toBe(take());
  });

  it("SKIPPED | the same, with SKIPPED, and the focus on 'Not this week'", async () => {
    const s = weekServer("open");
    await visit();
    await tap(skip());
    await tap(undoSkipped());
    expect(s.bodies("/api/week/plans/412/reopen")).toEqual([{ answer: "SKIPPED" }]);
    expect(face()).toBe("open");
    expect(document.activeElement).toBe(skip());
  });

  it("SKIPPED from another device | the first tapped button is unknown: the focus goes to 'Take this plan'", async () => {
    weekServer("skipped");
    await visit();
    await tap(undoSkipped());
    expect(face()).toBe("open");
    expect(document.activeElement).toBe(take());
  });

  it("running | a second tap is ignored", async () => {
    const { h, route } = held();
    const s = weekServer("taken", { [REOPEN]: route });
    await visit();
    await tap(undoTaken());
    expect(undoTaken()).toHaveAttribute("aria-disabled", "true");
    await tap(undoTaken());
    expect(s.calls()).toEqual([REOPEN]);
    await h.release(json(s.become("open")));
    expect(face()).toBe("open");
  });

  it("failed | asks again", async () => {
    const s = weekServer("taken", { [REOPEN]: failing(1, () => new Error("network"), () => json(s.become("open"))) });
    await visit();
    await tap(undoTaken());
    expect(face()).toBe("taken");
    expect(failed()).not.toBeNull();
    await tap(undoTaken());
    expect(s.calls()).toEqual([REOPEN, REOPEN]);
    expect(face()).toBe("open");
  });
});

describe('"Nooit meer sturen" and "Zet terug"', () => {
  it("SKIPPED | switches the help off with its own line, then back to the skipped line; the focus is on the line both times", async () => {
    const s = weekServer("skipped");
    await visit();
    await tap(stop());
    expect(s.bodies("/api/functions/planning")).toEqual([{ on: false }]);
    expect(face()).toBe("stopped");
    expect(line()?.textContent).toContain(W()["week.msg.stopped"]);
    expect(document.activeElement).toBe(line());
    expect(inCard().getAllByRole("button").map((b) => b.textContent)).toEqual([W()["week.msg.stopped.undo"]]);
    await tap(back());
    expect(s.bodies("/api/functions/planning")).toEqual([{ on: false }, { on: true }]);
    expect(face()).toBe("skipped");
    expect(document.activeElement).toBe(line());
    expect(undoSkipped()).toBeInTheDocument();
  });

  it("running | ignored, 'View it after all' too", async () => {
    const { h, route } = held();
    const s = weekServer("skipped", { [PLANNING]: route });
    await visit();
    await tap(stop());
    await tap(stop());
    await tap(undoSkipped());
    expect(s.calls()).toEqual([PLANNING]);
    await h.release(json(withPlanning(yesView(), { on: false })));
    expect(face()).toBe("stopped");
  });

  it("failed | the line stays with 'Try again', which switches it off", async () => {
    let bad = true;
    const s = weekServer("skipped", { [PLANNING]: () => (bad ? problem(500, "INTERNAL_ERROR") : json(withPlanning(yesView(), { on: false }))) });
    await visit();
    await tap(stop());
    expect(face()).toBe("skipped");
    expect(plain(failed()?.textContent)).toBe(`${O()["fn.saveFailed"]} ${O()["fn.retry"]}`);
    bad = false;
    await tap(retry());
    expect(s.bodies("/api/functions/planning")).toEqual([{ on: false }, { on: false }]);
    expect(face()).toBe("stopped");
  });

  it("'Undo' failed | the line 'Help with planning is off.' stays with 'Try again'", async () => {
    let bad = false;
    weekServer("skipped", { [PLANNING]: (body) => (bad ? new Error("network") : json(withPlanning(yesView(), { on: (body as { on: boolean }).on }))) });
    await visit();
    await tap(stop());
    bad = true;
    await tap(back());
    expect(face()).toBe("stopped");
    expect(failed()).not.toBeNull();
    bad = false;
    await tap(retry());
    expect(face()).toBe("skipped");
  });

  it("'Zet terug' after switching away and back: the line and its undo are still there, and it works", async () => {
    weekServer("skipped");
    await visit();
    await tap(stop());
    await comeBack(); // the server has no message now
    expect(face()).toBe("stopped");
    await tap(back());
    expect(face()).toBe("skipped");
  });

  it("SKIPPED | works also when the functions could not be read in this visit: the message shows that this server knows the help", async () => {
    const s = weekServer("skipped", { "GET /api/functions": () => problem(500, "INTERNAL_ERROR") });
    await visit();
    await tap(stop());
    expect(s.calls()).toEqual([PLANNING]);
    expect(face()).toBe("stopped");
    expect(failed()).toBeNull();
  });

  it("the switch in Functies has the same answer: the store holds the newest one", async () => {
    weekServer("skipped");
    await visit();
    await tap(stop());
    const { lastFunctionsView } = await import("@/lib/functions");
    expect(lastFunctionsView()?.planning?.on).toBe(false);
  });
});

describe("answer 200", () => {
  it("running | accept answers with NEXT week on a Sunday: it is stored as that week, the page's own plan row does not change", async () => {
    const taken = weekFixture("taken");
    const [, tuesday] = taken.days;
    const tonight = { ...tuesday, date: SUNDAY, workouts: tuesday.workouts.map((x) => ({ ...x, id: 8001, start: "20:00" })) };
    const own: WeekResponse = { ...noMessage(taken), week: "2027-W01", from: "2027-01-04", to: "2027-01-10", accepted: taken.accepted && { ...taken.accepted, id: 401, sunday: false }, days: [tonight], acceptedToday: tonight.workouts };
    weekServer("open", { "GET /api/week": () => json(own) });
    await visit();
    const planned = () => plain(document.querySelector(".v5-plan")?.textContent);
    const before = planned();
    expect(before).toContain("20:00"); // this week's own session of tonight
    await tap(take());
    expect(face()).toBe("taken");
    expect(planned()).toBe(before);
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week?week=2027-W02");
  });

  it("running | accept with `message: null` in the answer (Tuesday, a page still open): the line with its undo stands", async () => {
    const s = monday("monday", { [ACCEPT]: () => json(noMessage(weekFixture("taken"))) });
    await visit();
    vi.setSystemTime(new Date(`${TUESDAY}T09:00:00`));
    s.state.today = TUESDAY;
    s.state.week = noMessage(weekFixture("monday"));
    await tap(take());
    expect(face()).toBe("taken");
    expect(undoTaken()).toBeInTheDocument();
    expect(plain(line()?.textContent)).toContain("today at 19:30: Basketbal"); // Monday's run is behind it
  });

  it("running | reopen with `message: null` in the answer (help switched off elsewhere): the card is back", async () => {
    weekServer("taken", { [REOPEN]: () => json(noMessage(weekFixture("open"))) });
    await visit();
    await tap(undoTaken());
    expect(face()).toBe("open");
    expect(take()).toBeInTheDocument();
  });

  it("running | 'Take this plan' on Monday after today's session is over names the next one", async () => {
    monday();
    vi.setSystemTime(new Date(`${MONDAY}T19:00:00`));
    await visit();
    await tap(take());
    expect(plain(line()?.textContent)).toContain("Your first session is tomorrow at 19:30: Basketbal.");
  });

  it("running | with no session left: 'Your plan is set.'", async () => {
    const done = weekFixture("taken");
    weekServer("open", { [ACCEPT]: () => json({ ...done, days: done.days.map((d) => ({ ...d, workouts: d.workouts.map((x) => ({ ...x, status: "DONE" })) })) }) });
    await visit();
    await tap(take());
    expect(line()?.querySelector("span:last-child")?.textContent).toBe(W()["week.msg.taken"]);
  });

  it("running | an answer that lands while the person types elsewhere takes no focus", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    const other = screen.getByRole("heading", { level: 1 });
    other.tabIndex = -1;
    other.focus();
    await h.release(json(s.become("taken")));
    expect(face()).toBe("taken");
    expect(document.activeElement).toBe(other);
  });
});

describe("answer 204 (skip)", () => {
  it("running | the line stands while the weeks are still being read, and stays when that read fails", async () => {
    const { h, route } = held();
    let slow = false;
    const s = weekServer("open", { [NEXT]: () => (slow ? route() : json(s.state.week)) });
    await visit();
    slow = true;
    await tap(skip());
    expect(h.asked).toBe(1); // the read is on its way
    expect(face()).toBe("skipped");
    await h.release(new Error("network"));
    expect(face()).toBe("skipped");
    expect(failed()).toBeNull();
    expect(undoSkipped()).toBeInTheDocument();
  });

  it("running | neither week can be read after it: the line stays", async () => {
    const s = weekServer("open");
    await visit();
    s.state.down = "both";
    await tap(skip());
    expect(face()).toBe("skipped");
    expect(failed()).toBeNull();
    expect(undoSkipped()).toBeInTheDocument();
  });
});

describe("network error or 5xx", () => {
  it.each([
    ["5xx", () => problem(502, "BAD_GATEWAY")],
    ["no answer", () => new Error("network")],
  ])("running -> failed (%s) | the card stays as it was, 'Not saved.' + 'Try again' under the buttons; it repeats the same call and the focus goes to its button", async (_n, bad) => {
    const s = weekServer("open", {
      [SKIP]: failing(1, bad, () => {
        s.become("skipped");
        return empty(204);
      }),
    });
    await visit();
    await tap(skip());
    expect(face()).toBe("open");
    expect(text()).toContain("Hardlopen");
    expect(plain(failed()?.textContent)).toBe(`${O()["fn.saveFailed"]} ${O()["fn.retry"]}`);
    expect(failed()).toHaveAttribute("role", "alert");
    await tap(retry());
    expect(s.calls()).toEqual([SKIP, SKIP]);
    expect(face()).toBe("skipped");
  });

  it("'Try again' gives the focus to the control whose call it repeats, while that runs", async () => {
    const { h, route } = held();
    let n = 0;
    const s = weekServer("open", { [SKIP]: () => (n++ === 0 ? problem(500, "INTERNAL_ERROR") : route()) });
    await visit();
    await tap(skip());
    await tap(retry());
    expect(document.activeElement).toBe(skip());
    expect(failed()).toBeNull();
    s.become("skipped");
    await h.release(empty(204));
  });

  it("TAKEN | the line stays, 'Not saved.' under it", async () => {
    weekServer("taken", { [REOPEN]: () => problem(500, "INTERNAL_ERROR") });
    await visit();
    await tap(undoTaken());
    expect(face()).toBe("taken");
    expect(failed()).not.toBeNull();
    expect(undoTaken()).toBeInTheDocument();
  });

  it("SKIPPED | the same", async () => {
    weekServer("skipped", { [REOPEN]: () => new Error("network") });
    await visit();
    await tap(undoSkipped());
    expect(face()).toBe("skipped");
    expect(failed()).not.toBeNull();
  });
});

describe("lost answer (the server did it)", () => {
  it("running, skip | shown as failed; 'Try again' gets 204: the skipped line", async () => {
    let n = 0;
    const s = weekServer("open", {
      [SKIP]: () => {
        s.become("skipped");
        return n++ === 0 ? new Error("the answer was lost") : empty(204);
      },
    });
    await visit();
    await tap(skip());
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
    await tap(retry());
    expect(face()).toBe("skipped");
  });

  it("running, accept | shown as failed; 'Try again' gets 409, the weeks are read and the plan is there; no error line", async () => {
    let n = 0;
    const s = weekServer("open", {
      [ACCEPT]: () => {
        s.become("taken");
        return n++ === 0 ? new Error("the answer was lost") : notADraft();
      },
    });
    await visit();
    await tap(take());
    expect(failed()).not.toBeNull();
    await tap(retry());
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
    expect(document.activeElement).toBe(line());
  });

  it.each([
    ["TAKEN", "taken", undoTaken],
    ["SKIPPED", "skipped", undoSkipped],
  ] as const)("%s | the undo's answer was lost: again gives 200 and the card", async (_n, first, undo) => {
    let n = 0;
    const s = weekServer(first, {
      [REOPEN]: () => {
        const w = s.become("open");
        return n++ === 0 ? new Error("the answer was lost") : json(w);
      },
    });
    await visit();
    await tap(undo());
    expect(face()).toBe(first);
    expect(failed()).not.toBeNull();
    await tap(retry());
    expect(face()).toBe("open");
    expect(failed()).toBeNull();
  });
});

describe("409 NOT_A_DRAFT, 404", () => {
  it("running | taken on one device, 'Not this week' on the other: this one shows that the plan is taken, without an error line", async () => {
    const s = weekServer("open", { [SKIP]: () => notADraft() });
    await visit();
    s.become("taken"); // the other device
    await tap(skip());
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
    expect(document.activeElement).toBe(line());
    await tap(undoTaken());
    expect(face()).toBe("open");
    expect(document.activeElement).toBe(take()); // the tapped button is not the one of this answer
  });

  it("running | an old 'View it after all' after the plan was taken elsewhere: the taken line", async () => {
    const s = weekServer("skipped", { [REOPEN]: () => notADraft() });
    await visit();
    s.become("taken");
    await tap(undoSkipped());
    expect(s.bodies("/api/week/plans/412/reopen")).toEqual([{ answer: "SKIPPED" }]);
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
  });

  it("running | 404 and no message any more: the card goes", async () => {
    const s = weekServer("open", { [ACCEPT]: () => problem(404, "PLAN_NOT_FOUND") });
    await visit();
    s.state.week = noMessage(weekFixture("skipped"));
    await tap(take());
    expect(card()).toBeNull();
  });

  it("running | an undo refused and no message any more (help switched off elsewhere): the line goes too", async () => {
    const s = weekServer("skipped", { [REOPEN]: () => notADraft() });
    await visit();
    s.state.week = noMessage(weekFixture("skipped"));
    await tap(undoSkipped());
    expect(card()).toBeNull();
  });

  it("running | scrolled down it is shown too: the person asked", async () => {
    const s = weekServer("open", { [ACCEPT]: () => notADraft() });
    await visit();
    scrollTo(300);
    s.become("skipped");
    await tap(take());
    expect(face()).toBe("skipped");
  });

  it("running | refused and the weeks cannot be read: nobody knows, so 'Not saved.' with 'Try again', which finds out", async () => {
    let down = false;
    const s = weekServer("open", { [ACCEPT]: () => notADraft(), "GET /api/week": () => (down ? new Error("network") : json({ ...weekFixture("skipped"), week: "2027-W01", from: "2027-01-04", to: "2027-01-10", message: null, days: [] })) });
    await visit();
    s.become("taken");
    down = true;
    await tap(take());
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
    down = false;
    await tap(retry());
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
  });

  it("running | refused on a Sunday and only NEXT week, the one of the message, cannot be read: the same", async () => {
    let down = false;
    const s = weekServer("open", { [SKIP]: () => notADraft(), [NEXT]: () => (down ? problem(503, "DOWN") : json(s.state.week)) });
    await visit();
    s.become("taken");
    down = true;
    await tap(skip());
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
    down = false;
    await tap(retry());
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
  });

  it.each([
    ["TAKEN", "taken", undoTaken, "both"],
    ["TAKEN", "taken", undoTaken, "next"],
    ["SKIPPED", "skipped", undoSkipped, "both"],
    ["SKIPPED", "skipped", undoSkipped, "next"],
  ] as const)("%s | the undo refused and the re-read fails: the line stays with 'Not saved.' and 'Try again' (%s, %s, %s)", async (_n, first, undo, down) => {
    const s = weekServer(first, { [REOPEN]: () => notADraft() });
    await visit();
    s.state.down = down;
    await tap(undo());
    expect(face()).toBe(first);
    expect(plain(failed()?.textContent)).toBe(`${O()["fn.saveFailed"]} ${O()["fn.retry"]}`);
  });

  it("failed | 'Try again' refused and the re-read fails: the error line stays", async () => {
    let n = 0;
    const s = weekServer("open", { [ACCEPT]: () => (n++ === 0 ? new Error("network") : notADraft()) });
    await visit();
    await tap(take());
    s.state.down = "both";
    await tap(retry());
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
  });

  it("running | a read that landed during the call is older than the refusal: when the re-read fails it does not count as the truth", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    await comeBack(); // still OPEN, lands while the call runs
    s.become("skipped"); // the other device
    s.state.down = "both";
    await h.release(notADraft());
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
  });

  it("running | the same for a read sent during the call that lands while the re-read is on its way", async () => {
    const { h, route } = held();
    const old = held();
    const again = held();
    let now: "ok" | "old" | "again" = "ok";
    const own = () => json({ ...noMessage(weekFixture("skipped")), week: "2027-W01", from: "2027-01-04", to: "2027-01-10", days: [] });
    const s = weekServer("open", {
      [ACCEPT]: route,
      "GET /api/week": () => (now === "again" ? again.route() : own()),
      [NEXT]: () => (now === "old" ? old.route() : json(s.state.week)),
    });
    await visit();
    await tap(take());
    now = "old";
    await comeBack();
    now = "again";
    await h.release(notADraft());
    expect(again.h.asked).toBe(1);
    await old.h.release(json(weekFixture("open")));
    await again.h.release(new Error("network"));
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
  });
});

describe("409 PLAN_IN_USE, UNDO_OVER, DRAFT_EXISTS", () => {
  const cases = (["in-use", "undo-over", "draft-exists"] as const).flatMap((r) => [
    ["TAKEN", r, "taken", undoTaken] as const,
    ["SKIPPED", r, "skipped", undoSkipped] as const,
  ]);
  it.each(cases)("%s | %s: the line stays, under it that it is over; the undo link goes, the other links stay", async (_n, name, first, undo) => {
    weekServer(first, { [REOPEN]: () => refusal(name) });
    await visit();
    const label = undo().textContent as string;
    await tap(undo());
    expect(face()).toBe(first);
    expect(inCard().getByText(W()["week.msg.undo.over"])).toHaveAttribute("role", "alert");
    expect(noBtn(label)).toBeNull();
    expect(failed()).toBeNull();
    expect(document.activeElement).toBe(line());
    // "Your week" on the left: the line says that changing can be done there
    expect(link(W()["week.msg.week"])).toHaveAttribute("href", "/week?week=2027-W02");
    const controls = [...(card()?.querySelectorAll(".pl-links > a, .pl-links > button") ?? [])];
    expect(controls).toEqual(first === "taken" ? [link(W()["week.msg.week"])] : [link(W()["week.msg.week"]), stop()]);
  });

  it("SKIPPED | without a refusal there is no way to Week: the week has no plan", async () => {
    weekServer("skipped");
    await visit();
    expect(inCard().queryAllByRole("link")).toHaveLength(0);
  });

  it("SKIPPED | 'Your week' came in the place of the undo link: it opens nothing for 400 ms, then it does", async () => {
    weekServer("skipped", { [REOPEN]: () => refusal("undo-over") });
    await visit();
    await userEvent.setup().click(undoSkipped());
    await settle();
    rest(399);
    expect(await follow(link(W()["week.msg.week"]))).toBe(false);
    rest(1);
    expect(await follow(link(W()["week.msg.week"]))).toBe(true);
  });

  it("SKIPPED, then 'Never send again' and 'Undo' | the line about the undo goes while 'Undo' stands and works, and is back with the skipped line, still without 'View it after all'", async () => {
    weekServer("skipped", { [REOPEN]: () => refusal("undo-over") });
    await visit();
    const label = undoSkipped().textContent as string;
    const over = () => inCard().queryByText(W()["week.msg.undo.over"]);
    await tap(undoSkipped());
    expect(over()).toBeInTheDocument();
    await tap(stop());
    expect(face()).toBe("stopped");
    expect(over()).toBeNull();
    await tap(back());
    expect(face()).toBe("skipped");
    expect(over()).toBeInTheDocument();
    expect(noBtn(label)).toBeNull();
  });
});

describe("a re-read shows another state", () => {
  it("OPEN | taken elsewhere: changes at the top of the page, without the focus", async () => {
    const s = weekServer("open");
    await visit();
    s.become("taken");
    await comeBack();
    expect(face()).toBe("taken");
    expect(document.activeElement).not.toBe(line());
  });

  it("OPEN | scrolled: at the next visit", async () => {
    const s = weekServer("open");
    const r = await visit();
    s.become("taken");
    scrollTo(300);
    await comeBack();
    expect(face()).toBe("open");
    r.unmount();
    scrollTo(0);
    await visit();
    expect(face()).toBe("taken");
  });

  it("running | waits for the running answer, which decides", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    s.become("skipped");
    await comeBack();
    expect(face()).toBe("open");
    expect(take()).toHaveAttribute("aria-busy", "true");
    s.become("taken");
    await h.release(json(weekFixture("taken")));
    expect(face()).toBe("taken");
  });

  it("running, then failed | the read that waited shows the new state", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    s.become("skipped");
    await comeBack();
    await h.release(problem(500, "INTERNAL_ERROR"));
    expect(face()).toBe("skipped");
    expect(failed()).toBeNull();
  });

  it("failed | the new state wins, the error line goes, also scrolled down", async () => {
    const s = weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    expect(failed()).not.toBeNull();
    s.become("skipped");
    scrollTo(300);
    await comeBack();
    expect(face()).toBe("skipped");
    expect(failed()).toBeNull();
  });

  it("failed | the same state again: card and error line stay", async () => {
    weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    await comeBack();
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
  });

  it("TAKEN | taken back elsewhere: the card, at the top; scrolled at the next read there", async () => {
    const s = weekServer("taken");
    await visit();
    s.become("open");
    scrollTo(300);
    await comeBack();
    expect(face()).toBe("taken");
    scrollTo(0);
    await comeBack();
    expect(face()).toBe("open");
  });

  it("SKIPPED | taken elsewhere after it: the taken line", async () => {
    const s = weekServer("skipped");
    await visit();
    s.become("taken");
    await comeBack();
    expect(face()).toBe("taken");
  });
});

describe("a newer state of the server wins from what the person did here", () => {
  it.each([
    ["taken here, thrown away in Week", "open", take, "skipped"],
    ["skipped here, taken elsewhere", "open", skip, "taken"],
    ["taken back here, taken again elsewhere", "taken", undoTaken, "taken"],
    ["help off here, on again elsewhere", "skipped", stop, "skipped"],
  ] as const)("%s: at the top of the page it shows, scrolled down it waits", async (_name, first, button, after) => {
    const s = weekServer(first);
    await visit();
    await tap(button());
    const own = face();
    expect(own).not.toBe(after);
    s.become(after);
    scrollTo(300);
    await comeBack();
    expect(face()).toBe(own);
    scrollTo(0);
    await comeBack();
    expect(face()).toBe(after);
  });

  it.each(["taken", "none"] as const)("away from Vandaag and back: the opening read decides, nothing of the visit before stands (%s)", async (after) => {
    const s = weekServer("open");
    const r = await visit();
    expect(face()).toBe("open");
    r.unmount();
    s.become(after);
    await visit();
    expect(face()).toBe(after === "none" ? undefined : after);
  });
});

describe("a re-read says `message: null`", () => {
  it("OPEN | the card goes at the top; scrolled it stays until the next visit", async () => {
    const s = weekServer("open");
    const r = await visit();
    s.state.week = noMessage(weekFixture("open"));
    scrollTo(300);
    await comeBack();
    expect(face()).toBe("open");
    scrollTo(0);
    await comeBack();
    expect(card()).toBeNull();
    r.unmount();
    await visit();
    expect(card()).toBeNull();
  });

  it("OPEN | a card the person's own undo brought back stays for this visit", async () => {
    const s = weekServer("open");
    const r = await visit();
    await tap(take());
    await tap(undoTaken());
    s.state.week = noMessage(weekFixture("open"));
    await comeBack();
    expect(face()).toBe("open");
    r.unmount();
    await visit();
    expect(card()).toBeNull();
  });

  it("running | waits; the person's own tap decides", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    s.state.week = noMessage(weekFixture("open"));
    await comeBack();
    expect(face()).toBe("open");
    s.state.week = noMessage(weekFixture("taken"));
    await h.release(json(s.state.week));
    expect(face()).toBe("taken");
  });

  it("failed | the card goes with its error line at the top; scrolled both stay", async () => {
    const s = weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    s.state.week = noMessage(weekFixture("open"));
    scrollTo(300);
    await comeBack();
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
    scrollTo(0);
    await comeBack();
    expect(card()).toBeNull();
  });

  it.each(["taken", "skipped"] as const)("%s | the line stays for this visit, gone at the next", async (first) => {
    const s = weekServer(first);
    const r = await visit();
    s.state.week = noMessage(weekFixture(first));
    await comeBack();
    expect(face()).toBe(first);
    r.unmount();
    await visit();
    expect(card()).toBeNull();
  });
});

describe("a change proposal arrives (Monday)", () => {
  it.each(["taken", "skipped"] as const)("%s | the line stays; the proposal comes at the next visit, above and instead of it", async (first) => {
    const proposals: ReturnType<typeof changeProposal>[] = [];
    monday(first, {}, proposals);
    const r = await visit();
    expect(face()).toBe(first);
    proposals.push(changeProposal());
    await comeBack();
    expect(face()).toBe(first);
    expect(document.querySelector(".wk-today-props")).toBeNull();
    r.unmount();
    await visit();
    await waitFor(() => expect(document.querySelector(".wk-today-props")).not.toBeNull());
    expect(card()).toBeNull();
  });
});

describe("a change proposal arrives after 'Take this plan' (Monday)", () => {
  it("TAKEN | the line with its undo stays, and the undo works", async () => {
    const proposals: ReturnType<typeof changeProposal>[] = [];
    const s = monday("monday", {}, proposals);
    await visit();
    await tap(take());
    proposals.push(changeProposal());
    await comeBack();
    expect(face()).toBe("taken");
    expect(document.querySelector(".wk-today-props")).toBeNull();
    proposals.length = 0; // the undo closes the plan's proposals (H25)
    await tap(undoTaken());
    expect(s.calls()).toEqual([ACCEPT, REOPEN]);
    expect(face()).toBe("open");
  });
});

describe("any other read of the weeks (not opening, coming back or refreshing)", () => {
  const read = async () => {
    act(() => announceRefresh(["week"]));
    await settle();
  };
  it.each([
    ["OPEN", "open", "taken"],
    ["TAKEN", "taken", "open"],
    ["SKIPPED", "skipped", "taken"],
  ] as const)("%s | changes the card that stands", async (_n, first, after) => {
    const s = weekServer(first);
    await visit();
    s.become(after);
    await read();
    expect(face()).toBe(after);
  });

  it("running | waits for the answer", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    s.become("skipped");
    await read();
    expect(face()).toBe("open");
    await h.release(new Error("network"));
    expect(face()).toBe("skipped");
  });

  it("failed | changes it, and the error line goes", async () => {
    const s = weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    s.become("skipped");
    await read();
    expect(face()).toBe("skipped");
    expect(failed()).toBeNull();
  });
});

describe("a re-read fails", () => {
  // "next": this week answers, the message's own week does not; that says nothing about the message
  const DOWN = ["both", "next"] as const;
  it.each((["open", "taken", "skipped"] as const).flatMap((first) => DOWN.map((down) => [first, down] as const)))("%s | stays (%s)", async (first, down) => {
    const s = weekServer(first);
    await visit();
    s.state.down = down;
    await comeBack();
    expect(face()).toBe(first);
    expect(failed()).toBeNull();
  });

  it.each(DOWN)("SKIPPED, after 'Never send again' | the line 'Help with planning is off.' stays (%s)", async (down) => {
    const s = weekServer("skipped");
    await visit();
    await tap(stop());
    s.state.down = down;
    await comeBack();
    expect(face()).toBe("stopped");
  });

  it("OPEN on a Monday | the week after it does not matter: this week alone shows that the plan was taken elsewhere", async () => {
    const s = monday("monday", { "GET /api/week?week=2027-W03": () => new Error("network") });
    await visit();
    expect(face()).toBe("open");
    s.become("taken");
    await comeBack();
    expect(face()).toBe("taken");
  });

  it("no card yet | a week that could not be read puts nothing in, also when the page still holds an older one with a message", async () => {
    scrollTo(600);
    const s = weekServer("open");
    await visit(); // scrolled: read, but not put in
    expect(card()).toBeNull();
    scrollTo(0);
    s.state.down = "next";
    await comeBack();
    expect(card()).toBeNull();
    s.state.down = "none";
    await comeBack();
    expect(face()).toBe("open");
  });

  it.each(DOWN)("running | the call goes on (%s)", async (down) => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    s.state.down = down;
    await comeBack();
    expect(take()).toHaveAttribute("aria-busy", "true");
    await h.release(json(weekFixture("taken")));
    expect(face()).toBe("taken");
  });

  it.each(DOWN)("failed | card and error line stay (%s)", async (down) => {
    const s = weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    s.state.down = down;
    await comeBack();
    expect(face()).toBe("open");
    expect(failed()).not.toBeNull();
  });
});

describe("midnight Sunday -> Monday", () => {
  const MON = `${MONDAY}T07:30:00`;
  it("OPEN | the next visit has it in Monday's place, also on a page that was never left and is scrolled down", async () => {
    const s = weekServer("open");
    await visit();
    const checkin = () => screen.getByRole("heading", { name: /How do you feel|How are you feeling/ });
    expect((card() as HTMLElement).compareDocumentPosition(checkin()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    s.state.today = MONDAY;
    s.become("monday");
    scrollTo(300);
    await comeBack(MON);
    expect(face()).toBe("open");
    expect((card() as HTMLElement).compareDocumentPosition(checkin()) & Node.DOCUMENT_POSITION_PRECEDING).toBeTruthy();
  });

  it("a tap on Monday on Sunday's open page: the card keeps its place for this visit, also when another device changes the state after it", async () => {
    const s = weekServer("open");
    await visit();
    const checkin = () => screen.getByRole("heading", { name: /How do you feel|How are you feeling/ });
    const above = () => ((card() as HTMLElement).compareDocumentPosition(checkin()) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;
    s.state.today = MONDAY;
    vi.setSystemTime(new Date(MON));
    await tap(take());
    expect(above()).toBe(true);
    s.become("monday"); // taken back on the phone
    await comeBack();
    expect(face()).toBe("open");
    expect(above()).toBe(true);
  });

  it("failed | the error of yesterday goes with yesterday's card", async () => {
    const s = weekServer("open", { [ACCEPT]: () => new Error("network") });
    await visit();
    await tap(take());
    s.state.today = MONDAY;
    s.become("monday");
    await comeBack(MON);
    expect(face()).toBe("open");
    expect(failed()).toBeNull();
  });

  it.each([
    ["skip", SKIP, skip, "skipped"],
    ["accept", ACCEPT, take, "taken"],
  ] as const)("running over midnight, %s | after the answer of yesterday's tap the first read of the day decides", async (_n, call, button, after) => {
    const { h, route } = held();
    const s = weekServer("open", { [call]: route });
    await visit();
    await tap(button());
    s.state.today = MONDAY;
    s.become(after);
    s.state.week = noMessage(s.state.week); // Monday: the answer of yesterday is not shown again
    await comeBack(MON);
    expect(button()).toHaveAttribute("aria-busy", "true");
    await h.release(after === "taken" ? json(s.state.week) : empty(204));
    await waitFor(() => expect(card()).toBeNull());
  });

  it.each(["taken", "skipped"] as const)("%s | gone at the next visit", async (first) => {
    const s = weekServer(first);
    await visit();
    s.state.today = MONDAY;
    s.state.week = noMessage(weekFixture(first));
    scrollTo(300);
    await comeBack(MON);
    expect(card()).toBeNull();
  });

  it.each([
    ["taken", undoTaken],
    ["skipped", undoSkipped],
  ] as const)("%s | the undo on a page still open: it is over", async (first, undo) => {
    const s = weekServer(first, { [REOPEN]: () => refusal("undo-over") });
    await visit();
    s.state.today = MONDAY;
    s.state.week = noMessage(weekFixture(first));
    vi.setSystemTime(new Date(`${MONDAY}T00:00:30`)); // no read yet
    await tap(undo());
    expect(face()).toBe(first);
    expect(inCard().getByText(W()["week.msg.undo.over"])).toBeInTheDocument();
  });

  it("a page in front over midnight reads the weeks again by itself, and that answer starts the visit", async () => {
    vi.useFakeTimers({ now: new Date(`${SUNDAY}T23:59:30`) });
    const s = weekServer("taken");
    render(<TodayView />);
    await act(async () => void (await vi.advanceTimersByTimeAsync(100)));
    expect(face()).toBe("taken");
    s.state.today = MONDAY;
    s.state.week = noMessage(weekFixture("taken"));
    scrollTo(300);
    await act(async () => void (await vi.advanceTimersByTimeAsync(60_000)));
    expect(card()).toBeNull();
  });
});

describe("midnight Monday -> Tuesday", () => {
  const TUE = `${TUESDAY}T07:30:00`;
  it("OPEN | gone at the next visit, also scrolled down", async () => {
    const s = monday();
    await visit();
    s.state.today = TUESDAY;
    s.state.week = noMessage(weekFixture("monday"));
    scrollTo(300);
    await comeBack(TUE);
    expect(card()).toBeNull();
  });

  it("OPEN | a tap on the open page still works, and keeps its result when the day's first read lands after it", async () => {
    const s = monday("monday", {
      [ACCEPT]: () => {
        s.state.week = noMessage(weekFixture("taken"));
        return json(s.state.week);
      },
    });
    await visit();
    s.state.today = TUESDAY;
    s.state.week = noMessage(weekFixture("monday"));
    vi.setSystemTime(new Date(TUE));
    await tap(take());
    expect(face()).toBe("taken");
    await comeBack();
    expect(face()).toBe("taken");
    expect(undoTaken()).toBeInTheDocument();
  });

  it.each([
    ["taken", undoTaken],
    ["skipped", undoSkipped],
  ] as const)("%s | the undo link: it is over", async (first, undo) => {
    const s = monday(first, { [REOPEN]: () => refusal("undo-over") });
    await visit();
    s.state.today = TUESDAY;
    s.state.week = noMessage(weekFixture(first));
    vi.setSystemTime(new Date(TUE));
    await tap(undo());
    expect(inCard().getByText(W()["week.msg.undo.over"])).toBeInTheDocument();
    expect(noBtn(first === "taken" ? W()["week.msg.taken.undo"] : W()["week.msg.skipped.undo"])).toBeNull();
  });
});

describe("PAUSE: 'Weer sturen'", () => {
  const pausedHelp = () => withPlanning(yesView(), { paused: true, nextOn: "2027-01-17" });
  const resumed = (nextOn: string) => json(withPlanning(yesView(), { paused: false, nextOn }));

  it("saves the yes again; the line says next Sunday, also when the next read has no message", async () => {
    const s = weekServer("pause", {
      [PLANNING]: () => {
        s.state.week = noMessage(weekFixture("pause"));
        return resumed("2027-01-17");
      },
    });
    s.state.help = pausedHelp();
    await visit();
    await tap(btn(W()["planning.resume"]));
    expect(s.bodies("/api/functions/planning")).toEqual([{ on: true }]);
    expect(face()).toBe("resumed");
    expect(line()?.textContent).toContain(W()["planning.resumed"]);
    expect(document.activeElement).toBe(line());
    expect(inCard().queryAllByRole("button")).toHaveLength(0);
    await comeBack();
    expect(face()).toBe("resumed");
  });

  it("before 18:00 on the day itself: this evening", async () => {
    vi.setSystemTime(new Date(`${SUNDAY}T12:00:00`));
    weekServer("pause", { [PLANNING]: () => resumed(SUNDAY) });
    await visit();
    await tap(btn(W()["planning.resume"]));
    expect(plain(line()?.textContent)).toContain(P()["planning.done.on.tonight"]);
  });

  it("failed: the pause line stays with 'Not saved.' and 'Try again'", async () => {
    let bad = true;
    weekServer("pause", { [PLANNING]: () => (bad ? problem(500, "INTERNAL_ERROR") : resumed("2027-01-17")) });
    await visit();
    await tap(btn(W()["planning.resume"]));
    expect(inCard().getByText(W()["week.msg.pause.coach"])).toBeInTheDocument();
    expect(failed()).not.toBeNull();
    bad = false;
    await tap(retry());
    expect(face()).toBe("resumed");
  });
});

describe("a demo server refuses the planning answer (403 DEMO_READ_ONLY)", () => {
  const refused = () => json({ code: "DEMO_READ_ONLY" }, 403);
  const demoLine = () => {
    expect(failed()?.textContent).toBe(dictionaries.en.auth.demo.readOnly);
    expect(failed()).toHaveAttribute("role", "alert");
    expect(noBtn(O()["fn.retry"])).toBeNull();
  };

  it.each([
    ["SKIPPED | 'Never send again'", "skipped", stop],
    ["PAUSE | 'Send again'", "pause", () => btn(W()["planning.resume"])],
  ] as const)("%s: the demo line without 'Try again'; the card stays and its button can be tapped again", async (_n, first, button) => {
    const s = weekServer(first, { [PLANNING]: refused });
    await visit();
    const stood = face();
    await tap(button());
    demoLine();
    expect(face()).toBe(stood);
    expect(document.activeElement).toBe(button());
    expect(button()).not.toHaveAttribute("aria-disabled");
    await tap(button());
    expect(s.calls()).toEqual([PLANNING, PLANNING]);
    demoLine();
  });

  it("after 'Never send again' | 'Undo': the same under 'Help with planning is off.'", async () => {
    let demo = false;
    weekServer("skipped", { [PLANNING]: () => (demo ? refused() : json(withPlanning(yesView(), { on: false }))) });
    await visit();
    await tap(stop());
    demo = true; // the server was started again as a demo
    await tap(back());
    demoLine();
    expect(face()).toBe("stopped");
    expect(back()).not.toHaveAttribute("aria-disabled");
  });

  it("a later failure of another kind has 'Try again' again", async () => {
    let demo = true;
    weekServer("skipped", { [PLANNING]: () => (demo ? refused() : problem(500, "INTERNAL_ERROR")) });
    await visit();
    await tap(stop());
    demoLine();
    demo = false;
    await tap(stop());
    expect(plain(failed()?.textContent)).toBe(`${O()["fn.saveFailed"]} ${O()["fn.retry"]}`);
  });
});

describe("the 400 ms rest of controls that came in place of others (look M9)", () => {
  it("a double tap on 'Not this week' does not reach 'View it after all'", async () => {
    const s = weekServer("open");
    await visit();
    const u = userEvent.setup();
    await u.click(skip());
    await settle();
    await u.click(undoSkipped());
    await settle();
    expect(s.calls()).toEqual([SKIP]);
    rest();
    await tap(undoSkipped());
    expect(s.calls()).toEqual([SKIP, REOPEN]);
  });

  it("a double tap on 'Never send again' does not reach 'Undo', and one on 'Undo' does not reach the links that come back", async () => {
    const s = weekServer("skipped");
    await visit();
    const u = userEvent.setup();
    await u.click(stop());
    await settle();
    await u.click(back());
    await settle();
    expect(s.bodies("/api/functions/planning")).toEqual([{ on: false }]);
    rest();
    await u.click(back());
    await settle();
    await u.click(undoSkipped());
    await u.click(stop());
    await settle();
    expect(s.calls()).toEqual([PLANNING, PLANNING]);
  });

  it("the link that came in place opens nothing for 400 ms, then it does", async () => {
    weekServer("open");
    await visit();
    await userEvent.setup().click(take());
    await settle();
    expect(await follow(link(W()["week.msg.week"]))).toBe(false);
    rest(399);
    expect(await follow(link(W()["week.msg.week"]))).toBe(false);
    rest(1);
    expect(await follow(link(W()["week.msg.week"]))).toBe(true);
  });

  it("buttons that come back after an undo rest too", async () => {
    const s = weekServer("taken");
    await visit();
    const u = userEvent.setup();
    await u.click(undoTaken());
    await settle();
    await u.click(take());
    await settle();
    expect(s.calls()).toEqual([REOPEN]);
    rest();
    await tap(take());
    expect(s.calls()).toEqual([REOPEN, ACCEPT]);
  });
});

describe("the focus brings the line into view", () => {
  const scrolled = vi.fn();
  beforeEach(() => {
    scrolled.mockClear();
    Element.prototype.scrollIntoView = scrolled;
  });
  afterEach(() => {
    delete (Element.prototype as Partial<Element>).scrollIntoView;
  });

  it("the line is shorter than the card it replaces: it comes into view with the focus", async () => {
    weekServer("open");
    await visit();
    await tap(take());
    expect(scrolled.mock.contexts).toEqual([line()]);
  });

  it("while the person works elsewhere nothing scrolls", async () => {
    const { h, route } = held();
    const s = weekServer("open", { [ACCEPT]: route });
    await visit();
    await tap(take());
    const other = screen.getByRole("heading", { level: 1 });
    other.tabIndex = -1;
    other.focus();
    await h.release(json(s.become("taken")));
    expect(face()).toBe("taken");
    expect(scrolled).not.toHaveBeenCalled();
  });
});

describe("the focus is given once", () => {
  it("the window becomes wide after an answer: the line is drawn anew in the other place and takes no focus again", async () => {
    let matches = false;
    const turns = new Set<() => void>();
    vi.stubGlobal("matchMedia", (media: string) => ({
      get matches() {
        return matches && media.includes("min-width");
      },
      media,
      addEventListener: (_: string, f: () => void) => turns.add(f),
      removeEventListener: (_: string, f: () => void) => turns.delete(f),
      addListener: () => {},
      removeListener: () => {},
    }));
    try {
      weekServer("open");
      await visit();
      await tap(take());
      const before = line();
      expect(before).toHaveFocus();
      before?.blur();
      matches = true;
      await act(async () => turns.forEach((f) => f()));
      await settle();
      expect(line()).not.toBeNull();
      expect(line()).not.toBe(before);
      expect(line()).not.toHaveFocus();
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

describe("older answers: a read counts by the moment it was sent", () => {
  /** Next week's answers wait while `slow.on`, each with what the server knew when it was asked. */
  const slowWeeks = () => {
    const slow = { on: false, answers: [] as (() => Promise<void>)[] };
    const route = (truth: () => WeekResponse) => () => {
      const then = json(truth());
      if (!slow.on) return then;
      return new Promise<Response>((done) =>
        slow.answers.push(async () => {
          await act(async () => done(then));
          await settle();
        }),
      );
    };
    return { slow, route };
  };

  it("sent before the tap: it does not land while the call runs, and is asked again", async () => {
    const { slow, route } = slowWeeks();
    const { h, route: accept } = held();
    const s = weekServer("open", { [ACCEPT]: accept, [NEXT]: route(() => s.state.week) });
    await visit();
    slow.on = true;
    await comeBack();
    await tap(take());
    slow.on = false;
    const read = s.reads();
    await slow.answers[0]();
    expect(s.reads()).toBe(read + 2);
    await h.release(json(s.become("taken")));
    expect(face()).toBe("taken");
  });

  it("sent before the 204 of a skip, landing after it: the skipped line stays", async () => {
    const { slow, route } = slowWeeks();
    const { h, route: skipping } = held();
    const s = weekServer("open", { [SKIP]: skipping, [NEXT]: route(() => s.state.week) });
    await visit();
    await tap(skip());
    slow.on = true;
    await comeBack(); // the server still says OPEN
    s.become("skipped");
    await h.release(empty(204));
    expect(face()).toBe("skipped");
    await slow.answers[0]();
    expect(face()).toBe("skipped");
  });

  it("sent before the answer of 'Never send again', landing after it: 'Help with planning is off.' stays", async () => {
    const { slow, route } = slowWeeks();
    const { h, route: saving } = held();
    const s = weekServer("skipped", { [PLANNING]: saving, [NEXT]: route(() => s.state.week) });
    await visit();
    await tap(stop());
    slow.on = true;
    await comeBack(); // the server still says SKIPPED
    slow.on = false;
    s.state.week = noMessage(s.state.week);
    await h.release(json(withPlanning(yesView(), { on: false })));
    expect(face()).toBe("stopped");
    await slow.answers[0]();
    expect(face()).toBe("stopped");
  });
});

describe("leaving the page while a call runs", () => {
  it("the first read on return shows the state; still OPEN, a second tap ends in the true state", async () => {
    const { h, route } = held();
    let n = 0;
    const s = weekServer("open", { [ACCEPT]: () => (n++ === 0 ? route() : notADraft()) });
    const r = await visit();
    await tap(take());
    r.unmount();
    const read = s.reads();
    await h.release(json(weekFixture("taken")));
    expect(s.reads()).toBe(read); // a page that has gone reads nothing
    cleanup();
    await visit(); // the server is not done yet: still OPEN
    expect(face()).toBe("open");
    s.become("taken");
    await tap(take());
    expect(face()).toBe("taken");
    expect(failed()).toBeNull();
  });
});
