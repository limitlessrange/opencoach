// Batch 5 / B23: ADR 0014 S8c (the BEHIND lead under a call that allows training names the metric, the advice carries
// the caution) and S9a (the because line is one link to its first mover's page). Words: docs/design/v3/system.md §9.2.
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { DomainView } from "@/components/status/DomainView";
import { TodayView } from "@/components/status/TodayView";
import type { CallReason, RecoveryMetric, Status } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { becauseHref, becauseLine, becauseSpoken, plain, sentence1, sentence2, spokenVerdict } from "@/lib/status";
import * as f from "../fixtures/status";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => nav.pathname,
  useSearchParams: () => new URLSearchParams(),
}));

const nl = dictionaries.nl.status;
const en = dictionaries.en.status;
const n = (s: string) => s.replace(/ /g, " ");
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

const originalScrollIntoView = Element.prototype.scrollIntoView;
beforeEach(openToday);
afterEach(() => {
  vi.unstubAllGlobals();
  window.location.hash = "";
  Element.prototype.scrollIntoView = originalScrollIntoView; // the tests below replace it with a mock
});

/** behind-normal with the far-off flags set to exactly `far` (those metrics are also off) and a level. */
function behind(far: RecoveryMetric[], level: "NORMAL" | "GO" | "EASY" | "REST" = "NORMAL", off: RecoveryMetric[] = far): Status {
  const base = f.behindNormal;
  return {
    ...base,
    verdict: { ...base.verdict, call: { ...base.verdict.call, level } },
    recovery: {
      ...base.recovery,
      metrics: base.recovery.metrics.map((m) => ({ ...m, off: off.includes(m.metric) || far.includes(m.metric), farOff: far.includes(m.metric) })),
    },
  };
}
const reason = (metric: CallReason["metric"]): CallReason => ({ code: "SIGN_WORSE", effect: "LIMITS", cap: "EASY", metric, value: 1, usual: 2, delta: -1 });
const because = (...r: CallReason[]): Status => ({ ...f.morning, verdict: { ...f.morning.verdict, because: r } });

describe("B23 S8c: the BEHIND lead under a call that allows training", () => {
  it("a far-off HRV under a normal call names the metric and keeps the caution in the advice", () => {
    const s = behind(["HRV"]);
    expect(sentence1(nl, s)).toBe("Je HRV ligt vandaag flink onder je normaal.");
    expect(sentence1(en, s)).toBe("Your HRV is well below your normal today.");
    expect(sentence2(nl, s, false)).toBe("Je kunt gewoon trainen; houd het rustig als het zwaar voelt.");
    expect(sentence2(en, s, false)).toBe("You can train as usual; keep it easy if it feels hard.");
  });

  it("a far-off resting heart rate under a go call names it", () => {
    const s = behind(["RESTING_HR"], "GO");
    expect(sentence1(nl, s)).toBe("Je rusthartslag ligt vandaag flink boven je normaal.");
    expect(sentence1(en, s)).toBe("Your resting heart rate is well above your normal today.");
    expect(sentence2(nl, s, true)).toBe("Train zoals gepland; houd het rustig als het zwaar voelt.");
  });

  it("a far-off Body Battery names it", () => {
    const s = behind(["BODY_BATTERY_AT_WAKE"]);
    expect(sentence1(nl, s)).toBe("Je Body Battery ligt vandaag flink onder je normaal.");
    expect(sentence1(en, s)).toBe("Your Body Battery is well below your normal today.");
  });

  it("the first far-off metric wins in the served order", () => {
    expect(sentence1(nl, behind(["HRV", "RESTING_HR"]))).toBe("Je HRV ligt vandaag flink onder je normaal.");
    expect(sentence1(nl, behind(["RESTING_HR", "BODY_BATTERY_AT_WAKE"]))).toBe("Je rusthartslag ligt vandaag flink boven je normaal.");
    expect(sentence1(nl, behind(["HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE"]))).toBe("Je HRV ligt vandaag flink onder je normaal.");
  });

  it("all three off without a far-off metric names all three", () => {
    const s = behind([], "NORMAL", ["HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE"]);
    // ADR 0014 S32: "normaal" is the 28-day range; off can also mean only worse than the last 7 days, so the words say "minder goed"
    expect(sentence1(nl, s)).toBe("HRV, rusthartslag en Body Battery zijn vandaag alle drie minder goed.");
    expect(sentence1(en, s)).toBe("HRV, resting heart rate and Body Battery are all worse today.");
  });

  it("a served BEHIND with neither a far-off metric nor all three keeps its own sentence", () => {
    expect(sentence1(nl, behind([], "NORMAL", ["HRV"]))).toBe("Je herstel loopt achter.");
  });

  it("under an easy or rest call the behind lead keeps its own sentence", () => {
    for (const level of ["EASY", "REST"] as const) {
      const s = behind(["HRV"], level);
      expect(sentence1(nl, s)).toBe("Je herstel loopt achter.");
      expect(sentence1(en, s)).toBe("Your recovery is behind.");
      expect(sentence2(nl, s, true)).not.toMatch(/houd het rustig/);
    }
    expect(sentence2(nl, behind(["HRV"], "EASY"), true)).toBe("Beweeg vandaag licht.");
    expect(sentence2(nl, behind(["HRV"], "REST"), true)).toBe("Rust is vandaag je training.");
  });

  it("the caution names the plan only when today has a planned session", () => {
    const s = behind(["HRV"]);
    expect(sentence2(nl, s, true)).toBe("Train zoals gepland; houd het rustig als het zwaar voelt.");
    expect(sentence2(nl, s, false)).toBe("Je kunt gewoon trainen; houd het rustig als het zwaar voelt.");
    expect(sentence2(en, s, true)).toBe("Train as planned; keep it easy if it feels hard.");
    expect(sentence2(en, s, false)).toBe("You can train as usual; keep it easy if it feels hard.");
  });

  it("the night-pending branch of the advice keeps its words under a behind lead", () => {
    const s: Status = { ...behind(["HRV"]), night: { status: "PENDING", expectedAround: null, expectedBasis: 0 } };
    expect(sentence2(nl, s, true)).toBe("Doe vandaag wat goed voelt.");
  });

  it("the spoken verdict carries the new sentences", () => {
    setActiveLang("nl");
    const spoken = n(spokenVerdict(nl, behind(["HRV"]), null, false));
    expect(spoken).toContain("Je HRV ligt vandaag flink onder je normaal. Je kunt gewoon trainen; houd het rustig als het zwaar voelt.");
  });

  it("states the copy rules: today, never tonight; no grade words", () => {
    for (const t of [nl, en]) {
      const all = [...Object.values(t.lead.behindFar), t.lead.behindAll, t.act.behindPlanned, t.act.behindNoPlan].join(" ");
      expect(all).not.toMatch(/vannacht|tonight|last night/i);
    }
  });
});

describe("B23 S9a: the because line is one link to the first mover's page", () => {
  it("a recovery mover links to Herstel at that metric", () => {
    expect(becauseHref(because(reason("HRV")))).toBe("/herstel#herstel-hrv");
    expect(becauseHref(because(reason("RESTING_HR")))).toBe("/herstel#herstel-rhr");
    expect(becauseHref(because(reason("BODY_BATTERY_AT_WAKE")))).toBe("/herstel#herstel-bb");
  });

  it("the first mover decides, also when a second one is named", () => {
    expect(becauseHref(because(reason("RESTING_HR"), reason("HRV")))).toBe("/herstel#herstel-rhr");
    expect(becauseHref(f.morning)).toBe("/herstel#herstel-hrv"); // HRV first, hard basketball second
  });

  it("a sleep mover links to Slaap", () => {
    expect(becauseHref(because(reason("SLEEP_DURATION")))).toBe("/slaap");
    expect(becauseHref(because(reason("SLEEP_SCORE")))).toBe("/slaap");
  });

  it("a load mover links to Presteren", () => {
    expect(becauseHref(because({ code: "HARD_YESTERDAY", effect: "LIMITS", cap: "EASY", typeKey: "running" }))).toBe("/presteren");
    expect(becauseHref(because({ code: "LOAD_HIGH", effect: "LIMITS", cap: "EASY" }))).toBe("/presteren");
    expect(becauseHref(because({ code: "WEEK_CAREFUL", effect: "LIMITS", cap: "EASY" }))).toBe("/presteren");
  });

  it("a complaint links to its spot page", () => {
    const s = because({ code: "COMPLAINT", effect: "LIMITS", cap: "EASY", part: "knee-left", severity: "MILD", kind: "SORE" });
    expect(becauseHref(s)).toBe("/body/knee-left");
  });

  it("an energy mover or a state sentence is no link", () => {
    expect(becauseHref(f.feelLower)).toBeNull();
    // ENERGY_LOW first: no link even though a second mover has a page
    expect(becauseHref(because({ code: "ENERGY_LOW", effect: "LIMITS", cap: "EASY", energy: 1 }, reason("HRV")))).toBeNull();
    expect(becauseHref(because())).toBeNull();
    for (const s of [f.nightPending, f.nightMissing, f.learning, f.evening, f.afterSession]) expect(becauseHref(s)).toBeNull();
  });

  it("a reason the line does not name is skipped when finding the first mover", () => {
    const readiness: CallReason = { code: "READINESS", effect: "LIMITS", cap: null, score: 66, band: "MODERATE" };
    expect(becauseHref(because(readiness, reason("RESTING_HR")))).toBe("/herstel#herstel-rhr");
  });

  it("the link's spoken label is the line and the page it opens", () => {
    setActiveLang("nl");
    expect(becauseSpoken(nl, f.behindNormal)).toBe("Vooral door lagere HRV. Opent Herstel.");
    expect(becauseSpoken(nl, because(reason("SLEEP_DURATION")))).toBe("Vooral door korte slaap. Opent Slaap en stress.");
    expect(becauseSpoken(nl, because({ code: "LOAD_HIGH", effect: "LIMITS", cap: "EASY" }))).toBe("Vooral door veel belasting deze week. Opent Presteren.");
    const knee = because({ code: "COMPLAINT", effect: "LIMITS", cap: "EASY", part: "knee-left", severity: "MILD", kind: "SORE" });
    expect(n(becauseSpoken(nl, knee))).toMatch(/Opent Linker.*knie\.$/);
    expect(becauseSpoken(nl, f.feelLower)).toBe(plain(becauseLine(nl, f.feelLower)));
    setActiveLang("en");
    expect(becauseSpoken(en, f.behindNormal)).toBe("Mostly because of lower HRV. Opens Recovery.");
  });

  it("Vandaag draws the line as one link with a hidden chevron, 44 px target class", async () => {
    setActiveLang("nl");
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => Promise.resolve(path === "/api/status" ? json(f.behindNormal) : path === "/api/home" ? json(f.homeFor(f.behindNormal)) : json({ code: "NOT_MOCKED" }, 404))),
    );
    const { container } = render(<TodayView />);
    // the headline names the far-off HRV, so the hero has no line (S31.2) and the why card keeps "Vooral door ..." (S31.5)
    const link = await screen.findByRole("link", { name: "Vooral door lagere HRV. Opent Herstel." });
    expect(container.querySelector(".v5-reason")).toBeNull();
    expect(link).toHaveAttribute("href", "/herstel#herstel-hrv");
    expect(link).toHaveClass("v3-because-link");
    expect(link.querySelector(".v3-because-go")).toHaveAttribute("aria-hidden", "true");
    expect(n(link.querySelector(".v3-because-go")?.textContent ?? "")).toBe(" ›");
    expect(container.querySelectorAll(".v3-because a")).toHaveLength(1);
    // the lead is not a link and reads as the new sentences
    const h1 = screen.getByRole("heading", { level: 1 });
    expect(h1.querySelector("a")).toBeNull();
    expect(n(h1.textContent ?? "")).toBe("Je HRV ligt vandaag flink onder je normaal. Je kunt gewoon trainen; houd het rustig als het zwaar voelt.");
  });

  it("a state sentence in the because slot stays plain text", async () => {
    setActiveLang("nl");
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => Promise.resolve(path === "/api/status" ? json(f.feelLower) : path === "/api/home" ? json(f.homeFor(f.feelLower)) : json({ code: "NOT_MOCKED" }, 404))),
    );
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".v3-because")).toHaveTextContent("Je cijfers zien er goed uit");
    expect(container.querySelectorAll(".v3-because a")).toHaveLength(0);
  });
});

describe("B23 S9a: Herstel opened at a metric", () => {
  function serveRecovery() {
    const s = f.behindNormal;
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => {
        if (path === "/api/status") return Promise.resolve(json(s));
        if (path.startsWith("/api/history")) {
          const days = s.performing.days.slice(-7).map((d, i) => ({ date: d.date, readinessScore: 60 + i, readinessBand: "MODERATE", readinessStatus: "OK", sleepScore: null, sleepSeconds: null, hrv: 50 + i, restingHr: null, bodyBatteryAtWake: null, loadRatio: null }));
          return Promise.resolve(json({ from: days[0].date, to: s.date, days, bands: {} }));
        }
        return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
      }),
    );
  }

  it("opening Herstel at a metric scrolls to and focuses that card", async () => {
    setActiveLang("nl");
    serveRecovery();
    window.location.hash = "#herstel-rhr";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(document.getElementById("herstel-rhr")).not.toBeNull());
    await waitFor(() => expect(document.activeElement).toBe(document.getElementById("herstel-rhr")));
    expect(document.getElementById("herstel-rhr")).toHaveAttribute("tabindex", "-1");
    expect(scroll).toHaveBeenCalledTimes(1);
    expect(scroll.mock.instances[0]).toBe(document.getElementById("herstel-rhr"));
    expect(scroll).toHaveBeenCalledWith(expect.objectContaining({ behavior: "smooth" }));
    // all three cards carry their anchor
    for (const id of ["herstel-hrv", "herstel-rhr", "herstel-bb"]) expect(document.getElementById(id)).not.toBeNull();
  });

  it("focuses and scrolls once per page: a range change does not pull focus back to the card", async () => {
    setActiveLang("nl");
    serveRecovery();
    window.location.hash = "#herstel-rhr";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(document.activeElement).toBe(document.getElementById("herstel-rhr")));
    expect(scroll).toHaveBeenCalledTimes(1);
    const range = screen.getAllByRole("radio").find((r) => r.getAttribute("aria-checked") === "false") as HTMLElement;
    range.focus();
    fireEvent.click(range);
    await waitFor(() => expect(range).toHaveAttribute("aria-checked", "true"));
    await waitFor(() => expect(document.getElementById("herstel-rhr")).not.toBeNull());
    expect(document.activeElement).toBe(range);
    expect(scroll).toHaveBeenCalledTimes(1);
  });

  it("a malformed hash does not crash the page", async () => {
    setActiveLang("nl");
    serveRecovery();
    window.location.hash = "#herstel-%E0%A4%A";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(document.getElementById("herstel-hrv")).not.toBeNull());
    expect(scroll).not.toHaveBeenCalled();
  });

  it("scrolls instantly under prefers-reduced-motion", async () => {
    setActiveLang("nl");
    serveRecovery();
    window.location.hash = "#herstel-bb";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q.includes("reduce"), media: q, addEventListener: vi.fn(), removeEventListener: vi.fn() }));
    render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(document.activeElement).toBe(document.getElementById("herstel-bb")));
    expect(scroll).toHaveBeenCalledWith(expect.objectContaining({ behavior: "auto" }));
  });

  it("without a hash nothing is scrolled or focused", async () => {
    setActiveLang("nl");
    serveRecovery();
    window.location.hash = "";
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(document.getElementById("herstel-hrv")).not.toBeNull());
    expect(scroll).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(document.body);
  });
});
