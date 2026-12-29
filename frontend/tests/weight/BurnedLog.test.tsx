// "Is this day complete?" (design D98 docs/design/v4/burned-eaten.md section 8; ADR 0022 F38): the state table, the failure modes and
// acceptance 10 to 15, on small hand-made answers (the server-made fixture of the section is a separate copy test).
import { readFileSync } from "node:fs";
import { act, render, renderHook, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useDayLog } from "@/components/weight/useDayLog";
import { useHistory } from "@/components/weight/useHistory";
import { WeightView } from "@/components/weight/WeightView";
import { HISTORY_TIMEOUT_MS, type TargetHistory, type TargetHistoryDay } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, json, pageWidth, plain, serve } from "../food/fixtures";
import { profile, weight } from "../week/fixtures";
import { ADR_SAID, TOOLS_SAID, burnedAnswer, patchDay, saidAnswer } from "./burnedFixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

type Out = Response | Error | Promise<Response>;
const settleOut = (r: Out): Promise<Response> => Promise.resolve(r).then((x) => (x instanceof Error ? Promise.reject(x) : x));
const noContent = () => new Response(null, { status: 204 });

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

/** History reads and PUTs of a day under the test's control; every other route is a plain stub. */
function harness(hist: (n: number) => Out, put: (n: number) => Out = noContent) {
  const inner = serve({ "GET /api/weight": json(weight()), "GET /api/coach/profile": json(profile()), "GET /api/food": json(day()) });
  const puts: { date: string; body: unknown }[] = [];
  let reads = 0;
  vi.stubGlobal("fetch", (path: string, init?: RequestInit) => {
    if (path.startsWith("/api/food/target/history")) return settleOut(hist(reads++));
    const m = /^\/api\/food\/days\/([\d-]+)$/.exec(path);
    if (m && init?.method === "PUT") {
      puts.push({ date: m[1], body: JSON.parse(String(init.body)) });
      return settleOut(put(puts.length - 1));
    }
    return inner(path, init);
  });
  return { puts, reads: () => reads };
}
const answer = (h: TargetHistory) => () => json(h);
/** A promise a test settles by hand. */
const gate = () => {
  let release: () => void = () => undefined;
  const p = new Promise<void>((r) => (release = r));
  return { p, release: () => act(async () => release()) };
};

const settle = () =>
  act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
async function open(h: ReturnType<typeof harness>) {
  const user = userEvent.setup();
  const view = render(<WeightView />);
  await screen.findByRole("heading", { level: 2, name: /^(Gegeten en verbrand|Eaten and burned)$/ });
  await settle();
  return { ...view, user, h };
}
const rowButton = (date: string, c: HTMLElement) => c.querySelector<HTMLButtonElement>(`button[data-date="${date}"]`);
const logButton = (date: string, c: HTMLElement) => c.querySelector<HTMLButtonElement>(`button[data-log="${date}"]`);
const dayWord = (date: string, c: HTMLElement) => plain(rowButton(date, c)?.querySelector(".be-word")?.textContent);
const block = (date: string, c: HTMLElement) => logButton(date, c)?.closest(".be-open") ?? null;
const week = (c: HTMLElement) => plain(c.querySelector(".be-label")?.textContent);
const meanOf = (c: HTMLElement) => plain(c.querySelector(".be-mean")?.textContent);
const back = () => screen.getByRole("button", { name: "Een week terug" });
const forward = () => screen.getByRole("button", { name: "Een week verder" });

const LOW_DAY: Partial<TargetHistoryDay> = { intakeKcal: 1760, complete: false, balanceKcal: null, logStatus: "LOW" };
const confirmed = (d: Partial<TargetHistoryDay> = {}): Partial<TargetHistoryDay> => ({ complete: true, logStatus: "CONFIRMED", ...d });

/** The running week (7 - 9 dec, today the 9th) with the 7th LOW and the 8th CONFIRMED. */
const running = () => patchDay(patchDay(burnedAnswer(), "2026-12-07", LOW_DAY), "2026-12-08", confirmed());
/** Server's answer after "alles ingevuld" on the 7th: its difference is the server's own number. */
const afterConfirm = () => patchDay(running(), "2026-12-07", confirmed({ intakeKcal: 1760, balanceKcal: -1030 }));

describe("a history read that never answers (#218)", () => {
  /** The network as a browser has it: a hanging request ends only when it is aborted. */
  const network = (answers: (Response | null)[]) => {
    let reads = 0;
    vi.stubGlobal("fetch", (_: string, init?: RequestInit) => {
      const a = answers[reads++] ?? null;
      return a ? Promise.resolve(a) : new Promise((_ok, fail) => init?.signal?.addEventListener("abort", () => fail(new DOMException("aborted", "AbortError"))));
    });
    return () => reads;
  };
  const wait = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

  it("ends as a failed read, and Probeer opnieuw reads again", async () => {
    vi.useFakeTimers();
    const reads = network([null, json(running())]);
    const { result } = renderHook(() => useHistory());
    await wait(HISTORY_TIMEOUT_MS - 1);
    expect(result.current.state).toBe("loading");
    await wait(1);
    expect(result.current.state).toBe("failed");
    act(() => result.current.retry());
    await wait(0);
    expect(reads()).toBe(2);
    expect(result.current.state).toBe("ready");
  });

  it("with an answer on screen the hanging read changes nothing, and the next return on a later day reads again", async () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    const reads = network([json(running()), null, json(afterConfirm())]);
    const { result } = renderHook(() => useHistory());
    await wait(0);
    expect(result.current.state).toBe("ready");
    act(() => void document.dispatchEvent(new Event("visibilitychange")));
    await wait(HISTORY_TIMEOUT_MS);
    expect(result.current.state).toBe("ready");
    act(() => void document.dispatchEvent(new Event("visibilitychange")));
    await wait(0);
    expect(reads()).toBe(3);
  });
});

describe("the server-made answer of section 8 (tools/fixtures/burned-eaten-said)", () => {
  it("the copy is the ADR fixture, byte for byte", () => {
    expect(readFileSync(TOOLS_SAID).equals(readFileSync(ADR_SAID))).toBe(true);
  });

  it("the running week: a LOW day with a burned value and a CONFIRMED day open with their line and button; the week before has MARKED, LOW without burned, and a day without intake", async () => {
    const { container, user } = await open(harness(answer(saidAnswer())));
    expect(dayWord("2026-12-07", container)).toBe("niet volledig");
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-08", container)!);
    expect(plain(block("2026-12-07", container)!.textContent)).toBe(
      "Verbrand in rust2.410 kcalVerbrand door bewegen1.675 kcalJe schreef 1.300 kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.Ik heb alles ingevuldNaar deze dag in Eten",
    );
    expect(dayWord("2026-12-08", container)).toBe("1.390 minder");
    expect(logButton("2026-12-08", container)).toHaveTextContent("Er ontbreekt nog iets");
    expect(logButton("2026-12-09", container)).toBeNull();
    await user.click(back());
    await user.click(rowButton("2026-12-03", container)!);
    await user.click(rowButton("2026-12-04", container)!);
    expect(logButton("2026-12-03", container)).toHaveTextContent("Ik heb alles ingevuld");
    expect(plain(block("2026-12-04", container)!.textContent)).toBe("Je schreef 1.100 kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.Ik heb alles ingevuldNaar deze dag in Eten");
    expect(rowButton("2026-12-05", container)).not.toBeNull(); // burned, no intake: it opens for the burned lines only
    expect(container.querySelector('button[data-log="2026-12-05"]')).toBeNull();
  });
});

describe("which days have a line and a button (design 8 table)", () => {
  it("acceptance 10: a LOW day without burnedKcal opens, has the reason and the button, and no 'Verbrand' lines", async () => {
    const h = patchDay(burnedAnswer(), "2026-12-07", { ...LOW_DAY, burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null });
    const { container, user } = await open(harness(answer(h)));
    const row = rowButton("2026-12-07", container)!;
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(row.querySelector(".be-chev svg")).not.toBeNull();
    expect(dayWord("2026-12-07", container)).toBe("niet volledig");
    await user.click(row);
    const open_ = block("2026-12-07", container)!;
    expect(plain(open_.textContent)).toBe("Je schreef 1.760 kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.Ik heb alles ingevuldNaar deze dag in Eten");
    expect(open_.querySelector(".be-part, .be-noparts")).toBeNull();
    expect(screen.getByRole("button", { name: "Ik heb alles ingevuld" })).toBeInTheDocument();
  });

  it("LOW: the kcal keep their no-break space; MARKED says what the person said and has the same button", async () => {
    const h = patchDay(running(), "2026-12-08", { complete: false, balanceKcal: null, logStatus: "MARKED" });
    const { container, user } = await open(harness(answer(h)));
    await user.click(rowButton("2026-12-07", container)!);
    expect(block("2026-12-07", container)!.querySelector(".be-logline")!.textContent).toContain("1.760\u00a0kcal op");
    await user.click(rowButton("2026-12-08", container)!);
    expect(plain(block("2026-12-08", container)!.querySelector(".be-logline")!.textContent)).toBe("Je gaf aan dat je niet alles hebt ingevuld, dus deze dag telt niet mee.");
    expect(logButton("2026-12-08", container)).toHaveTextContent("Ik heb alles ingevuld");
    expect(dayWord("2026-12-08", container)).toBe("niet volledig");
  });

  it("CONFIRMED keeps its word of section 2 and says so, with the button 'Er ontbreekt nog iets'", async () => {
    const { container, user } = await open(harness(answer(running())));
    expect(dayWord("2026-12-08", container)).toBe("230 meer");
    await user.click(rowButton("2026-12-08", container)!);
    expect(plain(block("2026-12-08", container)!.querySelector(".be-logline")!.textContent)).toBe("Je gaf aan dat alles erin staat.");
    expect(logButton("2026-12-08", container)).toHaveTextContent("Er ontbreekt nog iets");
  });

  it("ENOUGH, null and an absent logStatus have no line and no button; the order in an open day is difference, resting, active", async () => {
    const h = burnedAnswer();
    h.days = h.days.map((d) => (d.date === "2026-12-07" ? d : d.date === "2026-12-08" ? { ...d, logStatus: null } : { ...d, logStatus: undefined }));
    const { container, user } = await open(harness(answer(h)));
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-08", container)!);
    expect(container.querySelectorAll(".be-log")).toHaveLength(0);
    expect(container.querySelectorAll("button.be-logbtn")).toHaveLength(0);
    expect(container.querySelectorAll(".be-open")).toHaveLength(2); // both opened: resting and active only
  });

  it("acceptance 15: an answer without logStatus is the section of before this change (no line, plain row without a Garmin value)", async () => {
    const h = burnedAnswer();
    h.days = h.days.map((d) => {
      const rest = { ...d };
      delete rest.logStatus;
      return rest;
    });
    const { container } = await open(harness(answer(h)));
    expect(container.querySelectorAll("button.be-logbtn")).toHaveLength(0);
    // 4 Dec: eaten, complete, no burned value and no logStatus: a plain row, no button
    await userEvent.setup().click(back());
    expect(rowButton("2026-12-04", container)).toBeNull();
  });

  it("acceptance 14: today has no line and no button, whatever its logStatus", async () => {
    const h = patchDay(burnedAnswer(), "2026-12-09", { ...LOW_DAY });
    const { container, user } = await open(harness(answer(h)));
    await user.click(rowButton("2026-12-09", container)!);
    expect(block("2026-12-09", container)).toBeNull();
    expect(container.querySelector(".be-open")).not.toBeNull();
    expect(container.querySelector(".be-log")).toBeNull();
  });

  it("acceptance 14: today without a burned value is plain text even with a LOW status", async () => {
    const h = patchDay(burnedAnswer(), "2026-12-09", { ...LOW_DAY, burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null });
    const { container } = await open(harness(answer(h)));
    expect(rowButton("2026-12-09", container)).toBeNull();
  });

  it("in English", async () => {
    setActiveLang("en");
    const { container, user } = await open(harness(answer(running())));
    await user.click(rowButton("2026-12-07", container)!);
    expect(plain(block("2026-12-07", container)!.querySelector(".be-log")!.textContent)).toBe("You logged 1,760 kcal. That looks low for a whole day, so this day doesn't count.I logged everything");
    await user.click(rowButton("2026-12-08", container)!);
    expect(logButton("2026-12-08", container)).toHaveTextContent("Something is missing");
  });
});

describe("saving (design 8: acceptance 11, 12, 13)", () => {
  it("acceptance 11: the save sends {complete:true}, the row shows the server's difference, the mean and its count follow, focus stays on the same button, which now says 'Er ontbreekt nog iets'", async () => {
    // the week of 30 nov holds 12-03 MARKED (balance null); the server's new answer counts it
    const before = patchDay(burnedAnswer(), "2026-12-03", { logStatus: "MARKED" });
    const after = {
      ...patchDay(burnedAnswer(), "2026-12-03", { complete: true, logStatus: "CONFIRMED", balanceKcal: -380 }),
      weeks: burnedAnswer().weeks!.map((w) => (w.from === "2026-11-30" ? { ...w, countedDays: 5, meanBalanceKcal: -300 } : w)),
    };
    const h = harness((n) => json(n === 0 ? before : after));
    const { container, user } = await open(h);
    await user.click(back());
    expect(dayWord("2026-12-03", container)).toBe("niet volledig");
    expect(meanOf(container)).toBe("280 kcal minder gegeten dan verbrand, gemiddeld per dag over de 4 dagen die meetellen");
    await user.click(rowButton("2026-12-03", container)!);
    const button = logButton("2026-12-03", container)!;
    await user.click(button);
    await settle();
    expect(h.puts).toEqual([{ date: "2026-12-03", body: { complete: true } }]);
    expect(h.reads()).toBe(2);
    expect(dayWord("2026-12-03", container)).toBe("380 minder");
    expect(meanOf(container)).toBe("300 kcal minder gegeten dan verbrand, gemiddeld per dag over de 5 dagen die meetellen");
    expect(logButton("2026-12-03", container)).toBe(button);
    expect(button).toHaveFocus();
    expect(button).toHaveTextContent("Er ontbreekt nog iets");
    const line = container.querySelector(".be-logline")!;
    expect(line.closest(".be-logstatus")).toHaveAttribute("role", "status");
    expect(plain(line.textContent)).toBe("Je gaf aan dat alles erin staat.");
    expect(container.textContent).not.toMatch(/opgeslagen/i);
    expect(rowButton("2026-12-03", container)).toHaveAttribute("aria-expanded", "true");
  });

  it("'Er ontbreekt nog iets' sends {incomplete:true}; the row turns 'niet volledig' and the button says 'Ik heb alles ingevuld'", async () => {
    const after = patchDay(running(), "2026-12-08", { complete: false, balanceKcal: null, logStatus: "MARKED" });
    const h = harness((n) => json(n === 0 ? running() : after));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-08", container)!);
    const button = logButton("2026-12-08", container)!;
    await user.click(button);
    await settle();
    expect(h.puts).toEqual([{ date: "2026-12-08", body: { incomplete: true } }]);
    expect(dayWord("2026-12-08", container)).toBe("niet volledig");
    expect(logButton("2026-12-08", container)).toBe(button);
    expect(button).toHaveFocus();
    expect(button).toHaveTextContent("Ik heb alles ingevuld");
  });

  it("while the PUT runs: the row is unchanged and the button is busy (aria-disabled and aria-busy, never disabled), same words, focus kept", async () => {
    const g = gate();
    const h = harness(answer(running()), () => g.p.then(noContent));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    const button = logButton("2026-12-07", container)!;
    await user.click(button);
    expect(button).toHaveAttribute("aria-disabled", "true");
    expect(button).toHaveAttribute("aria-busy", "true");
    expect(button).not.toBeDisabled();
    expect(button).toHaveFocus();
    expect(button).toHaveTextContent("Ik heb alles ingevuld");
    expect(dayWord("2026-12-07", container)).toBe("niet volledig");
    await g.release();
    await settle();
  });

  it("a double tap sends one PUT", async () => {
    const g = gate();
    const h = harness(answer(running()), () => g.p.then(noContent));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    const button = logButton("2026-12-07", container)!;
    await user.dblClick(button);
    await user.click(button);
    await g.release();
    await settle();
    expect(h.puts).toHaveLength(1);
  });

  it("the button of a second open day does nothing while one saves, and is busy too", async () => {
    const g = gate();
    const h = harness(answer(running()), () => g.p.then(noContent));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-08", container)!);
    await user.click(logButton("2026-12-07", container)!);
    const other = logButton("2026-12-08", container)!;
    expect(other).toHaveAttribute("aria-disabled", "true");
    expect(other).toHaveAttribute("aria-busy", "true");
    await user.click(other);
    expect(h.puts).toHaveLength(1);
    await g.release();
    await settle();
    expect(logButton("2026-12-08", container)).not.toHaveAttribute("aria-disabled");
  });

  it("a PUT that fails (network, 400, 502) changes nothing but the line and 'Opnieuw'; Opnieuw sends the same PUT and a 204 then ends the failure", async () => {
    const failures: [string, Out][] = [
      ["network", new Error("offline")],
      ["400", json({ code: "INVALID_PARAMETER" }, 400)],
      ["502", json({ code: "X" }, 502)],
    ];
    for (const [name, failure] of failures) {
      let first = true;
      const h = harness(
        (n) => json(n === 0 ? running() : afterConfirm()),
        () => {
          if (!first) return noContent();
          first = false;
          return failure instanceof Response ? failure.clone() : failure;
        },
      );
      const { container, user, unmount } = await open(h);
      await user.click(rowButton("2026-12-07", container)!);
      const button = logButton("2026-12-07", container)!;
      await user.click(button);
      await settle();
      expect(h.reads(), name).toBe(1);
      expect(dayWord("2026-12-07", container), name).toBe("niet volledig");
      // "Niet opgeslagen." is a line of its own under the reason, both inside the one live region
      const lines = Array.from(container.querySelectorAll(".be-logstatus > .be-logline")).map((p) => plain(p.textContent));
      expect(lines, name).toEqual(["Je schreef 1.760 kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.", "Niet opgeslagen."]);
      expect(container.querySelector(".be-logfail")!.closest("[role=status]"), name).toBe(container.querySelector(".be-logline")!.closest("[role=status]"));
      expect(button, name).toHaveTextContent("Opnieuw");
      expect(button, name).not.toHaveAttribute("aria-disabled");
      expect(button, name).toHaveFocus();
      await user.click(button);
      await settle();
      expect(h.puts.map((p) => p.body), name).toEqual([{ complete: true }, { complete: true }]);
      expect(logButton("2026-12-07", container), name).toBe(button);
      expect(button, name).toHaveTextContent("Er ontbreekt nog iets");
      unmount();
    }
  });

  it("acceptance 13: a 204 and then a failed read never says 'Niet opgeslagen'; only the read failure and 'Opnieuw', which reads again without a second PUT", async () => {
    const h = harness((n) => (n === 1 ? new Error("offline") : json(n === 0 ? running() : afterConfirm())));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    const button = logButton("2026-12-07", container)!;
    await user.click(button);
    await settle();
    expect(container.textContent).not.toMatch(/Niet opgeslagen/);
    expect(plain(container.querySelector(".be-logline")!.textContent)).toBe("Opgeslagen, maar de cijfers zijn nog niet bijgewerkt.");
    expect(button).toHaveTextContent("Opnieuw");
    expect(dayWord("2026-12-07", container)).toBe("niet volledig");
    await user.click(button);
    await settle();
    expect(h.puts).toHaveLength(1);
    expect(h.reads()).toBe(3);
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
    expect(logButton("2026-12-07", container)).toBe(button);
    expect(button).toHaveFocus();
    expect(button).toHaveTextContent("Er ontbreekt nog iets");
  });

  it("READ_FAILED ends when any read lands: the return read on a later day (the visibilitychange itself) takes the line and 'Opnieuw' away", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    // n = 0 first answer, n = 1 the read after the 204 fails, n = 2 the return read lands with the stored answer
    const h = harness((n) => (n === 1 ? new Error("offline") : json(n === 0 ? running() : afterConfirm())));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    const button = logButton("2026-12-07", container)!;
    await user.click(button);
    await settle();
    expect(plain(container.querySelector(".be-logline")!.textContent)).toBe("Opgeslagen, maar de cijfers zijn nog niet bijgewerkt.");
    expect(button).toHaveTextContent("Opnieuw");
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(h.reads()).toBe(3);
    expect(container.textContent).not.toMatch(/Opgeslagen, maar/);
    expect(logButton("2026-12-07", container)).toBe(button);
    expect(button).toHaveTextContent("Er ontbreekt nog iets");
    expect(button).not.toHaveAttribute("aria-disabled");
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
  });

  it("other tab and back while READ_FAILED on the same day: nothing changes (no later day, no read)", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-09T12:00:00"));
    const h = harness((n) => (n === 1 ? new Error("offline") : json(running())));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(h.reads()).toBe(2);
    expect(container.textContent).toMatch(/Opgeslagen, maar/);
  });

  it("a read that was sent before the 204 never applies after it, also when it lands before the new answer does", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    const late = gate();
    const fresh = gate();
    const stale = patchDay(running(), "2026-12-08", { balanceKcal: 400 });
    const h = harness((n) => (n === 1 ? late.p.then(() => json(stale)) : n === 2 ? fresh.p.then(() => json(afterConfirm())) : json(running())));
    const { container, user } = await open(h);
    // a return on a later day starts a read (n = 1) that is still on its way
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    expect(h.reads()).toBe(2);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(h.reads()).toBe(3); // the read after the 204 starts although another one is in flight
    await late.release(); // the old read lands after the 204, before the new answer
    await settle();
    expect(dayWord("2026-12-08", container)).toBe("230 meer");
    expect(logButton("2026-12-07", container)).toHaveAttribute("aria-busy", "true");
    await fresh.release();
    await settle();
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
    expect(dayWord("2026-12-08", container)).toBe("230 meer");
  });

  it("a read that was sent before the 204 and lands after the new answer changes nothing either", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    const late = gate();
    const h = harness((n) => (n === 1 ? late.p.then(() => json(running())) : json(n === 0 ? running() : afterConfirm())));
    const { container, user } = await open(h);
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
    await late.release();
    await settle();
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder"); // the old read did not put "niet volledig" back
  });

  it("the older read landing before the 204 may apply as usual (it is not stale yet)", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    const late = gate();
    const put = gate();
    const changed = patchDay(running(), "2026-12-08", { balanceKcal: 400 });
    const h = harness((n) => (n === 1 ? late.p.then(() => json(changed)) : json(running())), () => put.p.then(noContent));
    const { container, user } = await open(h);
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await late.release();
    await settle();
    expect(dayWord("2026-12-08", container)).toBe("400 meer");
    await put.release();
    await settle();
  });

  it("closing the day and changing the week while saving: it goes on, and the open day shows the result when opened again", async () => {
    const g = gate();
    const h = harness((n) => json(n === 0 ? running() : afterConfirm()), () => g.p.then(noContent));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-07", container)!); // closed while saving
    expect(block("2026-12-07", container)).toBeNull();
    await user.click(back()); // another week
    await user.click(forward());
    await user.click(rowButton("2026-12-07", container)!);
    expect(logButton("2026-12-07", container)).toHaveAttribute("aria-disabled", "true"); // the phase of this visit
    await g.release();
    await settle();
    expect(week(container)).toBe("Deze week · 7 – 13 dec");
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
    expect(logButton("2026-12-07", container)).toHaveTextContent("Er ontbreekt nog iets");
  });

  it("a failure is gone when the day is closed or the week changes", async () => {
    const h = harness(answer(running()), () => json({ code: "X" }, 502));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(container.textContent).toMatch(/Niet opgeslagen\./);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-07", container)!);
    expect(container.textContent).not.toMatch(/Niet opgeslagen\./);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(container.textContent).toMatch(/Niet opgeslagen\./);
    await user.click(back());
    await user.click(forward());
    await user.click(rowButton("2026-12-07", container)!);
    expect(container.textContent).not.toMatch(/Niet opgeslagen\./);
    expect(logButton("2026-12-07", container)).toHaveTextContent("Ik heb alles ingevuld");
  });

  it("another open day's button after a failure starts its own save and the failure is gone", async () => {
    let n = 0;
    const h = harness(answer(running()), () => (n++ === 0 ? json({ code: "X" }, 502) : noContent()));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(rowButton("2026-12-08", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(container.textContent).toMatch(/Niet opgeslagen\./);
    await user.click(logButton("2026-12-08", container)!);
    await settle();
    expect(h.puts.map((p) => p.date)).toEqual(["2026-12-07", "2026-12-08"]);
    expect(container.textContent).not.toMatch(/Niet opgeslagen\./);
  });

  it("leaving the page while saving: the PUT goes on, nothing is shown or read any more", async () => {
    const g = gate();
    const h = harness(answer(running()), () => g.p.then(noContent));
    const { container, user, unmount } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    unmount();
    const error = vi.spyOn(console, "error").mockImplementation(() => undefined);
    await g.release();
    await settle();
    expect(h.puts).toHaveLength(1);
    expect(h.reads()).toBe(1);
    expect(error).not.toHaveBeenCalled();
  });

  it("the mode becomes 'no Garmin' while saving: the state is dropped and the answers still on their way change nothing", async () => {
    const g = gate();
    const reread = vi.fn(() => Promise.resolve(true));
    harness(answer(running()), () => g.p.then(noContent));
    const view = renderHook(({ dropped }) => useDayLog(reread, running(), dropped), { initialProps: { dropped: false } });
    act(() => view.result.current.press("2026-12-07", "complete"));
    expect(view.result.current.saving?.phase).toBe("SAVING");
    view.rerender({ dropped: true });
    expect(view.result.current.saving).toBeNull();
    await g.release();
    await settle();
    expect(view.result.current.saving).toBeNull();
    expect(reread).not.toHaveBeenCalled();
  });

  it("the mode comes back after 'no Garmin': the state is IDLE, the button works, and the old late answer changes nothing", async () => {
    const old = gate();
    let call = 0;
    const h = harness(answer(running()), () => (call++ === 0 ? old.p.then(noContent) : noContent()));
    const reread = vi.fn(() => Promise.resolve(true));
    const stable = running();
    const view = renderHook(({ dropped }) => useDayLog(reread, stable, dropped), { initialProps: { dropped: false } });
    act(() => view.result.current.press("2026-12-07", "complete"));
    expect(view.result.current.busy).toBe(true);
    view.rerender({ dropped: true });
    view.rerender({ dropped: false });
    expect(view.result.current.saving).toBeNull();
    expect(view.result.current.busy).toBe(false);
    await act(async () => view.result.current.press("2026-12-07", "complete"));
    await settle();
    expect(h.puts).toHaveLength(2);
    expect(reread).toHaveBeenCalledTimes(1);
    await old.release();
    await settle();
    expect(reread).toHaveBeenCalledTimes(1); // the first PUT's answer came late: it changes nothing
    expect(view.result.current.saving).toBeNull();
  });
});

describe("the line goes after a read (design 8 last row of the table)", () => {
  it("the day has no line any more and focus was on the button: focus goes to the day's row", async () => {
    const gone = patchDay(running(), "2026-12-07", { complete: true, logStatus: "ENOUGH", balanceKcal: -1030, intakeKcal: 1760 });
    const h = harness((n) => json(n === 0 ? running() : gone));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(logButton("2026-12-07", container)).toBeNull();
    expect(rowButton("2026-12-07", container)).toHaveFocus();
    expect(dayWord("2026-12-07", container)).toBe("1.030 minder");
  });

  it("the day has neither a line nor a burned value any more: it closes and focus goes to the heading", async () => {
    const start = patchDay(burnedAnswer(), "2026-12-07", { ...LOW_DAY, burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null });
    const gone = patchDay(start, "2026-12-07", { complete: true, logStatus: "ENOUGH" });
    const h = harness((n) => json(n === 0 ? start : gone));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(rowButton("2026-12-07", container)).toBeNull();
    expect(screen.getByRole("heading", { level: 2, name: "Gegeten en verbrand" })).toHaveFocus();
  });

  it("a failed save ends when a later read already says what was sent", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-12-10T12:00:00"));
    const h = harness((n) => json(n === 0 ? running() : afterConfirm()), () => json({ code: "X" }, 502));
    const { container, user } = await open(h);
    await user.click(rowButton("2026-12-07", container)!);
    await user.click(logButton("2026-12-07", container)!);
    await settle();
    expect(container.textContent).toMatch(/Niet opgeslagen\./);
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(container.textContent).not.toMatch(/Niet opgeslagen\./);
    expect(logButton("2026-12-07", container)).toHaveTextContent("Er ontbreekt nog iets");
  });
});

describe("look", () => {
  it("the CSS: a busy log button is 0.6 and has no pointer, the verb is 44 high at least (quiet verb), the line is a plain 15/21 paragraph", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-logbtn\[aria-disabled="true"\] \{ opacity: 0\.6; cursor: default; \}/);
    expect(css).toMatch(/\.be-logline \{[^}]*font-size: var\(--fs-sub\); line-height: 1\.4/);
    const food = readFileSync(`${__dirname}/../../components/food/food.css`, "utf8");
    expect(food).toMatch(/\.wk-textbtn\.fa-verb \{ min-height: var\(--tap-min\)/);
  });

  it("the CSS: the failure is heavier than the reason, a busy button does not underline, a day that starts with its figures has no second gap", () => {
    const css = readFileSync(`${__dirname}/../../components/weight/burned.css`, "utf8");
    expect(css).toMatch(/\.be-logline \+ \.be-logfail \{ margin-top: 4px; font-weight: 560; \}/);
    expect(css).toMatch(/\.wk-textbtn\.be-logbtn\[aria-disabled="true"\]:hover \{ text-decoration: none; \}/);
    expect(css).toMatch(/\.be-open > \.be-part:first-child \{ margin-top: 0; \}/);
  });
});

describe("stacked rows", () => {
  it("the line and the button stand under each other in the open day (one element each, the button full width by CSS)", async () => {
    pageWidth(280);
    const { container, user } = await open(harness(answer(running())));
    await user.click(rowButton("2026-12-07", container)!);
    const log = container.querySelector(".be-log")!;
    expect(Array.from(log.children).map((c) => c.tagName)).toEqual(["DIV", "BUTTON"]);
  });
});
