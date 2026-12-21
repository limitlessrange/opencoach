import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { JournalView } from "@/components/journal/JournalView";
import type { Home, Journal } from "@/lib/api";
import { home } from "../fixtures/home";
import { emptyDay, entry, journalEmpty, journalFull } from "../fixtures/journal";

const nav = vi.hoisted(() => ({ day: null as string | null, from: null as string | null }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  useSearchParams: () => {
    const p = new URLSearchParams();
    if (nav.day) p.set("day", nav.day);
    if (nav.from) p.set("from", nav.from);
    return p;
  },
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const TODAY = "2026-11-22";
const YESTERDAY = "2026-11-21";

/** A tiny in-memory backend: PUT/DELETE change the Journal and answer with it; GET /api/home serves it too. */
function backend(start: Journal = journalEmpty, fail: (method: string, path: string) => Response | Error | null = () => null) {
  let journal = start;
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    const failed = fail(method, path);
    if (failed) return failed instanceof Error ? Promise.reject(failed) : Promise.resolve(failed);
    if (path === "/api/home") return Promise.resolve(json({ ...home, journal } satisfies Home));
    const m = /^\/api\/journal\/(today|yesterday)\/([A-Z_]+)$/.exec(path);
    if (m) {
      const [, day, item] = m;
      const d = day === "today" ? journal.today : journal.yesterday;
      const rest = d.entries.filter((e) => e.item !== item);
      const next =
        method === "DELETE"
          ? rest
          : [...rest, entry(item as never, d.date, { time: (JSON.parse(init?.body as string) as { time: string | null }).time, parts: (JSON.parse(init?.body as string) as { parts: string[] }).parts })];
      journal = { ...journal, [day]: { ...d, entries: next } };
      return Promise.resolve(json(journal));
    }
    return Promise.resolve(json({}, 404));
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const writes = (fn: ReturnType<typeof backend>) =>
  fn.mock.calls.filter(([, i]) => i?.method === "PUT" || i?.method === "DELETE").map(([p, i]) => [i?.method, p, i?.body ? JSON.parse(i.body as string) : undefined]);

beforeEach(() => {
  nav.day = null;
  nav.from = null;
});
afterEach(() => vi.unstubAllGlobals());

const chip = (name: string) => screen.getByRole("button", { name });
/** The sheet's own live line (the moment card and the frequency skeleton have their own status). */
const sheetStatus = () => document.querySelector(".jr-top [role=status]") as HTMLElement;
const ready = () => screen.findByRole("group", { name: "Day" }).then(() => undefined);

describe("Journal sheet", () => {
  it("shows the three groups as toggle chips, nothing pressed when empty, no Save button", async () => {
    backend();
    render(<JournalView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1, name: "Journal" })).toBeInTheDocument();
    for (const g of ["Recovery care", "Lifestyle", "Stress and mood"]) expect(screen.getByRole("region", { name: g })).toBeInTheDocument();
    expect(within(screen.getByRole("region", { name: "Recovery care" })).getAllByRole("button")).toHaveLength(6);
    expect(within(screen.getByRole("region", { name: "Lifestyle" })).getAllByRole("button")).toHaveLength(4);
    expect(within(screen.getByRole("region", { name: "Stress and mood" })).getAllByRole("button")).toHaveLength(3);
    expect(screen.getAllByRole("button").every((b) => b.getAttribute("aria-pressed") === "false")).toBe(true);
    expect(screen.queryByRole("button", { name: /save/i })).toBeNull();
  });

  it("is the root of the Journal tab (v2 §2): no back link, the Journal / Body chips, Settings in the corner, no Done", async () => {
    backend();
    render(<JournalView />);
    await ready();
    expect(screen.queryByRole("link", { name: /‹/ })).toBeNull();
    // the chips' group is one plain word, not "A | B" (ADR 0028 item 10)
    const scope = screen.getByRole("group", { name: "Journal" });
    expect(within(scope).getByRole("link", { name: "Journal" })).toHaveAttribute("aria-current", "page");
    expect(within(scope).getByRole("link", { name: "Body" })).toHaveAttribute("href", "/body");
    expect(screen.getByRole("link", { name: "Settings" })).toHaveAttribute("href", "/settings");
    // a Verloop segment root has no foot button; it belongs to the way in from the check-in
    expect(screen.queryByRole("link", { name: "Done" })).toBeNull();
  });

  it("Done to Today appears only when the person arrived from the check-in (?from=check-in)", async () => {
    nav.from = "check-in";
    backend();
    render(<JournalView />);
    await ready();
    expect(screen.getByRole("link", { name: "Done" })).toHaveAttribute("href", "/");
  });

  it("rows show the check circle and when it was logged; the Body row links to /body with the count", async () => {
    backend(journalFull);
    const { container } = render(<JournalView />);
    await ready();
    const pressed = container.querySelectorAll('.jr-row[aria-pressed="true"]');
    expect(pressed.length).toBeGreaterThan(0);
    pressed.forEach((row) => expect(row.querySelector(".ui-check[data-on] svg")).not.toBeNull());
    expect(screen.getByRole("link", { name: /spots? marked|Nothing marked/ })).toHaveAttribute("href", "/body");
  });

  it("a tap writes at once (PUT), shows pressed and says so in the live status", async () => {
    const fn = backend();
    render(<JournalView />);
    await ready();
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(chip("Sauna")).toHaveAttribute("aria-pressed", "true"));
    expect(writes(fn)).toEqual([["PUT", "/api/journal/today/SAUNA", { time: null, parts: [] }]]);
    expect(sheetStatus()).toHaveTextContent("Logged Sauna for today.");
  });

  it("a second tap removes it (DELETE) and the chip is not pressed again", async () => {
    const fn = backend(journalFull);
    render(<JournalView />);
    await waitFor(() => expect(chip("Sauna")).toHaveAttribute("aria-pressed", "true"));
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(chip("Sauna")).toHaveAttribute("aria-pressed", "false"));
    expect(writes(fn)).toEqual([["DELETE", "/api/journal/today/SAUNA", undefined]]);
    expect(sheetStatus()).toHaveTextContent("Removed Sauna from today.");
  });

  it("keeps keyboard focus on the chip after a tap", async () => {
    backend();
    render(<JournalView />);
    await ready();
    chip("Alcohol").focus();
    fireEvent.click(chip("Alcohol"));
    await waitFor(() => expect(chip("Alcohol")).toHaveAttribute("aria-pressed", "true"));
    expect(chip("Alcohol")).toHaveFocus();
  });

  it("the day toggle switches to yesterday and writes there; ?day=yesterday preselects it", async () => {
    const fn = backend(journalFull);
    render(<JournalView />);
    await ready();
    fireEvent.click(screen.getByRole("radio", { name: "Yesterday" }));
    expect(chip("Sports massage")).toHaveAttribute("aria-pressed", "true");
    expect(chip("Sauna")).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(chip("Travel"));
    await waitFor(() => expect(chip("Travel")).toHaveAttribute("aria-pressed", "true"));
    expect(writes(fn)).toEqual([["PUT", "/api/journal/yesterday/TRAVEL", { time: null, parts: [] }]]);
    expect(sheetStatus()).toHaveTextContent("Logged Travel for yesterday.");
  });

  it("?day=yesterday opens on Yesterday", async () => {
    nav.day = "yesterday";
    backend(journalFull);
    render(<JournalView />);
    await ready();
    expect(screen.getByRole("radio", { name: "Yesterday" })).toBeChecked();
    expect(chip("Alcohol")).toHaveAttribute("aria-pressed", "true");
  });

  it("a body-part item reveals time and Where?; other items do not", async () => {
    backend();
    render(<JournalView />);
    await ready();
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(chip("Sauna")).toHaveAttribute("aria-pressed", "true"));
    expect(screen.queryByText("Where? (optional)")).toBeNull();
    fireEvent.click(chip("Sports massage"));
    const detail = await screen.findByRole("group", { name: "Sports massage, details" });
    expect(within(detail).getByLabelText("Time (optional)")).toHaveAttribute("type", "time");
    expect(within(detail).getByRole("button", { name: /Where\? \(optional\)/ })).toHaveAttribute("aria-expanded", "false");
  });

  it("changing the time re-PUTs the entry with its parts", async () => {
    const fn = backend({ ...journalEmpty, today: { date: TODAY, entries: [entry("PHYSIO", TODAY, { parts: ["lower-back"] })] } });
    render(<JournalView />);
    const detail = await screen.findByRole("group", { name: "Physio, details" });
    fireEvent.change(within(detail).getByLabelText("Time (optional)"), { target: { value: "07:30" } });
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", "/api/journal/today/PHYSIO", { time: "07:30", parts: ["lower-back"] }]]));
    await waitFor(() => expect(sheetStatus()).toHaveTextContent("Updated Physio."));
    expect(within(detail).getByLabelText("Time (optional)")).toHaveValue("07:30");
    fireEvent.change(within(detail).getByLabelText("Time (optional)"), { target: { value: "" } });
    await waitFor(() => expect(writes(fn)[1]).toEqual(["PUT", "/api/journal/today/PHYSIO", { time: null, parts: ["lower-back"] }]));
  });

  it("picking and removing a part on the body map re-PUTs with the parts and the time", async () => {
    const fn = backend({ ...journalEmpty, today: { date: TODAY, entries: [entry("SPORTS_MASSAGE", TODAY, { time: "15:10" })] } });
    const { container } = render(<JournalView />);
    const detail = await screen.findByRole("group", { name: "Sports massage, details" });
    expect(within(detail).getByRole("button", { name: /Where\?/ })).toHaveTextContent("Whole body");
    fireEvent.click(within(detail).getByRole("button", { name: /Where\?/ }));
    expect(within(detail).getByRole("button", { name: /Where\?/ })).toHaveAttribute("aria-expanded", "true");
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]') as HTMLElement);
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", "/api/journal/today/SPORTS_MASSAGE", { time: "15:10", parts: ["lower-back"] }]]));
    await waitFor(() => expect(within(detail).getByRole("button", { name: /Where\?/ })).toHaveTextContent("Lower back"));
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]') as HTMLElement);
    await waitFor(() => expect(writes(fn)[1]).toEqual(["PUT", "/api/journal/today/SPORTS_MASSAGE", { time: "15:10", parts: [] }]));
  });

  it("a 500 says so, keeps the chip as it was and nothing else changes", async () => {
    backend(journalEmpty, (m) => (m === "PUT" ? json({}, 500) : null));
    render(<JournalView />);
    await ready();
    fireEvent.click(chip("Sauna"));
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not save sauna. Your change was not saved. Tap again to retry.");
    expect(chip("Sauna")).toHaveAttribute("aria-pressed", "false");
  });

  it("an unreachable backend is told apart", async () => {
    backend(journalEmpty, (m) => (m === "PUT" ? new TypeError("fetch failed") : null));
    render(<JournalView />);
    await ready();
    fireEvent.click(chip("Sauna"));
    expect(await screen.findByRole("alert")).toHaveTextContent("Cannot reach the backend right now. Your change was not saved. Tap again to retry.");
  });

  it("a chip tap while its write is pending is shown as saving, not dropped silently; Done waits too", async () => {
    let release: (r: Response) => void = () => {};
    const slow = vi.fn((path: string, init?: RequestInit) =>
      init?.method === "PUT" ? new Promise<Response>((res) => (release = res)) : Promise.resolve(json({ ...home, journal: journalEmpty })),
    );
    vi.stubGlobal("fetch", slow);
    nav.from = "check-in";
    render(<JournalView />);
    await ready();
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(sheetStatus()).toHaveTextContent("Saving…"));
    expect(chip("Sauna")).toHaveAttribute("aria-disabled", "true");
    expect(screen.getByRole("link", { name: "Done" })).toHaveAttribute("aria-disabled", "true");
    expect(fireEvent.click(screen.getByRole("link", { name: "Done" }))).toBe(false); // navigation prevented
    fireEvent.click(chip("Sauna"));
    expect(slow.mock.calls.filter(([, i]) => i?.method === "PUT")).toHaveLength(1);
    release(json({ ...journalEmpty, today: { date: TODAY, entries: [entry("SAUNA", TODAY)] } }));
    await waitFor(() => expect(chip("Sauna")).not.toHaveAttribute("aria-disabled"));
    expect(screen.getByRole("link", { name: "Done" })).not.toHaveAttribute("aria-disabled");
    expect(sheetStatus()).toHaveTextContent("Logged Sauna for today.");
  });

  it("a write answered with a new today says a new day has started and re-reads", async () => {
    const fn = backend(journalEmpty);
    fn.mockImplementation((path: string, init?: RequestInit) =>
      Promise.resolve(
        init?.method === "PUT"
          ? json({ today: { date: "2026-11-23", entries: [] }, yesterday: { date: TODAY, entries: [] }, moments: [] })
          : json({ ...home, journal: journalEmpty }),
      ),
    );
    render(<JournalView />);
    await ready();
    const reads = () => fn.mock.calls.filter(([p]) => p === "/api/home").length;
    const before = reads();
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(sheetStatus()).toHaveTextContent("A new day has started; showing it."));
    await waitFor(() => expect(reads()).toBeGreaterThan(before));
  });

  it("re-reads quietly when the tab becomes visible again", async () => {
    const fn = backend();
    render(<JournalView />);
    await ready();
    const before = fn.mock.calls.filter(([p]) => p === "/api/home").length;
    document.dispatchEvent(new Event("visibilitychange"));
    await waitFor(() => expect(fn.mock.calls.filter(([p]) => p === "/api/home").length).toBe(before + 1));
  });

  it("Where? points aria-controls at the map only while it is open", async () => {
    backend({ ...journalEmpty, today: { date: TODAY, entries: [entry("PHYSIO", TODAY)] } });
    render(<JournalView />);
    const detail = await screen.findByRole("group", { name: "Physio, details" });
    const btn = within(detail).getByRole("button", { name: /Where\?/ });
    expect(btn).not.toHaveAttribute("aria-controls");
    fireEvent.click(btn);
    expect(document.getElementById(btn.getAttribute("aria-controls") as string)).not.toBeNull();
  });

  it("a failed time change keeps the typed time and says so", async () => {
    backend({ ...journalEmpty, today: { date: TODAY, entries: [entry("PHYSIO", TODAY)] } }, (m) => (m === "PUT" ? json({}, 500) : null));
    render(<JournalView />);
    const detail = await screen.findByRole("group", { name: "Physio, details" });
    fireEvent.change(within(detail).getByLabelText("Time (optional)"), { target: { value: "09:15" } });
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not save physio");
    expect(within(detail).getByLabelText("Time (optional)")).toHaveValue("09:15");
  });

  it("a 400 INVALID_JOURNAL_ENTRY is shown plainly", async () => {
    backend({ ...journalEmpty, today: { date: TODAY, entries: [entry("PHYSIO", TODAY)] } }, (m) => (m === "PUT" ? json({ code: "INVALID_JOURNAL_ENTRY" }, 400) : null));
    render(<JournalView />);
    const detail = await screen.findByRole("group", { name: "Physio, details" });
    fireEvent.change(within(detail).getByLabelText("Time (optional)"), { target: { value: "09:15" } });
    expect(await screen.findByRole("alert")).toHaveTextContent("Physio was not accepted: check the time and the parts.");
  });

  it("removing an entry that is already gone (404) re-reads instead of failing", async () => {
    const fn = backend(journalFull, (m) => (m === "DELETE" ? json({ code: "NO_JOURNAL_ENTRY" }, 404) : null));
    render(<JournalView />);
    await waitFor(() => expect(chip("Sauna")).toHaveAttribute("aria-pressed", "true"));
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(sheetStatus()).toHaveTextContent("already removed"));
    expect(screen.queryByRole("alert")).toBeNull();
    await waitFor(() => expect(fn.mock.calls.filter(([p]) => p === "/api/home").length).toBeGreaterThan(1));
  });

  it("re-reads Today quietly after a write", async () => {
    const fn = backend();
    render(<JournalView />);
    await ready();
    const before = fn.mock.calls.filter(([p]) => p === "/api/home").length;
    fireEvent.click(chip("Sauna"));
    await waitFor(() => expect(fn.mock.calls.filter(([p]) => p === "/api/home").length).toBe(before + 1));
  });

  it("shows an error with Retry when Today cannot be read", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.reject(new TypeError("down"))));
    render(<JournalView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Cannot reach the backend right now.");
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
  });

  it("uses yesterday's date for the empty-state of the other day", async () => {
    backend({ today: emptyDay(TODAY), yesterday: { date: YESTERDAY, entries: [entry("ILL", YESTERDAY)] }, moments: [] });
    render(<JournalView />);
    await ready();
    fireEvent.click(screen.getByRole("radio", { name: "Yesterday" }));
    expect(chip("Ill or getting ill")).toHaveAttribute("aria-pressed", "true");
  });
});
