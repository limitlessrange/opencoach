import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DailyDashboard } from "@/components/dashboard/DailyDashboard";
import SettingsPage from "@/app/settings/page";
import type { DashboardDay } from "@/lib/api";
import { dashboardInsufficient, dashboardNoData, dashboardOk } from "../fixtures/dashboard";
import { history, historyDays, isHistory } from "../fixtures/history";

const nav = vi.hoisted(() => ({ date: null as string | null, push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push }),
  useSearchParams: () => new URLSearchParams(nav.date !== null ? `date=${nav.date}` : ""),
  usePathname: () => "/",
}));

vi.mock("next/headers", () => ({ cookies: async () => ({ get: () => ({ value: "en" }) }) }));

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const problem = (status: number) => new Response(JSON.stringify({ code: "X" }), { status });

/**
 * The dashboard reads in order; /api/history (the v2 charts, ADR 0013) is answered on the side and not counted, so the
 * tests keep asserting the dashboard reads only.
 */
function stubFetch(...responses: (Response | Error)[]) {
  const queue = [...responses];
  // The dashboard's own reads, in order; called with the path so tests can assert what was asked.
  const fn = vi.fn<(path: string) => Promise<Response>>(() => {
    const r = queue.shift();
    if (r === undefined) return Promise.reject(new Error("unexpected fetch"));
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  const all = vi.fn((path: string) => (isHistory(path) ? Promise.resolve(json(history(historyDays(path)))) : fn(path)));
  vi.stubGlobal("fetch", all);
  return fn;
}

beforeEach(() => {
  nav.date = null;
  nav.push.mockReset();
});

afterEach(() => {
  vi.useRealTimers();
});

// Only Date is faked, so promises, waitFor and findBy keep running on real timers.
function setClock(iso: string) {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(iso));
}

/**
 * The h1's two forms (C1): the long one and the short one for narrow screens. CSS shows one of them; jsdom loads no
 * CSS, so the tests read each form from its span.
 */
function dayHeading() {
  const h1 = screen.getByRole("heading", { level: 1 });
  return {
    long: h1.querySelector(".dayLong")?.textContent ?? h1.textContent,
    short: h1.querySelector(".dayShort")?.textContent ?? h1.textContent,
  };
}

describe("DailyDashboard", () => {
  it("shows loading, then the dashboard", async () => {
    setClock("2026-11-19T12:00:00");
    // A local timestamp (no zone), so the clock time is the same on every machine.
    stubFetch(json({ ...dashboardOk, lastSyncedAt: "2026-11-19T07:31:02" }));
    render(<DailyDashboard />);
    expect(screen.getByText(/Reading your sleep/)).toBeInTheDocument();
    expect(await screen.findByTestId("readiness-score")).toHaveTextContent("78");
    expect(screen.queryByText(/Reading your sleep/)).not.toBeInTheDocument();
    expect(screen.getByText("Synced 07:31")).toBeInTheDocument();
    expect(dayHeading()).toEqual({ long: "Thursday 19 November", short: "Thu 19 Nov" });
    expect(screen.getByRole("heading", { level: 2, name: "Readiness" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "Your last sleep" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "Today so far" })).toBeInTheDocument();
  });

  it("has a single h1, the day, before and after the data arrives", async () => {
    stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Today");
    await screen.findByTestId("readiness-score");
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.queryByText("Daily dashboard")).not.toBeInTheDocument();
  });

  it("the date heading is a polite live region only once the date is known (no 'Today' announcement on a no-param load)", async () => {
    stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    expect(screen.getByRole("heading", { level: 1 })).not.toHaveAttribute("aria-live");
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("heading", { level: 1 })).toHaveAttribute("aria-live", "polite");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Thursday 19 November");
  });

  it("loading reserves the answer area at its final place, with the C14 text, and nothing else", async () => {
    stubFetch(json(dashboardOk));
    const { container } = render(<DailyDashboard />);
    const answer = container.querySelector("main [data-state]") as HTMLElement;
    expect(answer).toHaveAttribute("data-state", "loading");
    expect(answer).toHaveTextContent("Reading your sleep…");
    // One announcement: the status text itself. aria-busy on its ancestor would make screen readers hold it back.
    expect(answer).not.toHaveAttribute("aria-busy");
    expect(within(answer).getByRole("status")).toHaveTextContent("Reading your sleep…");
    expect(container.querySelector(".mrow, .ui-factors")).toBeNull();
    // The answer is the first thing in the page body, and stays in that place once loaded.
    await screen.findByTestId("readiness-score");
    const loaded = container.querySelector("main [data-state]") as HTMLElement;
    expect(loaded).toHaveAttribute("data-state", "ok");
    expect(container.querySelectorAll('main [data-state="ok"]')).toHaveLength(1);
  });

  it("the sync line is inside the date row: 'Synced 07:31' on today, with the date on another day (C10)", async () => {
    setClock("2026-11-19T12:00:00");
    stubFetch(json({ ...dashboardOk, lastSyncedAt: "2026-11-19T07:31:02" }));
    const { container, unmount } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(container.querySelector("header")).toContainElement(screen.getByText("Synced 07:31"));
    unmount();

    setClock("2026-11-20T09:00:00"); // the viewer's day has moved on, so the sync day is shown
    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18", lastSyncedAt: "2026-11-19T07:31:02" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByText("Synced 19 Nov, 07:31")).toBeInTheDocument();
    expect(screen.queryByText(/Last synced/)).not.toBeInTheDocument();
  });

  it("R3: a sync from an earlier day shows its date even when viewing today; a sync on the viewer's day shows the time only", async () => {
    setClock("2026-11-19T12:00:00");
    stubFetch(json({ ...dashboardOk, lastSyncedAt: "2026-11-18T21:10:00" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByText("Synced 18 Nov, 21:10")).toBeInTheDocument();
  });

  it("R3: viewing a past day, a sync from the viewer's current day still shows the time only", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18", lastSyncedAt: "2026-11-19T07:31:02" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByText("Synced 07:31")).toBeInTheDocument();
  });

  it("R4: the heading carries the year only when it is not the current year (server today when known)", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2025-11-19";
    stubFetch(json({ ...dashboardOk, date: "2025-11-19" }));
    const { unmount } = render(<DailyDashboard />);
    expect(dayHeading()).toEqual({ long: "Wednesday 19 November 2025", short: "Wed 19 Nov 2025" });
    await screen.findByTestId("readiness-score");
    unmount();
    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18" }));
    render(<DailyDashboard />);
    expect(dayHeading()).toEqual({ long: "Wednesday 18 November", short: "Wed 18 Nov" });
    await screen.findByTestId("readiness-score");
  });

  it("R4: the server's today decides the current year over the browser's clock", async () => {
    setClock("2027-01-01T00:30:00"); // the browser is already in 2027, the server is still on 2026-12-31
    const first = stubFetch(json({ ...dashboardOk, date: "2026-12-31" }));
    const { unmount } = render(<DailyDashboard />);
    await waitFor(() => expect(dayHeading()).toEqual({ long: "Thursday 31 December", short: "Thu 31 Dec" }));
    expect(first).toHaveBeenCalled();
    unmount();
  });

  it("C1: the h1 holds the long and the short form, each in its own span, inside the one live region", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    const h1 = screen.getByRole("heading", { level: 1 });
    expect(h1).toHaveAttribute("aria-live", "polite");
    expect(h1.querySelector(".dayLong")).toHaveTextContent(/^Wednesday 18 November$/);
    expect(h1.querySelector(".dayShort")).toHaveTextContent(/^Wed 18 Nov$/);
    expect(h1.children).toHaveLength(2);
  });

  it("C1: 'Today' and 'Unknown date' have one form only", async () => {
    nav.date = "garbage";
    stubFetch(problem(400));
    render(<DailyDashboard />);
    const h1 = screen.getByRole("heading", { level: 1 });
    await waitFor(() => expect(h1).toHaveTextContent(/^Unknown date$/));
    expect(h1.querySelector(".dayLong, .dayShort")).toBeNull();
  });

  it("the heading is the day (C1) and follows the date param", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18" }));
    render(<DailyDashboard />);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Wednesday 18 November");
    await screen.findByTestId("readiness-score");
  });

  it("requests without a date for today and with the date otherwise", async () => {
    const fn = stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(fn.mock.calls[0][0]).toBe("/api/dashboard");

    nav.date = "2026-11-18";
    const fn2 = stubFetch(json({ ...dashboardOk, date: "2026-11-18" }));
    render(<DailyDashboard />);
    await waitFor(() => expect(fn2).toHaveBeenCalled());
    expect(fn2.mock.calls[0][0]).toBe("/api/dashboard?date=2026-11-18");
  });

  it("marks cumulative metrics 'so far today' only on the server's today", async () => {
    setClock("2026-11-21T12:00:00");
    stubFetch(json(dashboardOk)); // no param: server today is 2026-11-19
    const { unmount } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByText("Steps, so far today")).toBeInTheDocument();
    unmount();

    nav.date = "2026-11-18";
    stubFetch(json({ ...dashboardOk, date: "2026-11-18" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.queryByText(/so far today/)).not.toBeInTheDocument();
  });

  it("a deep link to today's date is 'so far today' (browser-date fallback before the server's today is known)", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2026-11-19";
    stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByText("Steps, so far today")).toBeInTheDocument();
  });

  it("previous and next push the neighbouring day", async () => {
    nav.date = "2020-01-05";
    stubFetch(json({ ...dashboardOk, date: "2020-01-05" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    fireEvent.click(screen.getByRole("button", { name: "Previous day" }));
    expect(nav.push).toHaveBeenLastCalledWith("/day?date=2020-01-04");
    fireEvent.click(screen.getByRole("button", { name: "Next day" }));
    expect(nav.push).toHaveBeenLastCalledWith("/day?date=2020-01-06");
    fireEvent.click(screen.getByRole("button", { name: "Today" }));
    expect(nav.push).toHaveBeenLastCalledWith("/day");
  });

  it("no param: the server's today wins over the browser clock", async () => {
    setClock("2026-11-21T12:00:00");
    stubFetch(json(dashboardOk)); // server date 2026-11-19
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("button", { name: "Next day" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Today" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Previous day" }));
    expect(nav.push).toHaveBeenCalledWith("/day?date=2026-11-18");
  });

  it("with a date param and no server today, the browser clock decides", async () => {
    nav.date = "2026-11-20";
    setClock("2026-11-21T12:00:00");
    stubFetch(json({ ...dashboardOk, date: "2026-11-20" }));
    const { unmount } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("button", { name: "Next day" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Today" })).toBeInTheDocument();
    unmount();

    setClock("2026-11-20T12:00:00");
    stubFetch(json({ ...dashboardOk, date: "2026-11-20" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("button", { name: "Next day" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Today" })).not.toBeInTheDocument();
  });

  it("a future date: the backend's 400 shows, Next stays disabled, Go to today replaces Today", async () => {
    nav.date = "2026-11-25";
    setClock("2026-11-21T12:00:00");
    stubFetch(problem(400));
    render(<DailyDashboard />);
    expect(await screen.findByRole("alert")).toHaveTextContent("That date isn't available.");
    expect(screen.getByRole("button", { name: "Next day" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Today" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Go to today" })).toBeInTheDocument();
  });

  it("disables Previous on the earliest date the backend accepts (R12)", async () => {
    nav.date = "2000-01-01";
    stubFetch(json({ ...dashboardOk, date: "2000-01-01" }));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("button", { name: "Previous day" })).toBeDisabled();
  });

  it("?date=foo: the backend's 400 shows, the picker is disabled, Go to today works", async () => {
    nav.date = "foo";
    const fn = stubFetch(problem(400));
    render(<DailyDashboard />);
    expect(await screen.findByRole("alert")).toHaveTextContent("That date isn't available.");
    expect(fn.mock.calls[0][0]).toBe("/api/dashboard?date=foo");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Unknown date"); // R8
    expect(screen.getByRole("button", { name: "Previous day" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Next day" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Today" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Go to today" }));
    expect(nav.push).toHaveBeenCalledWith("/day");
  });

  it("?date= (empty) behaves like no param", async () => {
    nav.date = "";
    const fn = stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(fn.mock.calls[0][0]).toBe("/api/dashboard");
    expect(screen.getByText("Thursday 19 November")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Previous day" })).toBeEnabled();
    fireEvent.click(screen.getByRole("button", { name: "Previous day" }));
    expect(nav.push).toHaveBeenCalledWith("/day?date=2026-11-18");
  });

  it("shows chevrons as the visible labels, with the full accessible names", async () => {
    stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(screen.getByRole("button", { name: "Previous day" })).toHaveTextContent("‹");
    expect(screen.getByRole("button", { name: "Next day" })).toHaveTextContent("›");
    expect(screen.getByRole("button", { name: "Previous day" })).toHaveClass("dayStep");
  });

  it("a new date shows Loading, not the previous date's readiness", async () => {
    const resolvers: Record<string, (r: Response) => void> = {};
    vi.stubGlobal(
      "fetch",
      vi.fn((url: string) => new Promise<Response>((res) => (resolvers[url] = res))),
    );
    nav.date = "2026-11-17";
    const { rerender } = render(<DailyDashboard />);
    await waitFor(() => expect(resolvers["/api/dashboard?date=2026-11-17"]).toBeDefined());
    resolvers["/api/dashboard?date=2026-11-17"](json({ ...dashboardOk, date: "2026-11-17" }));
    expect(await screen.findByTestId("readiness-score")).toBeInTheDocument();

    nav.date = "2026-11-18";
    rerender(<DailyDashboard />);
    expect(screen.getByText(/Reading your sleep/)).toBeInTheDocument();
    expect(screen.queryByTestId("readiness-score")).not.toBeInTheDocument();
  });

  it("Retry shows Loading until the second response", async () => {
    let resolveSecond!: (r: Response) => void;
    const fn = vi
      .fn()
      .mockResolvedValueOnce(problem(500))
      .mockImplementationOnce(() => new Promise<Response>((res) => (resolveSecond = res)));
    vi.stubGlobal("fetch", fn);
    render(<DailyDashboard />);
    await screen.findByRole("alert");
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(screen.getByText(/Reading your sleep/)).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    await act(async () => resolveSecond(json(dashboardOk)));
    expect(await screen.findByTestId("readiness-score")).toBeInTheDocument();
  });

  it("ignores a stale response that arrives after a newer one", async () => {
    const resolvers: Record<string, (r: Response) => void> = {};
    const fn = vi.fn((url: string) => new Promise<Response>((res) => (resolvers[url] = res)));
    vi.stubGlobal("fetch", fn);
    const older: DashboardDay = {
      ...dashboardOk,
      date: "2026-11-17",
      readiness: { ...dashboardOk.readiness, score: 41, band: "TAKE_IT_EASY" },
    };
    const newer: DashboardDay = { ...dashboardOk, date: "2026-11-18" };

    nav.date = "2026-11-17";
    const { rerender } = render(<DailyDashboard />);
    nav.date = "2026-11-18";
    rerender(<DailyDashboard />);
    await waitFor(() => expect(fn).toHaveBeenCalledTimes(2));

    resolvers["/api/dashboard?date=2026-11-18"](json(newer));
    expect(await screen.findByTestId("readiness-score")).toHaveTextContent("78");
    resolvers["/api/dashboard?date=2026-11-17"](json(older));
    await act(async () => {});
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
    expect(screen.getByText("Wednesday 18 November")).toBeInTheDocument();
  });

  it.each([
    ["502", () => problem(502)],
    ["network failure", () => new Error("down")],
  ])("%s: unreachable text, and Retry refetches", async (_name, make) => {
    const fn = stubFetch(make(), json(dashboardOk));
    render(<DailyDashboard />);
    // ADR 0048 §3: the one sentence and its hint, once
    expect((await screen.findByRole("alert")).textContent).toBe("Can't reach the server. Try again in a moment.");
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByTestId("readiness-score")).toBeInTheDocument();
    expect(fn).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("400: invalid date text with Go to today", async () => {
    nav.date = "2099-01-01";
    stubFetch(problem(400));
    render(<DailyDashboard />);
    expect(await screen.findByRole("alert")).toHaveTextContent("That date isn't available.");
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Go to today" }));
    expect(nav.push).toHaveBeenCalledWith("/day");
  });

  it("other errors: generic text", async () => {
    stubFetch(problem(500));
    render(<DailyDashboard />);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Could not load the dashboard. Try again in a moment.",
    );
  });

  it("no sync yet: the notice takes the answer position, with a Settings link, and no sync line", async () => {
    stubFetch(json(dashboardNoData));
    const { container } = render(<DailyDashboard />);
    const notice = await screen.findByText(/No Garmin data yet\. Add your key in/);
    expect(notice.closest("section")).toHaveAttribute("data-state", "unsynced");
    expect(container.querySelector("main [data-state]")).toBe(notice.closest("section"));
    expect(screen.getByRole("link", { name: "Settings" })).toHaveAttribute("href", "/settings#garmin"); // E55: the key card
    expect(screen.queryByText(/Synced/)).not.toBeInTheDocument();
    // Without a score the "No call today" answer would only repeat the problem, so the notice replaces it.
    expect(container.querySelectorAll("main [data-state]")).toHaveLength(1);
    expect(screen.queryByText("No call today.")).not.toBeInTheDocument();
  });

  it("R7: never synced but scored: the notice takes the answer position and the readiness answer shows too", async () => {
    stubFetch(json({ ...dashboardOk, lastSyncedAt: null }));
    const { container } = render(<DailyDashboard />);
    const notice = await screen.findByText(/No Garmin data yet\. Add your key in/);
    expect(container.querySelector("main [data-state]")).toBe(notice.closest("section"));
    expect(notice.closest("section")).toHaveAttribute("data-state", "unsynced");
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
    expect(container.querySelectorAll('main [data-state="unsynced"], main .day-answer')).toHaveLength(2);
  });

  it("a day with no data keeps both group headings, each with one sentence (U10, R21)", async () => {
    stubFetch(json({ ...dashboardNoData, lastSyncedAt: "2026-11-19T07:31:02" }));
    const { container } = render(<DailyDashboard />);
    expect(await screen.findByText("No sleep was recorded.")).toBeInTheDocument();
    expect(screen.getByText("No activity was recorded on this day.")).toBeInTheDocument();
    expect(screen.getByText("No call today.")).toBeInTheDocument();
    expect(screen.getByText("No readiness inputs are available yet.")).toBeInTheDocument();
    expect(container.querySelector(".mrow")).toBeNull();
    expect(screen.getByRole("heading", { level: 2, name: "Your last sleep" })).toBeInTheDocument();
    expect(container.querySelectorAll(".dayEmpty")).toHaveLength(2);
  });

  it("insufficient data: no call, no score, reasons and what each input says", async () => {
    stubFetch(json(dashboardInsufficient));
    render(<DailyDashboard />);
    expect(await screen.findByText(/Only 45% of the inputs are available/)).toBeInTheDocument();
    expect(screen.getByText("No call today.")).toBeInTheDocument();
    expect(screen.queryByTestId("readiness-score")).not.toBeInTheDocument();
    expect(screen.getByText("Learning your normal")).toBeInTheDocument();
    expect(screen.getByText("Not recorded")).toBeInTheDocument();
  });

  it("insufficient data on a past day says 'No call for this day.' (R10)", async () => {
    setClock("2026-11-19T12:00:00");
    nav.date = "2026-11-12";
    stubFetch(json({ ...dashboardInsufficient, date: "2026-11-12" }));
    render(<DailyDashboard />);
    expect(await screen.findByText("No call for this day.")).toBeInTheDocument();
    expect(screen.queryByText("No call today.")).not.toBeInTheDocument();
  });

  it("errors take the answer position, with the Retry button", async () => {
    stubFetch(problem(500));
    const { container } = render(<DailyDashboard />);
    await screen.findByRole("alert");
    expect(container.querySelector("main [data-state]")).toHaveAttribute("data-state", "error");
  });
});

describe("/settings", () => {
  it("renders the status panel under a heading", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string) => {
        if (url.startsWith("/api/sync/status"))
          return json({ enabled: true, disabledReason: null, running: false, lastRun: null, streams: [] });
        if (url.startsWith("/api/garmin/connection")) return json({ state: "NOT_CONNECTED" });
        return json([]);
      }),
    );
    render(await SettingsPage());
    expect(screen.getByRole("heading", { level: 1, name: "Settings" })).toBeInTheDocument();
    // The loaded SyncStatusCard replaces the loading placeholder: "Sync now" only exists on the card.
    await waitFor(() => expect(screen.getByRole("button", { name: "Sync now" })).toBeInTheDocument());
    expect(screen.getByRole("heading", { name: "Garmin connection" })).toBeInTheDocument();
  });
});

describe("DailyDashboard day workouts", () => {
  it("lists the day's workouts under 'That day', after the metric sections, in visual order", async () => {
    stubFetch(json(dashboardOk));
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    const that = screen.getByRole("heading", { level: 2, name: "That day" });
    const night = screen.getByRole("heading", { level: 2, name: "Your last sleep" });
    // v2: That day closes the answer column; on a phone it is the last block (order 7), after the night in detail (5).
    expect(that.closest(".day-o7")).not.toBeNull();
    expect(night.closest(".day-o5")).not.toBeNull();
    expect(within(that.closest("section") as HTMLElement).getByRole("link", { name: /Basketball/ })).toHaveAttribute("href", "/workouts/1234567890");
    expect(screen.queryByRole("heading", { name: "What works for you" })).not.toBeInTheDocument();
  });
});
