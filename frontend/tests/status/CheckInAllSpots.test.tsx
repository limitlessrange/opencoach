// BL-264 (design v5 §13.5 "All sore spots in one tap"): the all-spots row of Vandaag's check-in card. The rules (which word, which line, who is
// "all") have their own table tests in tests/allSpotsRow.test.ts; here the card: a tap answers all through the day's queue, what the row shows
// follows the spots, no jump, Spoken, and the scroll when it opens. Reads mocked, the PUTs answered by the test in the order they arrive.
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { TodayView } from "@/components/status/TodayView";
import type { Home, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const NB = new RegExp(String.fromCharCode(0xa0), "g");
const plain = (s: string | null | undefined) => (s ?? "").replace(NB, " ");

beforeEach(openToday);
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.useRealTimers();
  localStorage.clear();
  delete document.documentElement.dataset.display;
});

const CALF = "gastrocnemius-right";
const KNEE = "knee-left";
const SHOULDER = "front-deltoid-right";

/** The card on a day with `s` served; every follow-up PUT waits until the test settles it, in the order they ARRIVE. */
function serveSlow(s: Status = f.threeSpots, home: Home = f.homeFor(s)) {
  const sent: { path: string; answer: string }[] = [];
  const waiting: ((r: Response) => void)[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === "PUT") {
        sent.push({ path, answer: (JSON.parse(String(init.body)) as { answer: string }).answer });
        return new Promise<Response>((res) => waiting.push(res));
      }
      return Promise.resolve(path === "/api/status" ? json(s) : path === "/api/home" ? json(home) : json({ code: "NOT_MOCKED" }, 404));
    }),
  );
  return {
    sent,
    parts: () => sent.map((x) => x.path.split("/")[4]),
    ok: (i: number) => act(async () => waiting[i](json({ date: f.DATE, part: "x", answer: sent[i].answer }))),
    fail: (i: number) => act(async () => waiting[i](json({}, 500))),
    refuse: (i: number) => act(async () => waiting[i](json({ code: "NO_FOLLOW_UP" }, 409))),
  };
}

const ready = async () => {
  await screen.findByRole("heading", { level: 1 });
};
const open = async (name = "Nog 3 zere plekken") => {
  setActiveLang("nl");
  render(<TodayView />);
  await ready();
  await userEvent.click(screen.getByRole("button", { name }));
};
const rowEl = () => document.querySelector("[data-all]") as HTMLElement;
const rowGroup = () => screen.getByRole("radiogroup", { name: "Alle plekken sinds gisteren" });
const rowWord = (w: string) => within(rowGroup()).getByRole("radio", { name: w });
const rowLine = () => rowEl().querySelector(".v5-all-now") as HTMLElement;
const spot = (part: string) => document.querySelector(`[data-q="${part}"]`) as HTMLElement;
const spotWord = (part: string, w: string) => within(spot(part)).getByRole("radio", { name: w });
const spotLine = (part: string) => spot(part).querySelector(".v4-saved") as HTMLElement;
const checked = (el: HTMLElement) => el.getAttribute("aria-checked") === "true";

describe("the all-spots row: when it shows", () => {
  it("three due spots: not before the link, there once the spots are open, between the status line and the first spot, for the whole visit", async () => {
    serveSlow();
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    expect(document.querySelector("[data-all]")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Nog 3 zere plekken" }));
    expect(rowEl()).not.toBeNull();
    expect(rowEl().previousElementSibling).toBe(document.querySelector(".v5-feel-foot"));
    expect(rowEl().nextElementSibling).toBe(spot(CALF));
    expect(rowEl().querySelector(".v5-all-t")).toHaveTextContent("Alle plekken sinds gisteren");
    expect(within(rowGroup()).getAllByRole("radio").map((r) => r.textContent)).toEqual(["Beter", "Zelfde", "Slechter", "Weg"]); // the order of the spots' tracks
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
  });

  it("two due spots: no row", async () => {
    serveSlow(f.morning);
    await open("Nog 2 zere plekken");
    expect(document.querySelector("[data-all]")).toBeNull();
    expect(screen.getAllByRole("radiogroup")).toHaveLength(3); // energy + 2 spots
  });

  it("under Wijzig on an answered day with three spots: no row", async () => {
    const answered: Status = {
      ...f.threeSpots,
      verdict: {
        ...f.threeSpots.verdict,
        checkin: { done: true, energy: 3, spotAnswers: [{ part: CALF, answer: "SAME" }, { part: KNEE, answer: "SAME" }, { part: SHOULDER, answer: "SAME" }] },
      },
    };
    serveSlow(answered);
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    await userEvent.click(await screen.findByRole("button", { name: "Wijzig" }));
    expect(screen.getAllByRole("radiogroup").length).toBeGreaterThanOrEqual(4); // the spots are asked again
    expect(document.querySelector("[data-all]")).toBeNull();
  });
});

describe("the all-spots row: a tap answers all, through the day's queue", () => {
  it("a tap on Zelfde selects it at once in the row and on every spot (also one that was on another word); the line waits for every answer", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(spotWord(KNEE, "Slechter"));
    await server.ok(0);
    await userEvent.click(rowWord("Zelfde"));
    expect(checked(rowWord("Zelfde"))).toBe(true);
    for (const p of [CALF, KNEE, SHOULDER]) expect(checked(spotWord(p, "Zelfde"))).toBe(true);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    await waitFor(() => expect(server.sent).toHaveLength(4)); // the knee's Slechter, then three Zelfde (the knee's waited its turn: its own request was done)
    expect(server.sent.slice(1).map((x) => x.answer)).toEqual(["SAME", "SAME", "SAME"]);
    expect(server.parts().slice(1).sort()).toEqual([CALF, KNEE, SHOULDER].sort());
    await server.ok(1);
    await server.ok(2);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    await server.ok(3);
    expect(plain(rowLine().textContent)).toBe("Alle 3 opgeslagen");
    expect(checked(rowWord("Zelfde"))).toBe(true);
    for (const p of [CALF, KNEE, SHOULDER]) expect(spotLine(p)).toHaveTextContent("Opgeslagen");
    expect(rowEl()).not.toBeNull(); // the row stays when everything is answered
  });

  it("a word is selected in the row only when every spot shows it: one spot changed by itself, the row selects nothing", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Beter"));
    for (const i of [0, 1, 2]) await server.ok(i);
    expect(checked(rowWord("Beter"))).toBe(true);
    await userEvent.click(spotWord(CALF, "Slechter"));
    expect(within(rowGroup()).getAllByRole("radio").every((r) => !checked(r))).toBe(true);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    // the other two spots changed nothing, and the spot answered by itself sent one request only
    expect(server.sent.map((x) => x.answer)).toEqual(["BETTER", "BETTER", "BETTER", "WORSE"]);
  });

  it("three spots answered one by one with the same word: the row selects it and says 'Alle 3 opgeslagen'", async () => {
    const server = serveSlow();
    await open();
    for (const p of [CALF, KNEE, SHOULDER]) await userEvent.click(spotWord(p, "Weg"));
    for (const i of [0, 1, 2]) await server.ok(i);
    expect(checked(rowWord("Weg"))).toBe(true);
    expect(plain(rowLine().textContent)).toBe("Alle 3 opgeslagen");
  });

  it("the stored line has the drawn tick before it (aria-hidden), the other lines have none; the line is still read as 'Alle 3 opgeslagen'", async () => {
    const server = serveSlow();
    await open();
    const tick = () => rowEl().querySelectorAll("svg.v4-tick");
    await userEvent.click(rowWord("Zelfde"));
    expect(tick()).toHaveLength(1); // the hidden room of the stored line keeps its tick; the live line (still "Eén tik") has none
    expect(rowLine().querySelector("svg")).toBeNull();
    for (const i of [0, 1, 2]) await server.ok(i);
    expect(rowLine().getAttribute("class")).toContain("v5-all-ticked");
    const own = rowLine().querySelector("svg.v4-tick");
    expect(own).not.toBeNull();
    expect(own).toHaveAttribute("aria-hidden", "true");
    expect(rowLine().firstElementChild).toBe(own); // before the text
    expect(rowLine().textContent).toBe(`Alle${String.fromCharCode(0xa0)}3 opgeslagen`);
    expect(tick()).toHaveLength(2); // the line and the room that keeps its height
    expect(rowGroup()).toHaveAccessibleDescription(`Alle${String.fromCharCode(0xa0)}3 opgeslagen`); // the tick is aria-hidden and adds nothing
    expect(rowEl().querySelector(".v5-all-room:not(.v5-all-ticked)")?.querySelector("svg")).toBeNull();
    // a failure takes the tick away again
    await userEvent.click(rowWord("Beter"));
    for (const i of [3, 4]) await server.fail(i);
    await server.ok(5);
    expect(rowLine().querySelector("svg")).toBeNull();
  });

  it("a visit that starts with saves held keeps the row when the re-read already dropped the stored spot from the open ones (a spot page and back)", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Zelfde"));
    const stored = server.parts()[0];
    await server.ok(0);
    cleanup(); // the person goes to /body/<spot>: the card unmounts, two saves are still held by the day's queue
    const afterReread: Status = {
      ...f.threeSpots,
      verdict: { ...f.threeSpots.verdict, checkin: { done: false, energy: null, spotAnswers: [{ part: stored, answer: "SAME" }] } },
    };
    serveSlow(afterReread);
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    expect(screen.getAllByRole("radiogroup")).toHaveLength(5); // energy, the row and the card's 3 spots (the stored one too)
    expect(rowEl()).not.toBeNull();
    expect(rowEl().querySelector(".v5-all-t")).toHaveTextContent("Alle plekken sinds gisteren");
  });

  it("a visit that starts with saves held does not count a spot answered 'Weg' that the re-read no longer lists: two left with mark and day, no row (§13.5 'When')", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Weg"));
    const gone = server.parts()[0];
    await server.ok(0);
    cleanup(); // a spot page and back: two saves still held, the stored 'Weg' spot is closed and gone from the open spots
    const afterReread: Status = {
      ...f.threeSpots,
      recovery: { ...f.threeSpots.recovery, spots: f.threeSpots.recovery.spots.filter((x) => x.part !== gone) },
      verdict: { ...f.threeSpots.verdict, checkin: { done: false, energy: null, spotAnswers: [{ part: gone, answer: server.sent[0].answer as "GONE" }] } },
    };
    serveSlow(afterReread);
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    expect(spot(gone)).not.toBeNull(); // the 'Weg' spot is still on the card, by its name only
    expect(document.querySelector("[data-all]")).toBeNull();
  });

  it("a visit that starts with only an energy save held does not count the spots answered today: no row (§13.5 'When', lead 2026-12-18)", async () => {
    const answered: Status = {
      ...f.threeSpots,
      verdict: {
        ...f.threeSpots.verdict,
        checkin: { done: false, energy: null, spotAnswers: [CALF, KNEE, SHOULDER].map((part) => ({ part, answer: "SAME" as const })) },
      },
    };
    serveSlow(answered);
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("radio", { name: "Oké" }));
    cleanup(); // away and back while the energy save is still under way
    serveSlow(answered);
    setActiveLang("nl");
    render(<TodayView />);
    await ready();
    expect(screen.getAllByRole("radiogroup").length).toBeGreaterThan(1); // the held visit opens every track (energy and the answered spots)
    expect(document.querySelector("[data-all]")).toBeNull();
  });

  it("a plain card of two spots with nothing held has no row", async () => {
    serveSlow(f.morning);
    await open("Nog 2 zere plekken");
    expect(document.querySelector("[data-all]")).toBeNull();
  });

  it("the line waits for every save: one failure while others are under way keeps 'Eén tik voor alle 3'; it says 'Bij 1 plek niet opgeslagen' when none is, and the failed spot has its own Opnieuw", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Zelfde"));
    await server.fail(0);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    await server.ok(1);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    await server.ok(2);
    expect(plain(rowLine().textContent)).toBe("Bij 1 plek niet opgeslagen");
    expect(within(rowGroup()).getAllByRole("radio").every((r) => !checked(r))).toBe(true);
    const failedPart = server.parts()[0];
    expect(spotLine(failedPart)).toHaveTextContent("‘Zelfde’ is niet opgeslagen");
    expect(within(spotLine(failedPart)).getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
    // the others keep "Zelfde" and their stored line; the row has no Opnieuw of its own
    expect(within(rowEl()).queryByRole("button")).toBeNull();
    // Opnieuw under that spot: the row shows the word again as soon as the spot shows it, the line stays until it is in
    await userEvent.click(within(spotLine(failedPart)).getByRole("button", { name: "Opnieuw" }));
    expect(checked(rowWord("Zelfde"))).toBe(true);
    expect(plain(rowLine().textContent)).toBe("Bij 1 plek niet opgeslagen");
    await server.ok(3);
    expect(plain(rowLine().textContent)).toBe("Alle 3 opgeslagen");
  });

  it("none stored: 'Bij 3 plekken niet opgeslagen', and a tap on the word again sends all three once more", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Zelfde"));
    for (const i of [0, 1, 2]) await server.fail(i);
    expect(plain(rowLine().textContent)).toBe("Bij 3 plekken niet opgeslagen");
    await userEvent.click(rowWord("Zelfde"));
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 3");
    expect(server.sent).toHaveLength(6);
    for (const p of [CALF, KNEE, SHOULDER]) expect(spotLine(p)).not.toHaveTextContent("niet opgeslagen"); // the failed lines go with the tap
  });

  it("a spot refused for good leaves 'all' from the next tap in the row: two requests, the number goes down", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Zelfde"));
    await server.refuse(0);
    await server.ok(1);
    await server.ok(2);
    expect(plain(rowLine().textContent)).toBe("Bij 1 plek niet opgeslagen");
    const refusedPart = server.parts()[0];
    expect(within(spotLine(refusedPart)).queryByRole("button", { name: "Opnieuw" })).toBeNull(); // refused for good: no Opnieuw
    await userEvent.click(rowWord("Beter"));
    expect(server.sent).toHaveLength(5); // 3 + only the two that are still "all"
    expect(server.parts().slice(3)).not.toContain(refusedPart);
    expect(plain(rowLine().textContent)).toBe("Eén tik voor alle 2");
    await server.ok(3);
    await server.ok(4);
    expect(plain(rowLine().textContent)).toBe("Alle 2 opgeslagen");
    expect(checked(rowWord("Beter"))).toBe(true);
  });
});

describe("the all-spots row: no jump", () => {
  it("the line keeps the room of the tallest of its four lines, the row is one set of elements in every state", async () => {
    const server = serveSlow();
    await open();
    const rooms = () => Array.from(rowEl().querySelectorAll("[data-room]")).map((e) => plain(e.textContent));
    const expected = ["Eén tik voor alle 3", "Alle 3 opgeslagen", "Bij 3 plekken niet opgeslagen", "Bij 1 plek niet opgeslagen"];
    expect(rooms()).toEqual(expected);
    const group = rowGroup();
    const line = rowEl().querySelector(".v5-all-line");
    await userEvent.click(rowWord("Zelfde"));
    await server.fail(0);
    await server.ok(1);
    await server.ok(2);
    expect(rooms()).toEqual(expected);
    expect(rowGroup()).toBe(group); // not remounted
    expect(rowEl().querySelector(".v5-all-line")).toBe(line);
    // the room is hidden from everyone but the layout
    for (const r of rowEl().querySelectorAll("[data-room]")) expect(r).toHaveAttribute("aria-hidden", "true");
    expect(rowEl().querySelector(".v5-all-now")?.hasAttribute("aria-hidden")).toBe(false);
  });

  it("the number is bound to one neighbour only: no word may break", async () => {
    serveSlow();
    await open();
    const raw = rowLine().textContent ?? "";
    expect(raw).toBe(`Eén tik voor alle${String.fromCharCode(0xa0)}3`);
    expect(raw.split(String.fromCharCode(0xa0))).toHaveLength(2);
  });

  it("English words: 'One tap for all 3'", async () => {
    serveSlow();
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /more sore spots/ }));
    expect(plain(rowLine().textContent)).toBe("One tap for all 3");
    expect(rowEl().querySelector(".v5-all-t")).toHaveTextContent("All spots since yesterday");
  });
});

describe("the all-spots row: Spoken", () => {
  it("one group 'Alle plekken sinds gisteren' described by its line; each answer a choice, 'gekozen' by aria-checked", async () => {
    serveSlow();
    await open();
    const group = rowGroup();
    const line = rowEl().querySelector(".v5-all-line") as HTMLElement;
    expect(group.getAttribute("aria-describedby")).toBe(line.id);
    expect(group).toHaveAccessibleDescription(/^Eén tik voor alle\s3$/); // only the live text, never the hidden room
    expect(within(group).getAllByRole("radio")).toHaveLength(4);
    // the visible title is not a second name for the same group
    expect(rowEl().querySelector(".v5-all-t")).toHaveAttribute("aria-hidden", "true");
  });

  it("the link's focus goes to the first answer of the row, nothing is chosen by that", async () => {
    const server = serveSlow();
    await open();
    expect(rowWord("Beter")).toHaveFocus();
    expect(within(rowGroup()).getAllByRole("radio").every((r) => !checked(r))).toBe(true);
    expect(server.sent).toHaveLength(0);
  });

  it("with two spots the focus goes to the first spot's first answer", async () => {
    serveSlow(f.morning);
    await open("Nog 2 zere plekken");
    expect(within(spot(CALF)).getByRole("radio", { name: "Beter" })).toHaveFocus();
  });

  it("after a tap in the row only the row's line is a live region: the lines of the spots stay silent; a tap on one spot gives that spot its voice back", async () => {
    const server = serveSlow();
    await open();
    const live = (el: Element) => el.getAttribute("aria-live");
    expect(live(rowEl().querySelector(".v5-all-line") as HTMLElement)).toBe("polite");
    for (const p of [CALF, KNEE, SHOULDER]) expect(live(spotLine(p))).toBe("polite"); // before any tap in the row
    await userEvent.click(rowWord("Zelfde"));
    expect(live(rowEl().querySelector(".v5-all-line") as HTMLElement)).toBe("polite");
    for (const p of [CALF, KNEE, SHOULDER]) expect(live(spotLine(p))).toBe("off");
    for (const i of [0, 1, 2]) await server.ok(i);
    for (const p of [CALF, KNEE, SHOULDER]) expect(live(spotLine(p))).toBe("off"); // saved lines are silent too
    await userEvent.click(spotWord(KNEE, "Beter"));
    expect(live(spotLine(KNEE))).toBe("polite");
    expect(live(spotLine(CALF))).toBe("off");
  });

  it("a failed spot's Opnieuw gives that spot its own voice back", async () => {
    const server = serveSlow();
    await open();
    await userEvent.click(rowWord("Zelfde"));
    await server.fail(0);
    await server.ok(1);
    await server.ok(2);
    const part = server.parts()[0];
    expect(spotLine(part).getAttribute("aria-live")).toBe("off");
    await userEvent.click(within(spotLine(part)).getByRole("button", { name: "Opnieuw" }));
    expect(spotLine(part).getAttribute("aria-live")).toBe("polite");
  });
});

describe("the all-spots row: when it opens, the page moves up just enough (§13.5)", () => {
  /** Boxes in a 800 px high window; the phone dock (`.ui-nav`) floats at 720 (80 high) unless `dockTop` is null (wide: no bar at the bottom). */
  function layout(box: { top: number; bottom: number }, dockTop: number | null = 720) {
    Object.defineProperty(window, "innerHeight", { configurable: true, value: 800 });
    if (dockTop !== null) {
      const nav = document.createElement("nav");
      nav.className = "ui-nav";
      document.body.appendChild(nav);
    }
    const rect = (top: number, bottom: number) => ({ top, bottom, left: 0, right: 390, width: 390, height: bottom - top, x: 0, y: top, toJSON: () => ({}) }) as DOMRect;
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
      if (this.classList.contains("ui-nav")) return rect(dockTop ?? 0, (dockTop ?? 0) + 72);
      if (this.matches("[data-all]")) return rect(box.top, box.bottom);
      if (this.matches('[data-q]:not([data-q="energy"])')) return rect(box.top, box.bottom + 30); // the spot's line is under its track
      if (this.classList.contains("ui-track") && this.closest('[data-q]:not([data-q="energy"])')) return rect(box.top + 60, box.bottom);
      return rect(0, 0);
    });
    const scrollBy = vi.fn();
    window.scrollBy = scrollBy as unknown as typeof window.scrollBy;
    return { scrollBy, nav: () => document.querySelector(".ui-nav") };
  }
  afterEach(() => {
    document.querySelector(".ui-nav")?.remove();
  });

  it("a row too low moves up to stand 8 above the dock", async () => {
    const { scrollBy } = layout({ top: 560, bottom: 760 });
    serveSlow();
    await open();
    // dock top 720, margin 8: the row may end at 712; it ends at 760
    expect(scrollBy).toHaveBeenCalledTimes(1);
    expect(scrollBy).toHaveBeenCalledWith({ top: 48, behavior: "smooth" });
  });

  it("a row that already stands clear does not move the page", async () => {
    const { scrollBy } = layout({ top: 300, bottom: 500 });
    serveSlow();
    await open();
    expect(scrollBy).not.toHaveBeenCalled();
  });

  it("Reduce Motion: the same distance without movement", async () => {
    const { scrollBy } = layout({ top: 560, bottom: 760 });
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q.includes("reduce"), media: q, addEventListener: vi.fn(), removeEventListener: vi.fn(), addListener: vi.fn(), removeListener: vi.fn() }));
    serveSlow();
    await open();
    expect(scrollBy).toHaveBeenCalledWith({ top: 48, behavior: "auto" });
  });

  it("wide, with no bar at the bottom: only the window counts", async () => {
    const { scrollBy } = layout({ top: 600, bottom: 840 }, null);
    serveSlow();
    await open();
    expect(scrollBy).toHaveBeenCalledWith({ top: 48, behavior: "smooth" }); // 840 - (800 - 8)
  });

  it("at large text the title of the row comes to the top", async () => {
    document.documentElement.dataset.display = "large";
    const { scrollBy } = layout({ top: 500, bottom: 1300 });
    serveSlow();
    await open();
    expect(scrollBy).toHaveBeenCalledWith({ top: 492, behavior: "smooth" });
  });

  it("at large text the title comes to the top also when the row would already stand clear of the dock", async () => {
    document.documentElement.dataset.display = "large";
    const { scrollBy } = layout({ top: 300, bottom: 500 });
    serveSlow();
    await open();
    expect(scrollBy).toHaveBeenCalledWith({ top: 292, behavior: "smooth" });
  });

  it("with two spots the first spot with its answers stands clear instead", async () => {
    const { scrollBy } = layout({ top: 560, bottom: 700 }); // the first spot ends at 730 with its line; its track at 700
    serveSlow(f.morning);
    await open("Nog 2 zere plekken");
    // the answers end at 700, the limit is 712: nothing moves
    expect(scrollBy).not.toHaveBeenCalled();
  });

  it("with two spots too low: the first spot's answers move up to 8 above the dock", async () => {
    const { scrollBy } = layout({ top: 600, bottom: 780 });
    serveSlow(f.morning);
    await open("Nog 2 zere plekken");
    expect(scrollBy).toHaveBeenCalledWith({ top: 68, behavior: "smooth" }); // 780 - 712
  });
});
