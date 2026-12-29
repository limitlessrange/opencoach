// ADR 0033 sections 5.1 and 5.2 (design D92): Vandaag when the call comes from the check-in alone. Real contract fixtures
// (docs/adr/0033-fixtures/status-checkin-*.json), one test per row of the section 5.2 table.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { FunctionsView, Status } from "@/lib/api";
import { forgetFunctions } from "@/lib/functions";
import { setActiveLang } from "@/lib/i18n";
import { day } from "../food/fixtures";
import * as s from "../fixtures/status";
import { json, nextWeek, proposal, serve, weekResponse, type Routes } from "../week/fixtures";
import { checkinStatus, functionsNone, functionsPending } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.useRealTimers());

const routes = (status: Status, functions: FunctionsView | null, extra: Routes = {}): Routes => ({
  "GET /api/status": json(status),
  "GET /api/home": json(s.homeFor(s.morning)),
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/food": json(day()),
  ...(functions ? { "GET /api/functions": json(functions) } : {}),
  ...extra,
});

const open = async (status: Status, functions: FunctionsView | null = functionsNone(), extra: Routes = {}) => {
  forgetFunctions(); // no shell here: a page that opens again asks for the mode itself (with a shell the last view answers, W5)
  const fetch = serve(routes(status, functions, extra));
  const view = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  if (functions) await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));
  return { ...view, fetch, h1: () => screen.getByRole("heading", { level: 1 }), eyebrow: () => view.container.querySelector(".v3-eyebrow") as HTMLElement };
};

const HONEST = "Zonder gekoppelde Garmin zeggen we niets over je herstel of je slaap.";

describe("Vandaag without a Garmin: the call from the check-in (section 5.2)", () => {
  it("no check-in and no capping spot: the headline asks the question, no advice word, no score", async () => {
    const { h1, eyebrow, container } = await open(checkinStatus("none"));
    expect(h1()).toHaveTextContent("Hoe voel je je vandaag? Je antwoord bepaalt je advies.");
    expect(eyebrow()).toHaveTextContent("Advies volgt");
    expect(container).not.toHaveTextContent("Gereedheid");
    expect(container).not.toHaveTextContent(HONEST); // while it asks there is nothing to be honest about yet
  });

  it("while it asks, the energy question is open at once (the headline's question is answered right there)", async () => {
    await open(checkinStatus("none"));
    expect(screen.getByRole("radiogroup", { name: "Hoe voel je je?" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Zelf invullen" })).not.toBeInTheDocument();
  });

  it("energy 3 and nothing capping: 'Je voelt je oké.' + 'Doe wat je van plan was.' and the honest line", async () => {
    const { h1, container } = await open(checkinStatus("energy3"));
    expect(h1()).toHaveTextContent("Je voelt je oké. Doe wat je van plan was.");
    expect(container).toHaveTextContent(HONEST);
  });

  it("energy 4-5 and nothing capping: 'Je voelt je goed.' + 'Doe wat je van plan was.' and the honest line", async () => {
    const { h1, container } = await open(checkinStatus("energy4"));
    expect(h1()).toHaveTextContent("Je voelt je goed. Doe wat je van plan was.");
    expect(container).toHaveTextContent(HONEST);
  });

  it("energy 2 (NORMAL + ENERGY_LOW): the existing NORMAL headline, the existing because line and the honest line", async () => {
    const { h1, container } = await open(checkinStatus("energy2"));
    expect(h1()).toHaveTextContent("Je voelt je moe. Je kunt gewoon trainen.");
    // ADR 0014 S32: "weinig energie" on both clients (the web said "je lage energie"); a CHECKIN call keeps its card (S31.1)
    expect(container.querySelector(".v3-because")).toHaveTextContent("Vooral door weinig energie.");
    expect(container).toHaveTextContent(HONEST);
  });

  it("energy 1 (EASY + reason): the existing EASY headline, the because line and the honest line", async () => {
    const { h1, eyebrow, container } = await open(checkinStatus("energy1"));
    expect(h1()).toHaveTextContent("Je voelt je leeg. Beweeg vandaag licht.");
    expect(eyebrow()).toHaveTextContent("Rustige dag");
    expect(container.querySelector(".v3-because")).toHaveTextContent("Vooral door weinig energie.");
    expect(container).toHaveTextContent(HONEST);
  });

  it("PAIN + BAD (REST + COMPLAINT): the existing REST headline, the spot in the because line (a link to it) and the honest line", async () => {
    const { h1, eyebrow, container } = await open(checkinStatus("pain-bad"));
    expect(eyebrow()).toHaveTextContent("Rustdag");
    expect(h1()).toHaveTextContent("Rust is vandaag je training.");
    const because = container.querySelector(".v3-because") as HTMLElement;
    expect(because).toHaveTextContent("Vooral door linkerknie pijn.");
    expect(within(because).getByRole("link")).toHaveAttribute("href", expect.stringContaining("/body/"));
    expect(container).toHaveTextContent(HONEST);
  });

  it("a capping spot and no check-in: the cap, its headline, and the honest line", async () => {
    const { h1, eyebrow, container } = await open(checkinStatus("spot-no-checkin"));
    expect(eyebrow()).toHaveTextContent("Rustige dag");
    expect(h1()).toHaveTextContent("Beweeg vandaag licht.");
    expect(container).toHaveTextContent(HONEST);
  });

  it("never a score, Gereedheid, recovery or sleep sentence or 'je horloge' on any of the rows", async () => {
    for (const name of ["none", "energy1", "energy2", "energy3", "energy4", "pain-bad", "spot-no-checkin"] as const) {
      const { container, unmount } = await open(checkinStatus(name));
      expect(container, name).not.toHaveTextContent(/Gereedheid|je horloge|Herstel|Slaap/);
      expect(container.querySelector('a[href="/cijfers"]'), name).toBeNull();
      unmount();
    }
  });
});

/** A file of `tools/fixtures/` as the fixture server answers it: `$extends` another file with the top-level keys of `$merge` replaced. */
const scenario = (file: string): Record<string, unknown> => {
  const v = JSON.parse(readFileSync(resolve(__dirname, "../../../tools/fixtures", file), "utf8"));
  return "$extends" in v ? { ...scenario(v.$extends), ...v.$merge } : v;
};

describe("Vandaag without a Garmin: the due sore spots (scenario no-garmin-spots-due, #167)", () => {
  it("shows a question row for every spot the home answer asks about, with its healing word from the status", async () => {
    const status = scenario("no-garmin-spots-due/GET_status.json") as unknown as Status;
    const { container } = await open(status, functionsNone(), { "GET /api/home": json(scenario("no-garmin-spots-due/GET_home.json")) });
    const asked = ["knee-left", "gastrocnemius-right", "front-deltoid-right"];
    await waitFor(() => expect([...container.querySelectorAll(".v4-q-row")].map((q) => q.getAttribute("data-q"))).toEqual(asked));
    for (const row of container.querySelectorAll(".v4-q-row")) expect(row.querySelector(".v4-q-w")).not.toBeNull();
  });
});

const follows = (a: Element | null, b: Element | null) =>!!a && !!b && (a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;

describe("Vandaag without a Garmin: the order and the check-in (O3 fixes W1, W2, B4, B5, B15)", () => {
  it("W1: under CHECKIN the check-in sits directly under the verdict, before the readouts, the why card, the spots and the doors (V5-2)", async () => {
    for (const functions of [functionsNone(), functionsPending()]) {
      const { container, unmount } = await open(checkinStatus("spot-no-checkin"), functions);
      const verdict = container.querySelector(".v3-verdict");
      const check = container.querySelector(".v4-check");
      const slot = container.querySelector(".v3-la") as HTMLElement;
      expect(slot, functions.garmin).not.toBeNull();
      expect(slot.firstElementChild, functions.garmin).toBe(check);
      expect(verdict?.nextElementSibling, functions.garmin).toBe(slot);
      expect(follows(check, container.querySelector(".v5-why")), functions.garmin).toBe(true);
      expect(follows(check, container.querySelector(".v4-spots-out")), functions.garmin).toBe(true);
      expect(follows(slot, container.querySelector(".v4-doors")), functions.garmin).toBe(true); // B15: next-step cards come with the check-in, the doors after
      unmount();
    }
  });

  it("BL-210: without a Garmin 'Grote letters en veel contrast' changes nothing: the check-in and the next-step cards stay together directly under the verdict", async () => {
    document.documentElement.dataset.display = "large";
    try {
      const st = checkinStatus("spot-no-checkin");
      const near = proposal({ workout: { date: st.date, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } });
      serve(routes(st, functionsNone(), { "GET /api/week": json(weekResponse({ proposals: [near] })) }));
      const { container } = render(<TodayView />);
      await screen.findByRole("heading", { level: 1 });
      await waitFor(() => expect(container.querySelector(".wk-today-props")).not.toBeNull());
      const slot = container.querySelector(".v3-la") as HTMLElement;
      expect(container.querySelector(".v3-verdict")?.nextElementSibling).toBe(slot);
      expect(Array.from(slot.children).map((c) => c.className.split(" ")[0])).toEqual(["v4-check", "wk-today-props"]);
      expect(container.querySelectorAll(".v3-la")).toHaveLength(1);
    } finally {
      delete document.documentElement.dataset.display;
    }
  });

  it("W1: a Garmin call keeps its order (the plan and tiles first, then the check-in, then the spots)", async () => {
    serve(routes(s.morning, null));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelector(".v4-check")).not.toBeNull());
    expect(follows(container.querySelector(".v5-tiles"), container.querySelector(".v4-check"))).toBe(true);
    expect(follows(container.querySelector(".v4-check"), container.querySelector(".v4-spots-out"))).toBe(true);
    expect(container.querySelector(".v3-la .v4-check")).not.toBeNull();
  });

  it("W2 (§13.5): while the headline asks the card is titled 'Even checken', its status line is empty but there, and the question is not read twice", async () => {
    const { container } = await open(checkinStatus("none"));
    const check = container.querySelector(".v4-check") as HTMLElement;
    expect(within(check).getByRole("radiogroup", { name: "Hoe voel je je?" })).toBeInTheDocument();
    expect(within(check).getByRole("heading", { level: 2, name: "Even checken" })).toBeInTheDocument();
    expect(check.querySelector(".v5-feel-st")?.textContent).toBe(""); // no "Telt mee in je advies"
    expect(check.textContent).not.toContain("Hoe voel je je?");
    expect(check.textContent).not.toContain("Telt mee");
    expect(within(check).queryByRole("link", { name: "Vertel het de coach" })).toBeNull(); // the question is the first read (ADR 0033 D92)
  });

  it("W2: a CHECKIN call with questions still open has its tracks open and the spots open from the start (no spots link), no 'Vertel het de coach'", async () => {
    const { container } = await open(checkinStatus("spot-no-checkin"));
    const check = container.querySelector(".v4-check") as HTMLElement;
    expect(within(check).getByRole("radiogroup", { name: "Hoe voel je je?" })).toBeInTheDocument();
    expect(within(check).getAllByRole("radiogroup").length).toBeGreaterThan(1);
    expect(within(check).queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
    expect(within(check).queryByRole("link", { name: "Vertel het de coach" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Zelf invullen" })).not.toBeInTheDocument();
  });

  it("§13.5 CHECKIN row (BL-265): no 'Vertel het de coach' although the coach is available, the spots open from the start, 'Er doet iets pijn' the row after them; answered: under 'Check-in aanpassen'", async () => {
    const { container, unmount } = await open(checkinStatus("spot-no-checkin"));
    const check = container.querySelector(".v4-check") as HTMLElement;
    await waitFor(() => expect(container.querySelector(".wk-today-props, .v4-doors")).not.toBeNull()); // the week read landed: the coach is available
    expect(within(check).queryByRole("link", { name: "Vertel het de coach" })).toBeNull();
    const spots = check.querySelectorAll(".v4-q");
    expect(spots.length).toBeGreaterThan(0);
    const pain = within(check).getByRole("link", { name: /^Er doet iets pijn/ });
    expect(pain).toHaveAttribute("href", "/body?from=today");
    expect(pain.previousElementSibling).toBe(spots[spots.length - 1]);
    expect(check.lastElementChild).toBe(pain);
    unmount();
    const st = checkinStatus("energy4");
    serve(routes(st, functionsNone(), { "GET /api/home": json(s.homeFor(st)) }));
    const done = render(<TodayView />);
    const card = (await waitFor(() => {
      const c = done.container.querySelector(".v4-check[data-collapsed]");
      expect(c).not.toBeNull();
      return c;
    })) as HTMLElement;
    expect(within(card).queryByRole("link", { name: "Vertel het de coach" })).toBeNull();
    const door = card.querySelector(".v4-check-edit");
    expect(within(card).getByRole("link", { name: /^Er doet iets pijn/ }).previousElementSibling).toBe(door);
  });

  it("§13.5 CHECKIN row: answered in the visit itself the line stays '✓ Opgeslagen · telt mee in je advies', no 'Meegenomen' (the headline above already changed)", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    forgetFunctions();
    const none = checkinStatus("none");
    let stored = false;
    const table: Routes = {
      ...routes(none, functionsNone()),
      "PUT /api/checkin/today": () => {
        stored = true;
        return json({ date: none.date, energy: 3, updatedAt: none.now });
      },
      "GET /api/status": () => json(stored ? checkinStatus("energy3") : none),
    };
    const fetch = serve(table);
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    const check = container.querySelector(".v4-check") as HTMLElement;
    // every question of this visit is answered: the spots too (their PUTs are served), so "Meegenomen" would be due
    const spots = Array.from(check.querySelectorAll("[data-q]:not([data-q='energy'])")) as HTMLElement[];
    expect(spots.length).toBeGreaterThan(0);
    for (const row of spots) table[`PUT /api/body/today/${row.dataset.q}/follow-up`] = json({});
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    for (const row of spots) await user.click(within(row).getByRole("radio", { name: "Zelfde" }));
    await user.click(within(check).getByRole("radio", { name: "Oké" }));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1500);
    });
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/status")).toHaveLength(2)); // the re-read ran
    await waitFor(() => expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Je voelt je oké. Doe wat je van plan was."));
    expect(container.querySelector(".v5-feel-st")).toHaveTextContent(/^Opgeslagen · telt mee in je advies$/);
    expect(container.querySelector(".v4-check")).not.toHaveTextContent("Meegenomen");
  });

  it("C1 (E43): the next visit on a CHECKIN call: the card repeats nothing, one door 'Check-in aanpassen' opens the check-in", async () => {
    const st = checkinStatus("energy4"); // the check-in is done and no spot asks: the panel opens collapsed
    serve(routes(st, functionsNone(), { "GET /api/home": json(s.homeFor(st)) }));
    const { container } = render(<TodayView />);
    const card = (await waitFor(() => {
      const c = container.querySelector(".v4-check[data-collapsed]");
      expect(c).not.toBeNull();
      return c;
    })) as HTMLElement;
    expect(card.textContent).not.toMatch(/Meegenomen|advies|je voelt je/i);
    expect(within(card).getAllByRole("button").map((b) => b.textContent)).toEqual(["Check-in aanpassen"]);
    // ruling 4: the door ends in the shared chevron icon, not a typed "›"
    expect(card.querySelector(".v4-check-edit > svg.ui-chev")).not.toBeNull();
    expect(card.querySelector(".v4-check-edit > b[aria-hidden]")).toBeNull();
    await userEvent.click(within(card).getByRole("button", { name: /Check-in aanpassen/ }));
    const track = within(container.querySelector(".v4-check") as HTMLElement).getByRole("radiogroup", { name: "Hoe voel je je?" });
    expect(within(track).getByRole("radio", { name: "Fris" })).toHaveAttribute("aria-checked", "true");
  });

  it("W2: under CHECKIN without proposals the prompt slot is the check-in card alone (no empty band under it)", async () => {
    const fetch = serve(routes(checkinStatus("energy4"), functionsNone(), { "GET /api/week": json(weekResponse({ proposals: [] })) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/week"));
    await waitFor(() => expect(container.querySelector(".v4-doors")).not.toBeNull());
    expect(container.querySelector(".v3-la")?.children).toHaveLength(1);
  });

  it("B4 (E36): PAIN + BAD under CHECKIN shows the rest note and the 'Liever niet' row even though the night is PENDING", async () => {
    const { container } = await open(checkinStatus("pain-bad"));
    expect(container).toHaveTextContent("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.");
    const fits = container.querySelector(".v5-why .v3-fits") as HTMLElement;
    expect(fits).toHaveTextContent("Liever niet");
    expect(fits).toHaveTextContent("Trainen met belasting");
  });

  it("B4 (E36): a CHECKIN call that is not REST has no rest note and no Garmin note", async () => {
    const { container } = await open(checkinStatus("energy4"));
    expect(container).not.toHaveTextContent("Rust telt mee");
    expect(container.querySelector(".v5-why .v3-note")).toBeNull();
  });

  it("B5 (E37): no 'Training, herstel en slaap' disclosure on a CHECKIN call, NONE or PENDING", async () => {
    for (const functions of [functionsNone(), functionsPending()]) {
      const { unmount } = await open(checkinStatus("energy4"), functions);
      expect(screen.queryByText("Training, herstel en slaap"), functions.garmin).not.toBeInTheDocument();
      unmount();
    }
  });

  it("B5: a Garmin call keeps the disclosure", async () => {
    serve(routes(s.morning, null));
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    expect(await screen.findByText("Training, herstel en slaap")).toBeInTheDocument();
  });
});

describe("Vandaag without a Garmin: the chrome (section 5.1)", () => {
  it("NONE: the top line ends in 'Zonder Garmin', no sync control, no 'Nog geen gegevens' banner", async () => {
    const { container } = await open(checkinStatus("energy4"));
    expect(container.querySelector(".v3-date")).toHaveTextContent(/^Zaterdag 5 december.* · Zonder Garmin$/); // between them the phone's short date (#175)
    expect(screen.queryByRole("button", { name: /Bijgewerkt|sync/i })).not.toBeInTheDocument();
    expect(container).not.toHaveTextContent("Nog geen gegevens");
  });

  it("NONE: no 'Wat werkt' door, no door to the numbers, no 'meer' block with Garmin answers", async () => {
    const { container } = await open(checkinStatus("energy4"));
    expect(screen.queryByText("Wat werkt")).not.toBeInTheDocument();
    expect(container).not.toHaveTextContent("Alle cijfers");
    expect(container.querySelector('a[href^="/insights"]')).toBeNull();
    expect(container.querySelector('a[href="/cijfers"]')).toBeNull();
  });

  it("PENDING keeps the existing key banner and the sync control; the call is still the check-in's", async () => {
    const { container, h1 } = await open(checkinStatus("energy4"), functionsPending());
    expect(container).toHaveTextContent("Nog geen gegevens. Koppel Garmin in Instellingen");
    expect(container.querySelector(".v3-date")).not.toHaveTextContent("Zonder Garmin");
    expect(screen.getByRole("button", { name: /bijgewerkt|nog niet|sync/i })).toBeInTheDocument();
    expect(h1()).toHaveTextContent("Je voelt je goed.");
  });

  it("a Garmin call (basis GARMIN) never asks for the mode: a connected user's reads do not change", async () => {
    const fetch = serve(routes(s.morning, null));
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/food"));
    expect(fetch.calls()).not.toContain("GET /api/functions");
    expect(screen.getByText(/Gereedheid/)).toBeInTheDocument();
  });

  it("a check-in call whose mode read fails reads as CONNECTED (section 9): the sync control stays, and (O5 V2) no 'connect Garmin' banner", async () => {
    const fetch = serve(routes(checkinStatus("energy4"), null, { "GET /api/functions": json({ code: "X" }, 500) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));
    expect(container).not.toHaveTextContent("Koppel Garmin in Instellingen");
    expect(container.querySelector(".v3-date")).not.toHaveTextContent("Zonder Garmin");
  });
});
