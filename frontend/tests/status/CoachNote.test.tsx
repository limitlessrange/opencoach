// ADR 0028 section 3 / ADR 0027: the coach note on Vandaag. READY shows the card; NONE, failures and unknown statuses are
// silent; WRITING reads once more after 6 s and never a third time; re-read on a visible tab and on the `note` token; never
// inserted while the person has scrolled down.
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachNoteCard } from "@/components/status/CoachNoteCard";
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
  return note ? <CoachNoteCard text={note.text} writtenAt={note.writtenAt} /> : <p data-testid="none">no note</p>;
}

const scrollTo = (y: number) => Object.defineProperty(window, "scrollY", { value: y, configurable: true });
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
    expect(eyebrow.textContent).toBe(`Van je coach · ${localTime(READY.writtenAt)}`);
    expect(eyebrow.textContent).toMatch(/^Van je coach · \d{2}:\d{2}$/);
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

  it("is never inserted while scrolled down; the next read at the top shows it", async () => {
    scrollTo(400);
    const fetch = serve(READY);
    render(<Probe />);
    await waitFor(() => expect(fetch.noteReads()).toBe(1));
    await settle();
    expect(screen.queryByTestId("coach-note")).toBeNull();
    scrollTo(0);
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    expect(await screen.findByTestId("coach-note")).toBeInTheDocument();
    expect(fetch.noteReads()).toBe(2);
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
