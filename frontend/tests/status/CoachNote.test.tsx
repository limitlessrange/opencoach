// ADR 0028 section 3 / ADR 0027: the coach note on Vandaag. READY shows the card; NONE, failures and unknown statuses are
// silent; WRITING reads once more after 6 s and never a third time; re-read on a visible tab and on the `note` token; never
// inserted while the person has scrolled down: kept until the page is back at the top (N9).
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import { CoachNoteCard } from "@/components/status/CoachNoteCard";
import { SWAP_REST_MS } from "@/components/status/NoteFeel";
import { TodayView } from "@/components/status/TodayView";
import { NOTE_REREAD_MS, useCoachNote, type NoteTimer } from "@/components/status/useCoachNote";
import { setActiveLang } from "@/lib/i18n";
import { localTime } from "@/lib/status";
import { announceRefresh } from "@/lib/refresh";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const READY = { status: "READY", date: "2026-11-30", partOfDay: "EVENING", text: "Rustig aan vanavond: je HRV is laag.", writtenAt: "2026-11-30T17:00:00Z" };
const WRITING = { status: "WRITING", date: "2026-11-30", partOfDay: "EVENING" };

/** /api/coach/note answers from the queue (the last answer repeats); the other Vandaag reads get the morning scenario. */
function serve(...notes: (object | Error)[]) {
  let i = 0;
  const fn = vi.fn((path: string) => {
    if (path === "/api/coach/note") {
      const n = notes[Math.min(i++, notes.length - 1)];
      return n instanceof Error ? Promise.reject(n) : Promise.resolve(json(n));
    }
    if (path === "/api/status") return Promise.resolve(json(f.morning));
    if (path === "/api/home") return Promise.resolve(json(f.homeFor(f.morning)));
    return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
  });
  vi.stubGlobal("fetch", fn);
  return Object.assign(fn, { noteReads: () => fn.mock.calls.filter((c) => c[0] === "/api/coach/note").length });
}

/** A timer the test fires by hand. */
function manualTimer() {
  const pending: { fn: () => void; ms: number; cancelled: boolean }[] = [];
  const timer: NoteTimer = (fn, ms) => {
    const t = { fn, ms, cancelled: false };
    pending.push(t);
    return () => {
      t.cancelled = true;
    };
  };
  return { timer, scheduled: () => pending.filter((t) => !t.cancelled), fire: () => pending.filter((t) => !t.cancelled).forEach((t) => ((t.cancelled = true), t.fn())) };
}

function Probe({ timer }: { timer?: NoteTimer }) {
  const note = useCoachNote(timer);
  return note ? <CoachNoteCard {...note} /> : <p data-testid="none">no note</p>;
}

const scrollTo = (y: number) => Object.defineProperty(window, "scrollY", { value: y, configurable: true });
/** The person scrolls: the browser says so. */
const scrolled = (y: number) =>
  act(() => {
    scrollTo(y);
    window.dispatchEvent(new Event("scroll"));
  });
const settle = () => act(async () => void (await new Promise((r) => setTimeout(r, 0))));

beforeEach(() => setActiveLang("nl"));
afterEach(() => {
  vi.unstubAllGlobals();
  scrollTo(0);
});

describe("useCoachNote", () => {
  it("READY shows the card: eyebrow, the full text, and Reageer to the Coach composer", async () => {
    const fetch = serve(READY);
    render(<Probe />);
    const card = await screen.findByTestId("coach-note");
    expect(card).toHaveTextContent(`Van je coach · ${localTime(READY.writtenAt)}: Rustig aan vanavond: je HRV is laag.`);
    expect(screen.getByRole("link", { name: "Reageer" })).toHaveAttribute("href", "/coach?focus=composer");
    expect(fetch.noteReads()).toBe(1);
  });

  it("the eyebrow is the coach glyph, 'Van je coach' and ' · HH:mm' of writtenAt (V5-2 §15.6)", async () => {
    serve(READY);
    render(<Probe />);
    const eyebrow = (await screen.findByTestId("coach-note")).querySelector(".cn-eyebrow") as HTMLElement;
    expect(eyebrow.querySelector("svg")).not.toBeNull();
    expect(eyebrow.textContent?.replace(/\s/g, " ")).toBe(`Van je coach · ${localTime(READY.writtenAt)}`);
    expect(eyebrow.textContent).toMatch(/^Van je coach\s· \d{2}:\d{2}$/);
  });

  it("no time in the eyebrow when the note has no writtenAt", async () => {
    serve({ ...READY, writtenAt: undefined });
    render(<Probe />);
    const eyebrow = (await screen.findByTestId("coach-note")).querySelector(".cn-eyebrow") as HTMLElement;
    expect(eyebrow.textContent).toBe("Van je coach");
  });

  it("NONE shows nothing, silently", async () => {
    serve({ status: "NONE" });
    render(<Probe />);
    await settle();
    expect(screen.queryByTestId("coach-note")).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it.each([
    ["a network failure", new Error("down")],
    ["an unknown status (a newer server)", { status: "ARCHIVED", text: "x" }],
    ["READY without a text", { status: "READY", date: "d", partOfDay: "EVENING", text: "  ", writtenAt: "t" }],
  ])("%s shows nothing, silently", async (_n, answer) => {
    serve(answer);
    render(<Probe />);
    await settle();
    expect(screen.queryByTestId("coach-note")).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("WRITING: no card, one re-read after 6 s, then READY shows the card", async () => {
    const t = manualTimer();
    const fetch = serve(WRITING, READY);
    render(<Probe timer={t.timer} />);
    await settle();
    expect(screen.queryByTestId("coach-note")).toBeNull();
    expect(t.scheduled().map((x) => x.ms)).toEqual([NOTE_REREAD_MS]);
    expect(fetch.noteReads()).toBe(1);
    await act(async () => t.fire());
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
    expect(fetch.noteReads()).toBe(2);
  });

  it("WRITING twice: exactly one re-read, no third read, still no card", async () => {
    const t = manualTimer();
    const fetch = serve(WRITING);
    render(<Probe timer={t.timer} />);
    await settle();
    await act(async () => t.fire());
    await settle();
    expect(fetch.noteReads()).toBe(2);
    expect(t.scheduled()).toHaveLength(0); // the retry did not schedule another
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });

  it("is never inserted while scrolled down; back at the top it shows, without another read (#345)", async () => {
    scrollTo(400);
    const fetch = serve(READY);
    render(<Probe />);
    await waitFor(() => expect(fetch.noteReads()).toBe(1));
    await settle();
    scrolled(200);
    expect(screen.queryByTestId("coach-note")).toBeNull();
    scrolled(0);
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
    expect(fetch.noteReads()).toBe(1);
  });

  it("the newest answer that came while scrolled counts back at the top: another note, or none (#345)", async () => {
    const fetch = serve(READY, { ...READY, text: "Een nieuwere notitie." }, { ...READY, text: "De nieuwste notitie." }, { status: "NONE" });
    render(<Probe />);
    await screen.findByText(READY.text);
    scrollTo(400);
    await act(async () => announceRefresh(["note"]));
    await settle();
    await act(async () => announceRefresh(["note"]));
    await settle();
    expect(screen.getByText(READY.text)).toBeInTheDocument();
    scrolled(0);
    expect(screen.getByText("De nieuwste notitie.")).toBeInTheDocument();
    scrollTo(400);
    await act(async () => announceRefresh(["note"]));
    await settle();
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
    scrolled(0);
    expect(screen.queryByTestId("coach-note")).toBeNull();
    expect(fetch.noteReads()).toBe(4);
  });

  it.each([
    ["WRITING", WRITING],
    ["a failed read", new Error("down")],
  ])("%s after a kept answer is no answer: the kept one shows at the top (#345)", async (_n, later) => {
    const t = manualTimer();
    scrollTo(400);
    serve(READY, later);
    render(<Probe timer={t.timer} />);
    await settle();
    await act(async () => announceRefresh(["note"]));
    await settle();
    scrolled(0);
    expect(screen.getByText(READY.text)).toBeInTheDocument();
  });

  it("a read that lands at the top takes the place of a kept answer (#345)", async () => {
    scrollTo(400);
    serve(READY, { status: "NONE" });
    render(<Probe />);
    await settle();
    scrollTo(0); // at the top before the browser says so
    await act(async () => announceRefresh(["note"]));
    await settle();
    scrolled(0);
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });

  it("re-reads when the tab becomes visible, not while hidden", async () => {
    const fetch = serve({ status: "NONE" }, READY);
    render(<Probe />);
    await settle();
    const state = vi.spyOn(document, "visibilityState", "get");
    state.mockReturnValue("hidden");
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    expect(fetch.noteReads()).toBe(1);
    state.mockReturnValue("visible");
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
    state.mockRestore();
  });

  it("re-reads on the `note` refresh token and ignores other tokens", async () => {
    const fetch = serve({ status: "NONE" }, READY);
    render(<Probe />);
    await settle();
    act(() => announceRefresh(["food"]));
    await settle();
    expect(fetch.noteReads()).toBe(1);
    act(() => announceRefresh(["note"]));
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
    expect(fetch.noteReads()).toBe(2);
  });
});

describe("a page left open over midnight (ADR 0048 R27)", () => {
  const visibility = (v: "visible" | "hidden") => Object.defineProperty(document, "visibilityState", { value: v, configurable: true });
  const tick = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
  beforeEach(() => {
    vi.useFakeTimers({ now: new Date(2026, 10, 30, 23, 59, 0) });
    visibility("visible");
  });
  afterEach(() => {
    vi.useRealTimers();
    visibility("visible");
  });

  it("visible: one read just after midnight, the evening note goes, and nothing more that day", async () => {
    const fetch = serve(READY, { status: "NONE" });
    render(<Probe />);
    await tick(30_000);
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
    expect(fetch.noteReads()).toBe(1);
    await tick(35_000);
    expect(fetch.noteReads()).toBe(2);
    expect(screen.queryByTestId("coach-note")).toBeNull();
    await tick(3 * 3600_000);
    expect(fetch.noteReads()).toBe(2);
  });

  it("scrolled over midnight: Sunday's evening note goes once the page is back at the top (#345)", async () => {
    const fetch = serve(READY, { status: "NONE" });
    render(<Probe />);
    await tick(0);
    scrollTo(400);
    await tick(65_000);
    expect(fetch.noteReads()).toBe(2);
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
    scrolled(0);
    expect(screen.queryByTestId("coach-note")).toBeNull();
    expect(fetch.noteReads()).toBe(2);
  });

  it("an evening note kept while scrolled is not put in on the next day (#345)", async () => {
    scrollTo(400);
    serve(READY, new Error("down"));
    render(<Probe />);
    await tick(0);
    await tick(65_000);
    scrolled(0);
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });

  it("hidden: no read at midnight; one when it shows again, also with the focus that follows", async () => {
    const fetch = serve(READY, { status: "NONE" });
    render(<Probe />);
    await tick(0);
    visibility("hidden");
    await tick(3600_000);
    expect(fetch.noteReads()).toBe(1);
    visibility("visible");
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
      window.dispatchEvent(new Event("focus"));
    });
    await tick(0);
    expect(fetch.noteReads()).toBe(2);
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });

  it("a page that has gone reads nothing at midnight", async () => {
    const fetch = serve(READY);
    const r = render(<Probe />);
    await tick(0);
    r.unmount();
    await tick(3600_000);
    expect(fetch.noteReads()).toBe(1);
  });
});

describe("a note that asks how a workout went (ADR 0027 N8)", () => {
  const ASKS = { ...READY, text: "Hoe ging je duurloop van gisteren?", feelAsk: { activityId: 7101 } };

  /** The note asks; each PUT of the feel gets the next answer. */
  function ask(...answers: Response[]) {
    const puts: { path: string; body: unknown }[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string, init?: RequestInit) => {
        if (init?.method !== "PUT") return Promise.resolve(json(ASKS));
        puts.push({ path, body: JSON.parse(String(init.body)) });
        return Promise.resolve(answers.shift() ?? json({ code: "NOT_MOCKED" }, 404));
      }),
    );
    return puts;
  }

  it("two answers between the text and Reageer; one tap saves the label only and the line gets the focus", async () => {
    const puts = ask(json({ feel: "HARD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
    render(<Probe />);
    const group = await screen.findByRole("group", { name: "Hoe ging het?" });
    const buttons = within(group).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual(["Ging goed", "Zwaar"]);
    expect(screen.getByText(ASKS.text).compareDocumentPosition(group) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(group.compareDocumentPosition(screen.getByRole("link", { name: "Reageer" })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    fireEvent.click(buttons[1]);
    const line = await screen.findByText("Opgeslagen: Zwaar");
    expect(puts).toEqual([{ path: "/api/workouts/7101/feel", body: { feel: "HARD" } }]);
    expect(line).toHaveFocus();
    expect(screen.queryByRole("group")).toBeNull();
    expect(screen.getByRole("link", { name: "Reageer" })).toBeInTheDocument();
  });

  it("an answer given while a newer read waits for the top is not asked again there (#345)", async () => {
    ask(json({ feel: "HARD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
    render(<Probe />);
    await screen.findByRole("group", { name: "Hoe ging het?" });
    scrollTo(400);
    await act(async () => announceRefresh(["note"])); // read before the tap: it still asks
    await settle();
    fireEvent.click(screen.getByRole("button", { name: "Zwaar" }));
    await screen.findByText("Opgeslagen: Zwaar");
    scrolled(0);
    expect(screen.getByText("Opgeslagen: Zwaar")).toBeInTheDocument();
    expect(screen.queryByRole("group")).toBeNull();
  });

  it("a failed save says so and keeps the buttons; the next tap can save", async () => {
    ask(json({ code: "BOOM" }, 500), json({ feel: "GOOD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
    render(<Probe />);
    fireEvent.click(await screen.findByRole("button", { name: "Ging goed" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen.");
    expect(screen.getByRole("button", { name: "Ging goed" })).not.toBeDisabled();
    fireEvent.click(screen.getByRole("button", { name: "Ging goed" }));
    expect(await screen.findByText("Opgeslagen: Ging goed")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("while saving the pressed button keeps the focus and a second tap does nothing", async () => {
    const puts = ask(json({ code: "BOOM" }, 500));
    render(<Probe />);
    const good = await screen.findByRole("button", { name: "Ging goed" });
    good.focus();
    fireEvent.click(good);
    expect(good).toHaveAttribute("aria-disabled", "true");
    expect(good).not.toBeDisabled(); // a disabled button would drop the focus to the top of the page
    fireEvent.click(screen.getByRole("button", { name: "Zwaar" }));
    await screen.findByRole("alert");
    expect(puts).toHaveLength(1);
    expect(good).toHaveFocus();
  });

  it("Wijzig brings the buttons back with the focus on the stored answer; the other answer replaces it", async () => {
    const stored = (feel: string) => json({ feel, note: null, updatedAt: "2026-12-01T09:00:00Z" });
    const puts = ask(stored("HARD"), stored("GOOD"));
    let now = 1000;
    const clock = vi.spyOn(performance, "now").mockImplementation(() => now);
    onTestFinished(() => clock.mockRestore());
    render(<Probe />);
    fireEvent.click(await screen.findByRole("button", { name: "Zwaar" }));
    await screen.findByText("Opgeslagen: Zwaar");
    fireEvent.click(screen.getByRole("button", { name: "Wijzig" })); // the second tap of a double tap on "Zwaar"
    expect(screen.getByText("Opgeslagen: Zwaar")).toBeInTheDocument();
    now += SWAP_REST_MS;
    fireEvent.click(screen.getByRole("button", { name: "Wijzig" }));
    expect(screen.queryByText("Opgeslagen: Zwaar")).toBeNull();
    expect(screen.getByRole("button", { name: "Zwaar" })).toHaveFocus();
    fireEvent.click(screen.getByRole("button", { name: "Zwaar" })); // the second tap of a double tap on "Wijzig"
    expect(puts).toHaveLength(1);
    now += SWAP_REST_MS;
    fireEvent.click(screen.getByRole("button", { name: "Ging goed" }));
    expect(await screen.findByText("Opgeslagen: Ging goed")).toHaveFocus();
    expect(puts.map((p) => p.body)).toEqual([{ feel: "HARD" }, { feel: "GOOD" }]);
  });

  it("the answer stays when the card is built anew (a tablet is turned), and the focus is not taken", async () => {
    ask(json({ feel: "HARD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
    function Turning({ layout }: { layout: string }) {
      const note = useCoachNote();
      return note && <CoachNoteCard key={layout} {...note} />;
    }
    const { rerender } = render(<Turning layout="wide" />);
    fireEvent.click(await screen.findByRole("button", { name: "Zwaar" }));
    await screen.findByText("Opgeslagen: Zwaar");
    rerender(<Turning layout="phone" />);
    expect(screen.getByText("Opgeslagen: Zwaar")).not.toHaveFocus();
    expect(screen.queryByRole("group")).toBeNull();
  });

  it("a later read that still asks brings the buttons back (the answer was deleted elsewhere)", async () => {
    ask(json({ feel: "HARD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
    render(<Probe />);
    fireEvent.click(await screen.findByRole("button", { name: "Zwaar" }));
    await screen.findByText("Opgeslagen: Zwaar");
    act(() => announceRefresh(["note"]));
    expect(await screen.findByRole("group", { name: "Hoe ging het?" })).toBeInTheDocument();
    expect(screen.queryByText("Opgeslagen: Zwaar")).toBeNull();
  });

  it("a read that started before the answer does not undo it", async () => {
    let release: (r: Response) => void = () => undefined;
    const held = new Promise<Response>((resolve) => (release = resolve));
    let reads = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn((_path: string, init?: RequestInit) => {
        if (init?.method === "PUT") return Promise.resolve(json({ feel: "HARD", note: null, updatedAt: "2026-12-01T09:00:00Z" }));
        return ++reads === 1 ? Promise.resolve(json(ASKS)) : held;
      }),
    );
    render(<Probe />);
    const hard = await screen.findByRole("button", { name: "Zwaar" });
    act(() => announceRefresh(["note"]));
    expect(reads).toBe(2);
    fireEvent.click(hard);
    await screen.findByText("Opgeslagen: Zwaar");
    release(json({ ...ASKS, text: "Hoe ging je duurloop?" })); // another text, to see that this read did land
    expect(await screen.findByText("Hoe ging je duurloop?")).toBeInTheDocument();
    expect(screen.getByText("Opgeslagen: Zwaar")).toBeInTheDocument();
    expect(screen.queryByRole("group")).toBeNull();
  });

  it.each([404, 409])("a %s takes the buttons away, without an error, and a later read does not bring them back", async (status) => {
    ask(json({ code: "FEEL_CLOSED" }, status));
    render(<Probe />);
    fireEvent.click(await screen.findByRole("button", { name: "Ging goed" }));
    await waitFor(() => expect(screen.queryByRole("group")).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
    act(() => announceRefresh(["note"]));
    await settle();
    expect(screen.queryByRole("group")).toBeNull();
    expect(screen.getByTestId("coach-note")).toBeInTheDocument();
  });

  it("a note without the field has no buttons", async () => {
    serve(READY);
    render(<Probe />);
    await screen.findByTestId("coach-note");
    expect(screen.queryByRole("group")).toBeNull();
  });
});

describe("Vandaag (TodayView) and the coach note", () => {
  const after = (a: Element, b: Element) => !!(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);

  it("READY, phone: the card sits below the verdict and the Even checken card, above the why card (V5-2 §13.1 row 6)", async () => {
    serve(READY);
    const { container } = render(<TodayView />);
    const card = await screen.findByTestId("coach-note");
    const verdict = await screen.findByRole("heading", { level: 1 });
    expect(after(verdict, card)).toBe(true);
    expect(after(container.querySelector(".v4-check")!, card)).toBe(true);
    expect(after(card, container.querySelector(".v5-why")!)).toBe(true);
    expect(after(card, container.querySelector(".v4-spots-out")!)).toBe(true);
  });

  it("READY, wide: the note is the first block of the right column, level with the hero in the left one", async () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q.includes("min-width"), media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    serve(READY);
    const { container } = render(<TodayView />);
    const card = await screen.findByTestId("coach-note");
    const right = container.querySelector(".v5-col-r") as HTMLElement;
    expect(right.firstElementChild).toBe(card);
    expect(container.querySelector(".v5-col-l")?.firstElementChild).toBe(container.querySelector(".v3-verdict"));
  });

  it("with no note the stack has no gap where it would be: Even checken is followed by the why card", async () => {
    serve({ status: "NONE" });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await settle();
    expect(container.querySelector(".v3-la")?.nextElementSibling).toBe(container.querySelector(".v5-why"));
  });

  it("NONE: no card and Vandaag is otherwise unchanged", async () => {
    serve({ status: "NONE" });
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await settle();
    expect(screen.queryByTestId("coach-note")).toBeNull();
  });
});
