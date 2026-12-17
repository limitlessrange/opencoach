import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { DomainView } from "@/components/status/DomainView";
import { StairGlyph } from "@/components/status/Glyphs";
import { SpotView } from "@/components/status/SpotView";
import { TodayView } from "@/components/status/TodayView";
import { VerloopView } from "@/components/status/VerloopView";
import { AppShell } from "@/components/ui/AppShell";
import type { Healing, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => nav.pathname,
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

/** The loading state already has the page title as h1: wait for the ready page, then take its h1. */
async function readyH1() {
  await waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
  return screen.getByRole("heading", { level: 1 });
}

function serve(s: Status, healing: Record<string, Healing | Response> = {}) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    if (init?.method === "PUT") return Promise.resolve(json(f.homeFor(s).body));
    if (path === "/api/status") return Promise.resolve(json(s));
    if (path === "/api/home") return Promise.resolve(json(f.homeFor(s)));
    if (path.startsWith("/api/history")) {
      const days = s.performing.days.slice(-7).map((d, i) => ({ date: d.date, readinessScore: 60 + i, readinessBand: "MODERATE", readinessStatus: "OK", sleepScore: null, sleepSeconds: null, hrv: null, restingHr: null, bodyBatteryAtWake: null, loadRatio: null }));
      return Promise.resolve(json({ from: days[0].date, to: s.date, days, bands: {} }));
    }
    const part = decodeURIComponent(path.replace("/api/healing/", ""));
    const h = healing[part];
    if (h instanceof Response) return Promise.resolve(h);
    if (h) return Promise.resolve(json(h));
    return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

describe("contract fixtures (ADR 0014 §8): every scenario renders Today without a crash or a raw code", () => {
  it.each(Object.entries(f.SCENARIOS))("%s", async (_name, s) => {
    setActiveLang("nl");
    serve(s);
    const { container } = render(<TodayView />);
    await readyH1();
    expect(container.querySelectorAll(".v3-answer")).toHaveLength(3);
    expect(container.textContent).not.toMatch(/\b(IN_PROGRESS|NOT_IN_YET|NIGHT_PENDING|SLEEP_STRESS|ON_TRACK|NEARLY_ENOUGH|NO_TRAINING|undefined|null|NaN)\b/);
  });

  it("an unknown healing code (a future enum value) renders the dash, never crashes", async () => {
    const odd = { ...f.morning, recovery: { ...f.morning.recovery, spots: [{ ...f.calf, healingState: "SOMETHING_NEW" as never }] } };
    serve(odd);
    const { container } = render(<TodayView />);
    await readyH1();
    expect(container.querySelector(".v3-hw")).toHaveTextContent("—");
  });
});

describe("Alle cijfers (/cijfers)", () => {
  it("receipt without band words: score, the threshold strip with call words, the cap sentence; rows with source pills", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<AllNumbersView />);
    expect(await readyH1()).toHaveTextContent("Alle cijfers en de methode");
    expect(screen.getByRole("link", { name: /Vandaag/ })).toHaveAttribute("href", "/");
    expect(container.querySelector(".v3-big")).toHaveTextContent("66van 100");
    expect(screen.getByRole("img", { name: "66 valt in de strook van 50–74 · Gewone dag" })).toBeInTheDocument();
    expect(container.querySelector(".v3-thr .v3-on")).toHaveTextContent("50–74 · Gewone dag");
    expect(screen.getByText(/geeft/).closest("p")).toHaveTextContent("66 geeft Gewone dag. Twee signalen maken het Rustige dag.");
    expect(container.textContent).not.toMatch(/Matig/);
    expect(screen.getByRole("heading", { name: /Herstel · Nog bezig/ })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /Slaap & stress · Korte slaap/ })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /Presteren · Je bouwt op/ })).toBeInTheDocument();
    expect(container.querySelectorAll(".v3-src").length).toBeGreaterThanOrEqual(7);
    expect(screen.getByRole("img", { name: /Twee lijnen, geen ratio/ })).toBeInTheDocument();
    expect(screen.getByText("VO2 max 47: gelijk in 12 weken.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Methode" })).toBeInTheDocument();
  });

  it("without a readiness score, and without VO2 max, it says so", async () => {
    serve(f.learning);
    render(<AllNumbersView />);
    expect(await screen.findByText("No readiness yet: we don't know your normal yet.")).toBeInTheDocument();
    expect(screen.getByText("No VO2 max from your watch yet.")).toBeInTheDocument();
  });
});

describe("domain pages", () => {
  it.each([
    ["PERFORMING", "Je bouwt op."],
    ["RECOVERY", "Nog bezig."],
    ["SLEEP_STRESS", "Korte slaap."],
  ] as const)("%s: the lede uses the same word as Today and ends with the door", async (domain, word) => {
    setActiveLang("nl");
    serve(f.morning);
    render(<DomainView domain={domain} />);
    expect(await readyH1()).toHaveTextContent(word);
    expect(screen.getByRole("link", { name: /Alle cijfers en de methode/ })).toHaveAttribute("href", "/cijfers");
    expect((await screen.findAllByText("Wat zie je?")).length).toBeGreaterThanOrEqual(1);
    // v4 D23/D24: back to Today + the domain switcher in the nav bar, ONE range control under the lede, doors last.
    expect(screen.getByRole("link", { name: "Vandaag" })).toHaveAttribute("href", "/");
    const switcher = screen.getByRole("navigation", { name: "Onderdeel" });
    expect(within(switcher).getAllByRole("link").map((l) => l.getAttribute("href"))).toEqual(["/presteren", "/herstel", "/slaap"]);
    expect(within(switcher).getByRole("link", { current: "page" })).toHaveTextContent(domain === "PERFORMING" ? "Presteren" : domain === "RECOVERY" ? "Herstel" : "Slaap");
    const range = screen.getByRole("radiogroup", { name: "Periode" });
    expect(within(range).getByRole("radio", { checked: true })).toHaveAccessibleName("4 weken");
    const doors = screen.getByRole("navigation", { name: "Verder" });
    expect(within(doors).getAllByRole("link").map((l) => l.getAttribute("href"))).toEqual(domain === "PERFORMING" ? ["/presteren/week", "/cijfers", "/verloop"] : ["/cijfers", "/verloop"]);
    expect(document.querySelector("main")?.lastElementChild?.lastElementChild).toBe(doors);
  });

  it("the range control drives the charts: Herstel re-reads /api/history for the chosen range", async () => {
    setActiveLang("nl");
    const fetch = serve(f.morning);
    render(<DomainView domain="RECOVERY" />);
    await readyH1();
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[0] === "/api/history?days=28")).toBe(true));
    await userEvent.click(screen.getByRole("radio", { name: "1 jaar" }));
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[0] === "/api/history?days=365")).toBe(true));
    expect(screen.getByRole("radio", { name: "1 jaar" })).toHaveAttribute("aria-checked", "true");
  });
});

describe("the spot page (/body/[part])", () => {
  it("eyebrow, 'Dag 4.' with the usual duration, the curve, the question, associations with the physio line, reports and earlier times", async () => {
    setActiveLang("nl");
    const fetch = serve(f.morning, { "gastrocnemius-right": f.healingCalf });
    const { container } = render(<SpotView part="gastrocnemius-right" />);
    const h1 = await readyH1();
    expect(h1.textContent?.replace(/ /g, " ")).toBe("Dag 4. Bij jou meestal weg na 5 tot 6 dagen.");
    expect(container.querySelector(".v3-eyebrow2")).toHaveTextContent(/stijf · sinds 19 nov · Op schema$/);
    expect(screen.getByRole("img", { name: /ernst per dag sinds het begin, nu dag 4/ })).toBeInTheDocument();
    expect(screen.getByText("Na basketbal meld je vaker ‘slechter’.")).toBeInTheDocument();
    expect(screen.getByText(/Vraag dan een fysiotherapeut of je huisarts/)).toBeInTheDocument();
    expect(within(container.querySelector(".v3-reports") as HTMLElement).getAllByRole("listitem")).toHaveLength(4);
    expect(within(container.querySelector(".v3-eps") as HTMLElement).getAllByRole("listitem")).toHaveLength(3);
    await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[1]?.method === "PUT")).toBe(true));
    const put = fetch.mock.calls.find((c) => c[1]?.method === "PUT");
    expect(put?.[0]).toBe("/api/body/today/gastrocnemius-right/follow-up");
  });

  // D81 section 3 (B17): the question is the Vandaag track, a tap saves, there is no Opslaan.
  describe("B17: the spot question is the Vandaag track", () => {
    const answeredToday = (answer: "BETTER" | "SAME" | "WORSE" | "GONE"): Healing => ({
      ...f.healingCalf,
      open: { ...f.calf, answeredToday: true, days: [...f.calf.days.slice(0, -1), { ...f.calf.days[f.calf.days.length - 1], answer }] },
    });
    const sentAnswers = (fn: ReturnType<typeof serve>) => fn.mock.calls.filter((c) => c[1]?.method === "PUT").map((c) => JSON.parse(String(c[1]?.body)).answer);

    it("a tap saves through the follow-up PUT with no Opslaan button, and another tap changes the answer", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": f.healingCalf });
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      expect(screen.queryByRole("button", { name: "Opslaan" })).toBeNull();
      const track = screen.getByRole("radiogroup", { name: /gastrocnemius|kuit|Hoe is/i });
      expect(within(track).getAllByRole("radio").map((r) => r.textContent)).toEqual(["Beter", "Zelfde", "Slechter", "Weg"]);
      await userEvent.click(within(track).getByRole("radio", { name: "Zelfde" }));
      await waitFor(() => expect(sentAnswers(fn)).toEqual(["SAME"]));
      expect(within(track).getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
      await userEvent.click(within(track).getByRole("radio", { name: "Slechter" }));
      await waitFor(() => expect(sentAnswers(fn)).toEqual(["SAME", "WORSE"]));
      expect(within(track).getByRole("radio", { name: "Slechter" })).toHaveAttribute("aria-checked", "true");
      expect(screen.getByText("Dit antwoord geldt ook op Vandaag. Tik een ander om het te wijzigen.")).toBeInTheDocument();
    });

    it("§13.5: the page answers through the day's queue: taps in a row on a slow line send the first, then only the last (never two for one part)", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": f.healingCalf });
      const waiting: ((r: Response) => void)[] = [];
      const base = fn.getMockImplementation() as (p: string, i?: RequestInit) => Promise<Response>;
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? new Promise<Response>((res) => waiting.push(res)) : base(p, init))));
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Zelfde" }));
      await userEvent.click(screen.getByRole("radio", { name: "Slechter" }));
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      expect(vi.mocked(fetch).mock.calls.filter((c) => c[1]?.method === "PUT")).toHaveLength(1); // the others wait
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true");
      await act(async () => waiting[0](json({})));
      await waitFor(() => expect(waiting).toHaveLength(2));
      const bodies = vi.mocked(fetch).mock.calls.filter((c) => c[1]?.method === "PUT").map((c) => JSON.parse(String(c[1]?.body)).answer);
      expect(bodies).toEqual(["SAME", "BETTER"]); // "Slechter" was replaced by the last tap
    });

    it("today's answer is selected, the track stays, and 'Vandaag gemeld' is gone", async () => {
      setActiveLang("nl");
      serve(f.morning, { "gastrocnemius-right": answeredToday("WORSE") });
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      expect(screen.getByRole("radio", { name: "Slechter" })).toHaveAttribute("aria-checked", "true");
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "false");
      expect(screen.queryByText(/Vandaag gemeld/)).toBeNull();
      expect(screen.queryByRole("button", { name: "Opslaan" })).toBeNull();
    });

    it("a spot that closed meanwhile (409 NO_FOLLOW_UP) says so, with no 'Niet opgeslagen · Opnieuw' line, and the segment goes back", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? Promise.resolve(json({ code: "NO_FOLLOW_UP" }, 409)) : fn(p, init))));
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      expect(await screen.findByText("Je meldde hier vandaag niets. Hieronder je eerdere keren.", { selector: ".v3-problem" })).toBeInTheDocument();
      expect(document.querySelector(".v4-saved")?.textContent).toBe("");
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
    });

    it("a failed save reverts the segment and says 'Niet opgeslagen · Opnieuw'; Opnieuw saves it again", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      let fail = true;
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" && fail ? Promise.resolve(json({ code: "X" }, 500)) : fn(p, init))));
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await waitFor(() => expect(document.querySelector(".v4-saved")?.textContent).toMatch(/Niet opgeslagen/));
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "false");
      fail = false;
      const reads = () => fn.mock.calls.filter((c) => c[1]?.method !== "PUT" && String(c[0]).includes("gastrocnemius-right")).length;
      const before = reads();
      await userEvent.click(within(document.querySelector(".v4-saved") as HTMLElement).getByRole("button", { name: "Opnieuw" }));
      await waitFor(() => expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true"));
      expect(document.querySelector(".v4-saved")?.textContent).toBe("");
      await waitFor(() => expect(reads()).toBe(before + 1)); // the curve and the reports follow the stored answer, also after Opnieuw
    });
  });

  it("a part with nothing open: the physio line still shows, no curve, no question", async () => {
    setActiveLang("nl");
    serve(f.morning, { "knee-left": f.healingClosed });
    render(<SpotView part="knee-left" />);
    expect(await readyH1()).toHaveTextContent("Op dit moment niet open.");
    expect(screen.getByText(/fysiotherapeut/)).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: /ernst per dag/ })).toBeNull();
    expect(screen.queryByRole("radiogroup")).toBeNull();
    expect(screen.getByText("Nog geen eerdere keren.")).toBeInTheDocument();
  });

  it("an unknown part id (400 INVALID_PART) says so", async () => {
    serve(f.morning, { nope: json({ code: "INVALID_PART" }, 400) });
    render(<SpotView part="nope" />);
    expect(await screen.findByRole("alert")).toHaveTextContent("We don't know this spot.");
  });
});

describe("Verloop (/verloop)", () => {
  it("opens with 'Jij nu, en 4 weken geleden' as a table, then week rows and day rows without a past call", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<VerloopView />);
    // v4: the lede is the facts (no grade); the table rows are band tracks: then (hollow) → now (shape), normal as band.
    expect(await readyH1()).toHaveTextContent("Je rusthartslag is lager en je had minder pijndagen dan 4 weken geleden. De rest is gelijk.");
    const table = screen.getByRole("table", { name: "Jij nu en 4 weken geleden" });
    expect(within(table).getAllByRole("row")).toHaveLength(5);
    expect(within(table).getAllByRole("rowheader").map((r) => r.textContent?.replace(/\u00a0/g, " "))).toEqual(["Rusthartslag", "HRV", "VO2 max", "Slaap", "Pijndagen"]);
    expect(table.querySelectorAll(".v4-track")).toHaveLength(5);
    // Pain days have no band; the others draw their normal.
    expect(Array.from(table.querySelectorAll(".v4-srow")).map((r) => r.querySelector(".v4-tr-band") !== null)).toEqual([true, true, true, true, false]);
    expect(container.textContent).not.toMatch(/beter|fitter/);
    expect(within(container.querySelector(".v3-weeks") as HTMLElement).getAllByRole("listitem")[0]).toHaveTextContent(/Deze week.*Je bouwt op.*3 van 6 ochtenden hersteld.*2 keer kort geslapen/);
    const days = within(container.querySelector(".v3-days") as HTMLElement).getAllByRole("link");
    expect(days).toHaveLength(7);
    expect(days[0]).toHaveAttribute("href", `/day?date=${f.DATE}`);
    expect(container.querySelector(".v3-days .v3-stair")).toBeNull();
    expect(await within(days[1]).findByText(/^gereedheid \d+$/)).toBeInTheDocument();
  });
});

describe("glyphs and the mark", () => {
  it("the stair: one connected staircase, filled up to the step, outline only at 0, always labelled", () => {
    const { container, rerender } = render(<StairGlyph step={3} label="Advies: Gewone dag, stap 3 van 4" />);
    expect(container.querySelectorAll("path")).toHaveLength(2);
    expect(screen.getByRole("img", { name: "Advies: Gewone dag, stap 3 van 4" })).toBeInTheDocument();
    rerender(<StairGlyph step={0} label="Advies: Advies volgt" />);
    expect(container.querySelectorAll("path")).toHaveLength(1);
    expect(container.querySelector(".v3-stair-base")).not.toBeNull();
  });

  it("the Vandaag tab icon is the cairn, filled when selected and an outline when not; the brand is the decorative mark beside a text-only wordmark (v4 D22, brand README)", () => {
    nav.pathname = "/";
    const { container, unmount } = render(<AppShell>x</AppShell>);
    const today = screen.getByRole("link", { name: "Today" });
    expect(today.querySelector("svg.cairn")).toHaveAttribute("fill", "currentColor");
    expect(container.querySelector(".ui-brand")).toHaveTextContent("OpenCoach");
    expect(container.querySelector(".ui-brand svg")).toBeNull();
    expect(container.querySelector(".ui-brandrow > svg.oc-mark")).toHaveAttribute("aria-hidden", "true");
    unmount();
    nav.pathname = "/verloop";
    render(<AppShell>x</AppShell>);
    const notCurrent = screen.getByRole("link", { name: "Today" }).querySelector("svg.cairn");
    expect(notCurrent).toHaveAttribute("fill", "none");
    expect(notCurrent).toHaveAttribute("stroke-width", "1.6");
  });
});
