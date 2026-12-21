import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { JournalPrompts } from "@/components/journal/JournalPrompts";
import type { Journal } from "@/lib/api";
import { journalEmpty, momentNap, momentRelaxed, momentStress } from "../fixtures/journal";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }) }));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => vi.unstubAllGlobals());

const after: Journal = { ...journalEmpty, today: { date: "2026-11-22", entries: [] }, moments: [momentStress] };
function stub(res: () => Response | Error) {
  const fn = vi.fn(() => {
    const r = res();
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const calls = (fn: ReturnType<typeof stub>) => (fn.mock.calls as unknown as [string, RequestInit?][]).map(([p, i]) => [i?.method, p, i?.body ? JSON.parse(i.body as string) : undefined]);
const setup = (moments = [momentRelaxed, momentStress]) => {
  const onJournal = vi.fn(() => Promise.resolve(true));
  render(<JournalPrompts moments={moments} onJournal={onJournal} />);
  return onJournal;
};
const row = (name: RegExp) => screen.getByRole("button", { name });
const openRelaxed = () => fireEvent.click(row(/Very relaxed 15:10–16:00/));

describe("moment question", () => {
  it("shows only the newest open moment as a collapsed row with its facts and no options", () => {
    setup();
    const r = row(/Very relaxed 15:10–16:00/);
    expect(r).toHaveAttribute("aria-expanded", "false");
    expect(r).toHaveTextContent("+12 Body Battery, heart rate 12 bpm below your usual");
    expect(r).toHaveTextContent("What was it?");
    expect(screen.queryByRole("button", { name: "Sauna" })).toBeNull();
    expect(screen.queryByText(/A stressful moment/)).toBeNull();
    expect(screen.queryByRole("link", { name: /Yesterday/ })).toBeNull();
  });

  it("opening the row shows the label options, Nap and Something else and moves focus in; Escape gives it back", () => {
    setup();
    openRelaxed();
    const group = screen.getByRole("group", { name: /Very relaxed 15:10–16:00 \(\+12 Body Battery\)\. Heart rate 12 bpm below your usual for that time\. What was it\?/ });
    expect(within(group).getAllByRole("button").map((b) => b.textContent)).toEqual(["Sports massage", "Sauna", "Stretching or mobility", "Physio", "Foam rolling", "Cold shower or ice bath", "Nap", "Something else"]);
    expect(within(group).getByRole("button", { name: "Sports massage" })).toHaveFocus();
    expect(row(/Very relaxed/)).toHaveAttribute("aria-expanded", "true");
    fireEvent.keyDown(group, { key: "Escape" });
    expect(screen.queryByRole("group")).toBeNull();
    expect(row(/Very relaxed/)).toHaveFocus();
  });

  it("one tap on a label writes the entry, hands the Journal on and moves focus to the status line", async () => {
    const fn = stub(() => json(after));
    const onJournal = setup();
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Sauna" }));
    await waitFor(() => expect(onJournal).toHaveBeenCalledWith(after));
    expect(calls(fn)).toEqual([["PUT", "/api/journal/moments/RECOVERY-1763737800/label", { item: "SAUNA", parts: [] }]]);
    expect(screen.getByRole("status")).toHaveTextContent("Logged Sauna");
    await waitFor(() => expect(screen.getByRole("status")).toHaveFocus());
  });

  it("Nap and Something else are dismissals with their reason", async () => {
    const fn = stub(() => json(after));
    setup();
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Nap" }));
    await waitFor(() => expect(fn).toHaveBeenCalledTimes(1));
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Something else" }));
    await waitFor(() => expect(fn).toHaveBeenCalledTimes(2));
    expect(calls(fn)).toEqual([
      ["PUT", "/api/journal/moments/RECOVERY-1763737800/dismiss", { reason: "NAP" }],
      ["PUT", "/api/journal/moments/RECOVERY-1763737800/dismiss", { reason: "OTHER" }],
    ]);
  });

  it("STRESSFUL: its own row, options and no Nap", () => {
    setup([momentStress]);
    const r = row(/A stressful moment at 09:30/);
    expect(r).toHaveTextContent("−6 Body Battery");
    fireEvent.click(r);
    const group = screen.getByRole("group", { name: /A stressful moment at 09:30 \(−6 Body Battery\)\. What was it\?/ });
    expect(within(group).getAllByRole("button").map((b) => b.textContent)).toEqual(["Stressful day", "Travel", "Ill or getting ill", "Caffeine after 14:00", "Something else"]);
  });

  it("an already handled moment (404 NO_MOMENT) is dropped quietly and the journal is re-read", async () => {
    stub(() => json({ code: "NO_MOMENT" }, 404));
    const onJournal = setup();
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Sauna" }));
    await waitFor(() => expect(onJournal).toHaveBeenCalledWith(null));
    expect(screen.queryByRole("alert")).toBeNull();
    await waitFor(() => expect(screen.getByRole("status")).toHaveFocus());
  });

  it("a failed write says so, keeps the options open and the focus on the button", async () => {
    stub(() => json({}, 500));
    const onJournal = setup();
    openRelaxed();
    const button = screen.getByRole("button", { name: "Sauna" });
    button.focus();
    fireEvent.click(button);
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not save that.");
    expect(onJournal).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "Sauna" })).toHaveFocus();
  });

  it("an unreachable backend is told apart", async () => {
    stub(() => new TypeError("fetch failed"));
    setup();
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Something else" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Cannot reach the backend right now.");
  });

  it("Today: one moment at a time, no 'Show all' (the next takes its place once answered)", () => {
    setup([momentRelaxed, momentStress, momentNap]);
    expect(screen.getAllByRole("listitem")).toHaveLength(1);
    expect(screen.queryByRole("button", { name: /Show all/ })).toBeNull();
  });

  it("no moments: nothing at all", () => {
    const { container } = render(<JournalPrompts moments={[]} onJournal={() => Promise.resolve(true)} />);
    expect(container).toBeEmptyDOMElement();
  });
});

describe("moment wording details", () => {
  it("a moment of an earlier day than today says Yesterday, in the row and the question", () => {
    const onJournal = vi.fn(() => Promise.resolve(true));
    render(<JournalPrompts moments={[momentRelaxed]} onJournal={onJournal} today="2026-11-22" />);
    const r = row(/Yesterday: very relaxed 15:10–16:00/);
    fireEvent.click(r);
    expect(screen.getByRole("group", { name: /^Yesterday: very relaxed 15:10–16:00 \(\+12/ })).toBeInTheDocument();
  });

  it("the Add-where hint is only said for body-part items", async () => {
    stub(() => json(after));
    setup();
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Sauna" }));
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("Logged Sauna."));
    expect(screen.getByRole("status")).not.toHaveTextContent("Add where");
    openRelaxed();
    fireEvent.click(screen.getByRole("button", { name: "Physio" }));
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("Logged Physio. Add where in the journal if you like."));
  });

  it("aria-controls only points at the options while they are open", () => {
    setup();
    expect(row(/Very relaxed/)).not.toHaveAttribute("aria-controls");
    openRelaxed();
    const id = row(/Very relaxed/).getAttribute("aria-controls");
    expect(id).toBeTruthy();
    expect(document.getElementById(id as string)).not.toBeNull();
  });
});
