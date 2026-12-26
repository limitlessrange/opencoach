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
import { drawn } from "../drawnRange";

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
    expect(container.querySelector(".v3-thr > span.v3-on")).toHaveTextContent(drawn("50–74 · Gewone dag"));
    // three bars and then their three words, so the words can stand under each other below the whole bar (#318); the dot is on the lit bar
    expect(Array.from(container.querySelector(".v3-thr")?.children ?? []).map((e) => e.tagName)).toEqual(["I", "I", "I", "SPAN", "SPAN", "SPAN"]);
    expect(container.querySelector(".v3-thr > i.v3-on > .v3-thr-dot")).not.toBeNull();
    expect(screen.getByText(/geeft/).closest("p")).toHaveTextContent("66 geeft Gewone dag. Twee signalen maken het Rustige dag.");
    expect(container.textContent).not.toMatch(/Matig/);
    expect(screen.getByRole("heading", { name: /Herstel\s· Nog bezig/ })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /Slaap & stress\s· Korte slaap/ })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /Presteren\s· Je bouwt op/ })).toBeInTheDocument();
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

  // BL-268: the subject is the Vandaag card's (mark, then the question as its own text); the caption is its own line under it.
  it("the question is a subject line with no severity mark and the card's caption on its own line under it (checkin.spotQ)", async () => {
    setActiveLang("nl");
    serve(f.morning, { "gastrocnemius-right": f.healingCalf });
    const { container } = render(<SpotView part="gastrocnemius-right" />);
    await readyH1();
    const q = await waitFor(() => {
      const el = container.querySelector<HTMLElement>("#v3-spot-q");
      expect(el).not.toBeNull();
      return el as HTMLElement;
    });
    expect(q).toHaveClass("v4-q-h");
    expect(q.querySelector(".sev")).toBeNull(); // the eyebrow has the mark, the question none (as in the app)
    expect(q.querySelector(".v3-spot-q-t")).toHaveTextContent(/^Hoe is je .+ vandaag\?$/);
    expect(q).not.toHaveTextContent("Vergeleken met gisteren");
    const caption = q.nextElementSibling as HTMLElement;
    expect(caption).toHaveClass("v4-q-sub");
    expect(caption.textContent).toBe("Vergeleken met gisteren?");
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
      expect(document.querySelector(".v3-foot")).toHaveTextContent("Je antwoord geldt ook op Vandaag. Tik een ander om het te wijzigen.");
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

    it("refused for good (409 NO_FOLLOW_UP): the refused sentence under the track, no Opnieuw, no closing sentence, the segment goes back, no re-read of the page; the next visit is without it", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? Promise.resolve(json({ code: "NO_FOLLOW_UP" }, 409)) : fn(p, init))));
      const page = render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      const reads = () => fn.mock.calls.filter((c) => c[1]?.method !== "PUT" && String(c[0]).includes("healing")).length;
      const before = reads();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await waitFor(() => expect(document.querySelector(".v4-saved")).toHaveTextContent("Deze plek staat niet meer open, je antwoord is niet opgeslagen."));
      expect(within(document.querySelector(".v4-saved") as HTMLElement).queryByRole("button")).toBeNull();
      expect(document.querySelector(".v3-foot")).toBeNull(); // no closing sentence after a refusal
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
      expect(reads()).toBe(before);
      page.unmount();
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      expect(document.querySelector(".v4-saved")).not.toHaveTextContent("niet meer open");
      expect(document.querySelector(".v3-foot")).toHaveTextContent("Je antwoord geldt ook op Vandaag.");
    });

    it("any other 409 stays a failed save: 'Opnieuw', not the refused sentence", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? Promise.resolve(json({ code: "CONFLICT" }, 409)) : fn(p, init))));
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await waitFor(() => expect(document.querySelector(".v4-saved")).toHaveTextContent("‘Beter’ is niet opgeslagen"));
      expect(within(document.querySelector(".v4-saved") as HTMLElement).getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
      expect(document.querySelector(".v4-saved")).not.toHaveTextContent("niet meer open");
    });

    it("without a connection the line names the cause (#211)", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? Promise.reject(new TypeError("Failed to fetch")) : fn(p, init))));
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await waitFor(() => expect(document.querySelector(".v4-saved")).toHaveTextContent("‘Beter’ is niet opgeslagen: geen verbinding · Opnieuw"));
    });

    it("a failed save reverts the segment and says 'Niet opgeslagen · Opnieuw'; Opnieuw saves it again", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { "gastrocnemius-right": answeredToday("SAME") });
      let fail = true;
      // the server answers what it holds: "Beter" once that was stored (a later read of the page must not bring the old word back)
      vi.stubGlobal(
        "fetch",
        vi.fn((p: string, init?: RequestInit) => {
          if (init?.method === "PUT") return fail ? Promise.resolve(json({ code: "X" }, 500)) : fn(p, init);
          if (!fail && p === "/api/healing/gastrocnemius-right") return Promise.resolve(json(answeredToday("BETTER")));
          return fn(p, init);
        }),
      );
      render(<SpotView part="gastrocnemius-right" />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await waitFor(() => expect(document.querySelector(".v4-saved")?.textContent).toMatch(/‘Beter’ is niet opgeslagen/));
      expect(document.querySelector(".v4-saved")?.textContent).toContain(`opgeslagen${String.fromCharCode(0xa0)}· Opnieuw`); // the dot never starts a line
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "false");
      fail = false;
      const reads = () => vi.mocked(fetch).mock.calls.filter((c) => c[1]?.method !== "PUT" && String(c[0]).includes("gastrocnemius-right")).length;
      const before = reads();
      await userEvent.click(within(document.querySelector(".v4-saved") as HTMLElement).getByRole("button", { name: "Opnieuw" }));
      await waitFor(() => expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true"));
      expect(document.querySelector(".v4-saved")).toHaveTextContent("Opgeslagen · telt mee in je advies");
      await waitFor(() => expect(reads()).toBe(before + 1)); // the curve and the reports follow the stored answer, also after Opnieuw
    });
  });

  it("a part with nothing open and nothing answered today: the head stands, no curve, no question, no physio advice, no 'Wat bij jou samenvalt'; the status was read for today's answer", async () => {
    setActiveLang("nl");
    const fn = serve(f.morning, { "knee-left": f.healingClosed });
    render(<SpotView part="knee-left" />);
    const h1 = await readyH1();
    expect(h1).toHaveTextContent("Op dit moment niet open.");
    expect(h1).not.toHaveTextContent("Eerdere keren zie je hieronder."); // no earlier times
    expect(screen.queryByText(/fysiotherapeut/)).toBeNull();
    expect(screen.queryByRole("heading", { name: "Wat bij jou samenvalt" })).toBeNull();
    expect(screen.queryByRole("img", { name: /ernst per dag/ })).toBeNull();
    expect(screen.queryByRole("radiogroup")).toBeNull();
    expect(screen.getByText("Nog geen eerdere keren.")).toBeInTheDocument();
    expect(fn.mock.calls.some((c) => c[0] === "/api/status")).toBe(true);
  });

  it("#318: the healing chart: today's day is never one of the days a narrow drawing leaves out, the axis words stand outside it, and its two tags also stand in the line below it", async () => {
    setActiveLang("nl");
    serve(f.morning, { "gastrocnemius-right": { ...f.healingCalf, open: { ...f.calf, answeredToday: false }, usual: { low: 5, median: 5, high: 6, episodes: 3 } } });
    const { container } = render(<SpotView part="gastrocnemius-right" />);
    await readyH1();
    const days = Array.from(container.querySelectorAll(".v3-curve-x"));
    const today = days.findIndex((d) => d.hasAttribute("data-today"));
    expect(today).toBeGreaterThan(0);
    days.forEach((d, i) => expect(d.hasAttribute("data-between"), `day ${d.textContent}`).toBe((i - today) % 2 !== 0));
    expect(container.querySelector(".v3-curve")?.textContent).not.toContain("dagen sinds het begin");
    expect(Array.from(container.querySelectorAll(".v3-curve-tag")).map((e) => e.textContent)).toEqual(["meestal weg", "vandaag?"]);
    expect(Array.from(container.querySelectorAll(".v3-curve-key > span")).map((e) => e.textContent)).toEqual(["meestal weg", "vandaag?"]);
    // on a narrow drawing the tags are gone, also for a screen reader: there the line is the only place that says them
    expect(container.querySelector(".v3-curve-key")?.closest("[aria-hidden]")).toBeNull();
  });

  // BL-263 (v5 §13.5 "The spot page"): the question stays for the rest of the day, "Weg" too; a closed spot keeps its panel.
  describe("BL-263: the question stays after an answer, also after 'Weg'", () => {
    const NB = String.fromCharCode(0xa0);
    const PART = "gastrocnemius-right";
    const closedWithPast: Healing = { ...f.healingClosed, part: PART, past: f.healingCalf.past };
    const answeredGone = (s: Status): Status => ({ ...s, verdict: { ...s.verdict, checkin: { done: true, energy: 3, spotAnswers: [{ part: PART, answer: "GONE" }] } } });
    const answeredToday = (answer: "BETTER" | "SAME" | "WORSE" | "GONE"): Healing => ({
      ...f.healingCalf,
      open: { ...f.calf, answeredToday: true, days: [...f.calf.days.slice(0, -1), { ...f.calf.days[f.calf.days.length - 1], answer }] },
    });
    const day1 = (): Healing => ({ ...f.healingCalf, open: { ...f.calf, since: f.morning.date, day: 1, answeredToday: false } });
    /** The earlier-times aside, exact (a text matcher would fold the no-break spaces). */
    const aside = () => document.querySelector("#v3-past-h")?.nextElementSibling?.textContent;
    const statusReads = (fn: ReturnType<typeof serve>) => fn.mock.calls.filter((c) => c[0] === "/api/status").length;

    it("a spot reported for the first time today is asked nowhere: no question, no counted link", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: day1() });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.queryByRole("radiogroup")).toBeNull();
      expect(screen.queryByText("Vergeleken met gisteren?")).toBeNull();
    });

    it("a day-1 spot with an answer of today (the status says so) is asked: today's answer is selected", async () => {
      setActiveLang("nl");
      const open = { ...f.calf, since: f.morning.date, day: 1, answeredToday: true, days: [{ ...f.calf.days[f.calf.days.length - 1], answer: "SAME" as const }] };
      serve(f.morning, { [PART]: { ...f.healingCalf, open } });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
    });

    it("the stored answer shows '✓ Opgeslagen · telt mee in je advies' and the closing sentence with 'Tik een ander'; before any answer only 'Je antwoord geldt ook op Vandaag.'", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: f.healingCalf });
      render(<SpotView part={PART} />);
      await readyH1();
      const line = () => document.querySelector(".v4-saved") as HTMLElement;
      expect(line().textContent).toBe(""); // its room is reserved (class), nothing said yet
      expect(line()).toHaveClass("v4-saved-keep");
      expect(document.querySelector(".v3-foot")?.textContent).toBe("Je antwoord geldt ook op Vandaag.");
      await userEvent.click(screen.getByRole("radio", { name: "Slechter" }));
      await waitFor(() => expect(line()).toHaveTextContent("Opgeslagen · telt mee in je advies"));
      expect(line().querySelector(".v4-tick")).not.toBeNull();
      expect(document.querySelector(".v3-foot")?.textContent).toBe("Je antwoord geldt ook op Vandaag. Tik een ander om het te wijzigen.");
    });

    it("'Weg': the page reads again, the spot is closed, and the question stays with 'Weg' selected and its stored line; the head says it is not open", async () => {
      setActiveLang("nl");
      const state = { closed: false };
      const fn = serve(f.morning, { [PART]: f.healingCalf });
      vi.stubGlobal(
        "fetch",
        vi.fn((p: string, init?: RequestInit) => {
          if (init?.method === "PUT") {
            state.closed = true;
            return fn(p, init);
          }
          if (state.closed && p === `/api/healing/${PART}`) return Promise.resolve(json(closedWithPast));
          return fn(p, init);
        }),
      );
      render(<SpotView part={PART} />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Weg" }));
      await waitFor(() => expect(document.querySelector("[data-open=false]")).not.toBeNull());
      const h1 = screen.getByRole("heading", { level: 1 });
      expect(h1.textContent?.replace(/ /g, " ")).toBe("Op dit moment niet open. Eerdere keren zie je hieronder.");
      expect(screen.getByRole("radio", { name: "Weg" })).toHaveAttribute("aria-checked", "true");
      expect(document.querySelector(".v4-saved")).toHaveTextContent("Opgeslagen · telt mee in je advies");
      expect(document.querySelector(".v3-eyebrow2")?.querySelector(".sev")).toBeNull(); // no mark on a closed spot
      expect(document.querySelector(".v3-eyebrow2")?.textContent).not.toContain("·"); // no kind, no day: the name only
      expect(screen.queryByRole("img", { name: /ernst per dag/ })).toBeNull();
      expect(screen.queryByText(/fysiotherapeut/)).toBeNull();
      expect(screen.queryByRole("heading", { name: "Wat bij jou samenvalt" })).toBeNull();
      // the queue held the answer: no status read was needed
      expect(statusReads(fn)).toBe(0);
      // the aside: "{n} keer" with a no-break space, without "daarom 'meestal'"
      expect(aside()).toBe(`3${NB}keer`);
      expect(document.body.textContent).not.toContain("meestal’");
    });

    it("§13.5 Opnieuw on the spot page: it stays in place and cannot be used while it sends; failed again = it keeps the focus; stored = the focus goes to the selected word", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { [PART]: answeredToday("SAME") });
      const puts: ((r: Response) => void)[] = [];
      vi.stubGlobal(
        "fetch",
        vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? new Promise<Response>((res) => puts.push(res)) : fn(p, init))),
      );
      render(<SpotView part={PART} />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await act(async () => puts[0](json({ code: "X" }, 500)));
      const line = () => document.querySelector(".v4-saved") as HTMLElement;
      const retry = await within(line()).findByRole("button", { name: "Opnieuw" });
      retry.focus();
      await userEvent.click(retry);
      expect(puts).toHaveLength(2);
      const sending = within(line()).getByRole("button", { name: "Opnieuw" });
      expect(sending).toBe(retry); // the same button, in place
      expect(sending).toHaveAttribute("aria-disabled", "true");
      await userEvent.click(sending); // not usable while it sends
      expect(puts).toHaveLength(2);
      await act(async () => puts[1](json({ code: "X" }, 500)));
      await waitFor(() => expect(within(line()).getByRole("button", { name: "Opnieuw" })).not.toHaveAttribute("aria-disabled"));
      expect(within(line()).getByRole("button", { name: "Opnieuw" })).toHaveFocus(); // failed again: it keeps the focus
      await userEvent.click(within(line()).getByRole("button", { name: "Opnieuw" }));
      await act(async () => puts[2](json({ date: f.DATE, part: PART, answer: "BETTER" })));
      await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen/));
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveFocus();
    });

    it("§13.5 Opnieuw on the spot page: the focus is not pulled back when it moved to another control while the retry was under way", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { [PART]: answeredToday("SAME") });
      const puts: ((r: Response) => void)[] = [];
      vi.stubGlobal(
        "fetch",
        vi.fn((p: string, init?: RequestInit) => (init?.method === "PUT" ? new Promise<Response>((res) => puts.push(res)) : fn(p, init))),
      );
      render(<SpotView part={PART} />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Beter" }));
      await act(async () => puts[0](json({ code: "X" }, 500)));
      await userEvent.click(await within(document.querySelector(".v4-saved") as HTMLElement).findByRole("button", { name: "Opnieuw" }));
      screen.getByRole("radio", { name: "Slechter" }).focus();
      await act(async () => puts[1](json({ date: f.DATE, part: PART, answer: "BETTER" })));
      await waitFor(() => expect(document.querySelector(".v4-saved")).toHaveTextContent(/^Opgeslagen/));
      expect(screen.getByRole("radio", { name: "Slechter" })).toHaveFocus();
    });

    it("a spot that is not open has no 'Wat helpt' and no strength line, and its suggestions are not even read; an open one has them", async () => {
      setActiveLang("nl");
      const held = { exerciseKey: "SQUAT.GOBLET_SQUAT", stayKg: 16, adviceId: "HOLD:SQUAT.GOBLET_SQUAT:1" };
      const suggestions = { open: true, spot: { mode: "GENTLE", physio: false, exercises: [] }, held: [held] };
      const withHelp = (healing: Healing) => {
        const fn = serve(f.morning, { [PART]: healing });
        vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (p === `/api/body/suggestions/${PART}` ? Promise.resolve(json(suggestions)) : fn(p, init))));
        return () => vi.mocked(fetch).mock.calls.filter((c) => c[0] === `/api/body/suggestions/${PART}`).length;
      };
      const closedReads = withHelp(closedWithPast);
      const first = render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.queryByRole("heading", { name: "Wat helpt" })).toBeNull();
      expect(screen.queryByText("Kracht: voor nu niet zwaarder")).toBeNull();
      expect(closedReads()).toBe(0);
      first.unmount();
      const openReads = withHelp(f.healingCalf);
      render(<SpotView part={PART} />);
      await readyH1();
      expect(await screen.findByRole("heading", { name: "Wat helpt" })).toBeInTheDocument();
      expect(await screen.findByText("Kracht: voor nu niet zwaarder")).toBeInTheDocument();
      expect(openReads()).toBe(1);
    });

    it("the open page's aside keeps 'daarom ‘meestal’' with its no-break spaces", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: f.healingCalf });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(aside()).toBe(`3${NB}keer${NB}· daarom${NB}‘meestal’`);
    });

    it("a closed spot opened later in the day: the status holds its answer 'Weg', so the question is asked (the web-only status read)", async () => {
      setActiveLang("nl");
      const fn = serve(answeredGone(f.morning), { [PART]: closedWithPast });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(await screen.findByRole("radio", { name: "Weg" })).toHaveAttribute("aria-checked", "true");
      expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Op dit moment niet open.");
      expect(document.querySelector(".v4-saved")).toHaveTextContent("Opgeslagen · telt mee in je advies");
      expect(statusReads(fn)).toBe(1);
    });

    it("a closed spot with patterns keeps 'Wat bij jou samenvalt' but never the physiotherapist advice", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: { ...closedWithPast, patterns: f.healingCalf.patterns } });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.getByRole("heading", { name: "Wat bij jou samenvalt" })).toBeInTheDocument();
      expect(screen.getByText("Na basketbal meld je vaker ‘slechter’.")).toBeInTheDocument();
      expect(screen.queryByText(/fysiotherapeut/)).toBeNull();
    });

    it("the status read fails: no question, the head stands", async () => {
      setActiveLang("nl");
      const fn = serve(f.morning, { [PART]: closedWithPast });
      vi.stubGlobal("fetch", vi.fn((p: string, init?: RequestInit) => (p === "/api/status" ? Promise.reject(new TypeError("offline")) : fn(p, init))));
      render(<SpotView part={PART} />);
      expect(await readyH1()).toHaveTextContent("Op dit moment niet open. Eerdere keren zie je hieronder.");
      expect(screen.queryByRole("radiogroup")).toBeNull();
    });

    it("a closed spot whose status holds no answer of it has no question", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: closedWithPast });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.queryByRole("radiogroup")).toBeNull();
    });

    it("the queue holds an answer of the spot (held): the closed page asks it without reading the status", async () => {
      setActiveLang("nl");
      serve(f.morning, { [PART]: f.healingCalf });
      const first = render(<SpotView part={PART} />);
      await readyH1();
      await userEvent.click(screen.getByRole("radio", { name: "Zelfde" }));
      first.unmount();
      const closing = serve(f.morning, { [PART]: closedWithPast });
      render(<SpotView part={PART} />);
      await readyH1();
      expect(screen.getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "true");
      expect(statusReads(closing)).toBe(0);
    });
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
