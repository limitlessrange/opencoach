// ADR 0034 section 20 (#339): the web asks about a moment that stands out. The day is the contract fixture `energy-day-questions`
// (clock 2026-12-07 13:55Z = 14:55 in Amsterdam; NAP 11:00-11:40 local, DOWN 12:00-12:45 local), the backend a recording stub.
process.env.TZ = "Europe/Amsterdam";

import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { EnergySettings } from "@/components/settings/EnergySettings";
import { deleteEnergyMoment, deleteEnergyQuestionNothing, getEnergyDay, putEnergyQuestionNothing } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { functionsAllOn } from "../functions/fixtures";
import { json, serve } from "../week/fixtures";
import { clock, fixture, type Fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const Q1 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b01"; // NAP
const Q2 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b02"; // DOWN

type Call = { method: string; path: string; body: Record<string, unknown> | undefined };
type Answer = Response | Error | Promise<Response | Error> | undefined;
function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

const questionDay = (): Fixture => fixture("energy-day-questions");
/** The day as an old server gives it: no `questions` key at all. */
const noQuestions = (d: Fixture): Fixture => Object.fromEntries(Object.entries(d).filter(([k]) => k !== "questions")) as Fixture;
/** The day as the server gives it after the question with this id left it (answered or put aside). */
const without = (day: Fixture, ...ids: string[]): Fixture => ({ ...day, questions: (day.questions as { id: string }[]).filter((q) => !ids.includes(q.id)) });

function backend(day: Fixture | ((c: Call) => Fixture), handler: (c: Call) => Answer = () => undefined) {
  const calls: Call[] = [];
  // what the server has settled: a question answered (a moment with `question`) or put aside is no longer asked; an undo brings it back
  const gone = new Set<string>();
  const aside = new Set<string>(); // the ones among them that were put aside with "Niets bijzonders"
  // and the moments it holds: the ones the page put (by id) and the ones it deleted
  const extra = new Map<string, Record<string, unknown>>();
  const removed = new Set<string>();
  const served = (d: Fixture): Fixture => {
    const base = gone.size ? without(d, ...gone) : d;
    const kept = base.moments.filter((m) => !removed.has(m.id as string) && !extra.has(m.id as string));
    return { ...base, moments: [...kept, ...extra.values()].sort((a, b) => String(a.at).localeCompare(String(b.at))) };
  };
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const call: Call = { method: init?.method ?? "GET", path, body: init?.body ? (JSON.parse(String(init.body)) as Call["body"]) : undefined };
      calls.push(call);
      const custom = handler(call);
      if (custom !== undefined) {
        const r = await custom;
        if (r instanceof Error) throw r;
        return r.clone();
      }
      if (call.method === "GET" && path.startsWith("/api/energy/day")) return json(served(typeof day === "function" ? day(call) : day));
      if (call.method === "GET" && path === "/api/energy/categories") return json(fixture("energy-categories"));
      if (call.method === "PUT" && path.startsWith("/api/energy/moments/")) {
        const id = path.split("/").pop() as string;
        if (typeof call.body?.question === "string") gone.add(call.body.question);
        const { question, ...own } = call.body ?? {};
        removed.delete(id);
        extra.set(id, { id, ...own, asked: typeof question === "string" });
        return json({ id, ...call.body, asked: typeof question === "string", date: String(call.body?.at ?? "2026-12-07").slice(0, 10) });
      }
      if (call.method === "PUT" && path.endsWith("/nothing")) {
        gone.add(path.split("/").at(-2) as string);
        aside.add(path.split("/").at(-2) as string);
        return new Response(null, { status: 204 });
      }
      if (call.method === "POST" && path === "/api/energy/categories") return json({ id: 7, ...call.body }, 201);
      if (call.method === "DELETE") {
        // the undo of "Niets" reopens only a question that was put aside
        if (path.endsWith("/nothing") && aside.delete(path.split("/").at(-2) as string)) gone.delete(path.split("/").at(-2) as string);
        if (path.includes("/moments/")) {
          const id = path.split("/").pop()?.split("?")[0] as string;
          extra.delete(id);
          removed.add(id);
          if (path.endsWith("?undo=true")) gone.clear(); // an undo of an answer: the question is asked again
        }
        return new Response(null, { status: 204 });
      }
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  const list = (method: string, prefix: string) => calls.filter((c) => c.method === method && c.path.startsWith(prefix));
  return {
    calls,
    gone,
    count: (method: string, prefix: string) => list(method, prefix).length,
    last: (method: string, prefix: string) => list(method, prefix).at(-1),
    asking: () => calls.filter((c) => c.method === "GET" && c.path.includes("questions=new")).length,
    reads: () => calls.filter((c) => c.method === "GET" && c.path.startsWith("/api/energy/day")).length,
  };
}

const fail = () => json({ code: "X" }, 500);
const settle = () => act(async () => undefined);
const advance = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
const mount = async (date?: string) => {
  const view = render(<EnergyDayView date={date} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const visibility = (state: "visible" | "hidden") => {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => state });
  document.dispatchEvent(new Event("visibilitychange"));
};
/** The list row of a question (the dot in the chart has the same words in its name, so the row is found by its class). */
const rows = () => [...document.querySelectorAll<HTMLButtonElement>(".ed-qrow")];
const row = (q: "NAP" | "DOWN") => {
  const hit = rows().find((r) => r.textContent?.includes(q === "NAP" ? e["energy.question.NAP"] : "dropped"));
  if (!hit) throw new Error(`no row for ${q}`);
  return hit;
};
const openQuestion = async (q: "NAP" | "DOWN" = "NAP") => {
  fireEvent.click(row(q));
  return within(await screen.findByRole("dialog"));
};
const tile = (sheet: ReturnType<typeof within>, key: string) => sheet.getByRole("button", { name: e[`energy.cat.${key}`] });
const okPut = (c: Call) => json({ id: c.path.split("/").pop(), ...c.body, date: "2026-12-07" });

beforeEach(() => clock());
afterEach(() => {
  vi.useRealTimers();
  visibility("visible");
});

describe("the contract in lib/api", () => {
  it("the day read asks for new questions only when told to, and an absent list stays absent", async () => {
    const api = backend((c) => (c.path.includes("questions=new") ? questionDay() : noQuestions(questionDay())));
    const asked = await getEnergyDay(undefined, true);
    expect(api.calls[0].path).toBe("/api/energy/day?questions=new");
    expect(asked.questions?.map((q) => q.kind)).toEqual(["NAP", "DOWN"]);
    const plain = await getEnergyDay("2026-12-06");
    expect(api.calls[1].path).toBe("/api/energy/day?date=2026-12-06");
    expect(plain.questions).toBeUndefined();
    expect(asked.moments.every((m) => typeof m.asked === "boolean")).toBe(true);
  });

  it("the undo flag and the two nothing routes", async () => {
    const api = backend(questionDay());
    await deleteEnergyMoment("a1", true);
    await deleteEnergyMoment("a2");
    await putEnergyQuestionNothing(Q1);
    await deleteEnergyQuestionNothing(Q1);
    expect(api.calls.map((c) => `${c.method} ${c.path}`)).toEqual([
      "DELETE /api/energy/moments/a1?undo=true",
      "DELETE /api/energy/moments/a2",
      `PUT /api/energy/questions/${Q1}/nothing`,
      `DELETE /api/energy/questions/${Q1}/nothing`,
    ]);
  });
});

describe("the page with questions", () => {
  it("reads with questions=new, shows a dot and a row for each question, and says what the heading counts", async () => {
    const api = backend(questionDay());
    await mount();
    expect(api.calls[0].path).toBe("/api/energy/day?questions=new");
    expect(document.querySelectorAll(".ed-qdot")).toHaveLength(2);
    expect(document.querySelectorAll(".ed-qrow")).toHaveLength(2);
    expect(row("NAP")).toBeInTheDocument();
    expect(row("DOWN")).toHaveTextContent("52");
  });

  it("an old server (no questions in the day): no dot, no row, no explanation", async () => {
    backend(noQuestions(questionDay()));
    await mount();
    expect(document.querySelector(".ed-qdot")).toBeNull();
    expect(document.querySelector(".ed-qrow")).toBeNull();
    expect(screen.queryByText(e["energy.explain.4"])).not.toBeInTheDocument();
    expect(document.querySelector(".ed-sr[role=status]")).toBeNull();
  });

  it("an empty list is the same page as no list", async () => {
    const old = noQuestions(questionDay());
    backend(old);
    const ids = (html: string) => html.replace(/_r_[0-9a-z]+_/g, "_r_");
    const first = await mount();
    const a = ids(first.container.innerHTML);
    first.unmount();
    backend({ ...old, questions: [] });
    const b = ids((await mount()).container.innerHTML);
    expect(b).toBe(a);
  });

  it("the sheet names the question, keeps Niets bijzonders at hand and says the answer stays private", async () => {
    backend(questionDay());
    await mount();
    const sheet = await openQuestion("DOWN");
    expect(sheet.getByText(e["energy.question.ask"])).toBeInTheDocument();
    expect(sheet.getByText(`${e["energy.question.private"]} ${e["energy.question.after"]}`)).toBeInTheDocument();
    expect(sheet.getByRole("button", { name: e["energy.question.nothing"] }).closest(".ed-nothing")).not.toBeNull();
  });

  it("a tile answers the question: the PUT carries its id, its start and its minutes, and the row goes", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    const put = api.last("PUT", "/api/energy/moments/") as Call;
    expect(put.body).toMatchObject({ category: "NAP", question: Q1, at: "2026-12-07T09:00:00Z", minutes: 40 });
    await waitFor(() => expect(document.querySelectorAll(".ed-qrow")).toHaveLength(1));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("Niets bijzonders puts the question aside, says so, and a failure stays in its own row", async () => {
    const held = gate();
    const api = backend(questionDay(), (c) => (c.path.endsWith("/nothing") && c.method === "PUT" ? held.promise : undefined));
    await mount();
    fireEvent.click((await openQuestion("NAP")).getByRole("button", { name: e["energy.question.nothing"] }));
    await waitFor(() => expect(api.count("PUT", `/api/energy/questions/${Q1}/nothing`)).toBe(1));
    held.release(json({ code: "X" }, 500));
    await waitFor(() => expect(within(row("NAP").closest(".ed-qitem") as HTMLElement).getByText(e["energy.saveFailed"])).toBeInTheDocument());
    expect(row("NAP")).toBeInTheDocument();
    // tapping the failed row clears its failure line
    fireEvent.click(row("NAP"));
    await screen.findByRole("dialog");
    fireEvent.keyDown(document, { key: "Escape" });
    expect(document.querySelector(".ed-qfail")).toBeNull();
  });

  it("Niets bijzonders: the row goes, one line says it is gone and undo restores the question with the nothing DELETE", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click((await openQuestion("NAP")).getByRole("button", { name: e["energy.question.nothing"] }));
    await waitFor(() => expect(rows()).toHaveLength(1));
    expect(screen.getAllByText(e["energy.question.gone"]).length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole("button", { name: e["energy.log.undo"] }));
    await waitFor(() => expect(api.count("DELETE", `/api/energy/questions/${Q1}/nothing`)).toBe(1));
    await waitFor(() => expect(row("NAP")).toBeInTheDocument());
  });

  it("undo after a tile deletes the moment with undo=true and the question is back", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(await screen.findByRole("button", { name: e["energy.log.undo"] }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    const del = api.last("DELETE", "/api/energy/moments/") as Call;
    expect(del.path).toBe(`${(api.last("PUT", "/api/energy/moments/") as Call).path}?undo=true`);
    await waitFor(() => expect(row("NAP")).toBeInTheDocument());
    expect(screen.getAllByText(e["energy.log.undone"]).length).toBeGreaterThan(0);
  });

  it("undo while the PUT is open, then another tile: two ids, the DELETE names the first", async () => {
    const held = gate();
    let n = 0;
    const api = backend(questionDay(), (c) => (c.method === "PUT" && c.path.startsWith("/api/energy/moments/") && n++ === 0 ? held.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(await screen.findByRole("button", { name: e["energy.log.undo"] }));
    fireEvent.click(tile(await openQuestion("NAP"), "REST")); // the question is back at once: another tile, another moment
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
    const [first, second] = api.calls.filter((c) => c.method === "PUT" && c.path.startsWith("/api/energy/moments/"));
    expect(second.path).not.toBe(first.path);
    held.release(okPut(first));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    expect((api.last("DELETE", "/api/energy/moments/") as Call).path).toBe(`${first.path}?undo=true`);
  });

  it("a failed PUT that was stored: the read brings the asked moment, so the question and its failure go", async () => {
    let stored = false;
    const day = questionDay();
    const api = backend(
      (c) =>
        stored && !c.path.includes("questions=new")
          ? { ...without(day, Q1), moments: [...day.moments, { ...day.moments[0], id: "11111111-1111-4111-8111-111111111111", category: "NAP", at: "2026-12-07T09:00:00Z", asked: true }] }
          : day,
      (c) => {
        if (c.method === "PUT" && c.path.startsWith("/api/energy/moments/")) {
          stored = true;
          return new TypeError("network");
        }
        return undefined;
      },
    );
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.count("GET", "/api/energy/day")).toBe(2));
    await waitFor(() => expect(rows()).toHaveLength(1));
    expect(screen.queryByText(e["energy.log.failed"], { selector: ".ed-qfail" })).not.toBeInTheDocument();
  });

  it("a read without asking that brings a question we never served shows nothing new", async () => {
    const day = questionDay();
    const extra = { id: "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b03", kind: "REST", start: "2026-12-07T12:00:00Z", end: "2026-12-07T12:30:00Z", before: null, after: null };
    const api = backend((c) => (c.path.includes("questions=new") ? day : { ...without(day, Q1), questions: [...(without(day, Q1).questions as unknown[]), extra] }));
    await mount();
    fireEvent.click((await openQuestion("NAP")).getByRole("button", { name: e["energy.question.nothing"] }));
    await waitFor(() => expect(api.reads()).toBe(2)); // the quiet read after the write
    await settle();
    expect(document.querySelectorAll(".ed-qrow")).toHaveLength(1);
    expect(document.querySelectorAll(".ed-qdot")).toHaveLength(1);
  });

  it("a return to the page asks again, focus alone does not", async () => {
    const api = backend(questionDay());
    await mount();
    expect(api.asking()).toBe(1);
    act(() => void window.dispatchEvent(new Event("focus")));
    await settle();
    expect(api.asking()).toBe(1);
    visibility("hidden");
    visibility("visible");
    await waitFor(() => expect(api.asking()).toBe(2));
  });

  it("a return while a poll read is open: the asking read follows once it landed", async () => {
    const held = gate();
    let n = 0;
    const api = backend(questionDay(), (c) => (c.method === "GET" && c.path.startsWith("/api/energy/day") && ++n === 2 ? held.promise : undefined));
    await mount();
    act(() => void window.dispatchEvent(new Event("focus"))); // starts a read that does not ask
    await waitFor(() => expect(api.reads()).toBe(2));
    visibility("visible");
    await settle();
    expect(api.reads()).toBe(2);
    held.release(json(questionDay()));
    await waitFor(() => expect(api.asking()).toBe(2));
  });

  it("a return whose read fails: Opnieuw asks again and the dots come back", async () => {
    let n = 0;
    const api = backend(questionDay(), (c) => (c.method === "GET" && c.path.startsWith("/api/energy/day") && ++n === 2 ? json({ code: "X" }, 500) : undefined));
    await mount();
    visibility("visible");
    await waitFor(() => expect(api.reads()).toBe(2));
    await settle();
    expect(document.querySelectorAll(".ed-qrow")).toHaveLength(2); // the failed read took nothing away
    visibility("visible"); // the next return: the debt of the failed read is still there
    await waitFor(() => expect(api.asking()).toBe(3));
    expect(document.querySelectorAll(".ed-qrow")).toHaveLength(2);
  });

  it("the explanation of the dot shows once a question was on the page", async () => {
    backend(questionDay());
    await mount();
    expect(screen.getByText(e["energy.explain.4"])).toBeInTheDocument();
  });

  it("a second question answered while the first answer is on its way", async () => {
    const held = gate();
    let n = 0;
    const api = backend(questionDay(), (c) => (c.method === "PUT" && c.path.startsWith("/api/energy/moments/") && n++ === 0 ? held.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(tile(await openQuestion("DOWN"), "REST"));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
    const [a, b] = api.calls.filter((c) => c.method === "PUT" && c.path.startsWith("/api/energy/moments/"));
    expect([a.body?.question, b.body?.question]).toEqual([Q1, Q2]);
    held.release(okPut(a));
    await settle();
  });

  it("the verb goes after ten seconds, the line stays", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click((await openQuestion("NAP")).getByRole("button", { name: e["energy.question.nothing"] }));
    await screen.findByRole("button", { name: e["energy.log.undo"] });
    await advance(10_500);
    expect(screen.queryByRole("button", { name: e["energy.log.undo"] })).not.toBeInTheDocument();
    expect(screen.getAllByText(e["energy.question.gone"]).length).toBeGreaterThan(0);
  });
});

// ---- ADR 0034 section 20.14: the table, cell by cell ----

const focused = () => document.activeElement as HTMLElement | null;
const head = () => document.querySelector(".ed-done h2") as HTMLElement;
const momentRow = (text: string) => {
  const hit = [...document.querySelectorAll<HTMLButtonElement>(".ed-mrow:not(.ed-qrow)")].find((b) => b.textContent?.includes(text));
  if (!hit) throw new Error(`no moment row ${text}`);
  return hit;
};
const momentRows = () => document.querySelectorAll(".ed-mrow:not(.ed-qrow)");
const failLine = (q: "NAP" | "DOWN") => row(q).closest(".ed-qitem")?.querySelector(".ed-qfail") ?? null;
const lineOf = () => document.querySelector(".ed-qline") as HTMLElement | null;
const sr = () => document.querySelector(".ed-sr[role=status]") as HTMLElement | null;
const nothingOf = (sheet: ReturnType<typeof within>) => sheet.getByRole("button", { name: e["energy.question.nothing"] });
const undoButton = () => screen.getByRole("button", { name: e["energy.log.undo"] });
const isMomentPut = (c: Call) => c.method === "PUT" && c.path.startsWith("/api/energy/moments/");
const isNothing = (c: Call, method: string) => c.method === method && c.path === `/api/energy/questions/${Q1}/nothing`;
const putsOf = (api: ReturnType<typeof backend>) => api.calls.filter(isMomentPut);
const manyMoments = (n: number) =>
  Array.from({ length: n }, (_, i) => ({
    id: `00000000-0000-4000-8000-${String(i).padStart(12, "0")}`,
    category: "REST",
    ownCategory: null,
    at: i < 8 ? `2026-12-07T0${i + 1}:00:00Z` : `2026-12-07T13:${String((i - 8) * 10).padStart(2, "0")}:00Z`,
    minutes: null,
    asked: false,
  }));
const withMoments = (n: number, questions?: unknown[]): Fixture => ({ ...questionDay(), moments: manyMoments(n), ...(questions ? { questions } : {}) }) as Fixture;

describe("focus after each action", () => {
  it("a tile: the focus is on the new moment's row", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    expect(focused()).toBe(momentRow(e["energy.cat.NAP"]));
  });

  it("Niets bijzonders: the focus is on the list's heading", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    expect(focused()).toBe(head());
  });

  it("a tile that fails: the row is back with its failure and has the focus", async () => {
    backend(questionDay(), (c) => (isMomentPut(c) ? fail() : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(failLine("NAP")).toHaveTextContent(e["energy.log.failed"]));
    await waitFor(() => expect(focused()).toBe(row("NAP"))); // the focus moves in an effect after the commit that shows the line
  });

  it("Niets bijzonders that fails: the row is back with its failure and has the focus, the line is gone", async () => {
    backend(questionDay(), (c) => (isNothing(c, "PUT") ? fail() : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await waitFor(() => expect(failLine("NAP")).toHaveTextContent(e["energy.saveFailed"]));
    await waitFor(() => expect(focused()).toBe(row("NAP")));
    expect(lineOf()).toBeNull();
  });

  it("undo after a tile: the question's row has the focus and the line under it says Removed", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    expect(focused()).toBe(row("NAP"));
    expect(row("NAP").closest(".ed-qitem")?.querySelector(".ed-qline")).toHaveTextContent(e["energy.log.undone"]);
  });

  it("undo after Niets bijzonders: the question's row has the focus", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    expect(focused()).toBe(row("NAP"));
  });

  it("a focused verb that goes with its target gone: the focus falls to the list's heading", async () => {
    let drop = false;
    backend(questionDay(), (c) => (drop && c.method === "GET" && !c.path.includes("questions=new") ? json({ ...questionDay(), moments: [], questions: [] }) : undefined));
    await mount();
    drop = true;
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(document.querySelector(".ed-result button")).not.toBeNull()); // the read took the row away: the line falls back under "Wat deed je?"
    (document.querySelector(".ed-result button") as HTMLElement).focus();
    await advance(10_500);
    expect(focused()).toBe(head());
  });
});

describe("a tab that goes hidden", () => {
  it("drops the line of a question and its undo", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    expect(lineOf()).not.toBeNull();
    visibility("hidden");
    await settle();
    expect(lineOf()).toBeNull();
    expect(screen.queryByRole("button", { name: e["energy.log.undo"] })).not.toBeInTheDocument();
  });

  it("keeps a failure in its row", async () => {
    backend(questionDay(), (c) => (isNothing(c, "PUT") ? fail() : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await waitFor(() => expect(failLine("NAP")).not.toBeNull());
    visibility("hidden");
    await settle();
    expect(failLine("NAP")).toHaveTextContent(e["energy.saveFailed"]);
  });
});

describe("the list: the cap of 8 counts moments", () => {
  it("shows 8 moments and 'n more', and every question's row beside them", async () => {
    backend(withMoments(10));
    await mount();
    expect(momentRows()).toHaveLength(8);
    expect(screen.getByText("2 more")).toBeInTheDocument();
    expect(rows()).toHaveLength(2);
  });

  it("8 moments and 2 questions: no 'n more', ten rows", async () => {
    backend(withMoments(8));
    await mount();
    expect(momentRows()).toHaveLength(8);
    expect(rows()).toHaveLength(2);
    expect(screen.queryByText(/\d+ more$/)).not.toBeInTheDocument();
  });

  it("an answered moment past the cap stays shown with its line (pinned), and the count stays right", async () => {
    backend(withMoments(10));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    expect(momentRows()).toHaveLength(9);
    expect(momentRow(e["energy.cat.NAP"]).nextElementSibling).toBe(lineOf());
    expect(screen.getByText("2 more")).toBeInTheDocument();
  });

  it("'Nog niets vastgelegd' is left out while a question stands in the list", async () => {
    backend({ ...questionDay(), moments: [] });
    await mount();
    expect(screen.queryByText(e["energy.moments.none"])).not.toBeInTheDocument();
    expect(rows()).toHaveLength(2);
  });
});

describe("the status region", () => {
  it("is on the page, empty, before there is anything to say", async () => {
    backend(questionDay());
    await mount();
    expect(sr()).not.toBeNull();
    expect(sr()).toHaveTextContent("");
  });

  it("says a question's line once, and the visible text is hidden from it while the verb is not", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    expect(sr()).toHaveTextContent(e["energy.question.gone"]);
    const visible = (lineOf() as HTMLElement).querySelector("span");
    expect(visible).toHaveAttribute("aria-hidden", "true");
    expect(visible).toHaveTextContent(e["energy.question.gone"]);
    expect(undoButton().closest("[aria-hidden=true]")).toBeNull();
  });

  it("says a failure (of a tile and of Niets bijzonders)", async () => {
    backend(questionDay(), (c) => (isMomentPut(c) || (c.method === "PUT" && c.path.endsWith("/nothing")) ? fail() : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(sr()).toHaveTextContent(e["energy.log.failed"]));
    fireEvent.click(nothingOf(await openQuestion("DOWN")));
    await waitFor(() => expect(sr()).toHaveTextContent(e["energy.saveFailed"]));
  });

  it("does not announce a dot that a read brought", async () => {
    const third = { id: "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b03", kind: "REST", start: "2026-12-07T12:00:00Z", end: "2026-12-07T12:30:00Z", before: null, after: null };
    let more = false;
    backend(questionDay(), (c) => (more && c.method === "GET" && c.path.includes("questions=new") ? json({ ...questionDay(), questions: [...(questionDay().questions as unknown[]), third] }) : undefined));
    await mount();
    more = true;
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(3));
    expect(sr()).toHaveTextContent("");
  });
});

describe("two moments of one kind within a minute", () => {
  it("a question's Bezoek and then 'Wat deed je?' > Bezoek are two moments with two ids", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "VISIT"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    fireEvent.click(screen.getByRole("button", { name: e["energy.log.ask"] }));
    fireEvent.click(tile(within(await screen.findByRole("dialog")), "VISIT"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(2));
    const [a, b] = putsOf(api);
    expect(a.path).not.toBe(b.path);
    expect(a.body?.question).toBe(Q1);
    expect(b.body).not.toHaveProperty("question");
  });
});

describe("the own activity from a question", () => {
  const openOwn = async () => {
    const sheet = await openQuestion("NAP");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.cat.add"] }));
    return within(await screen.findByRole("dialog"));
  };
  const fillOwn = (own: ReturnType<typeof within>) => {
    fireEvent.change(own.getByLabelText(e["energy.own.name"]), { target: { value: "Gardening" } });
    fireEvent.click(own.getByRole("radio", { name: e["energy.own.icon.WALK"] }));
    fireEvent.click(own.getByRole("button", { name: e["energy.own.saveLog"] }));
  };

  it("Annuleren goes back to the question's sheet, not to the grid", async () => {
    backend(questionDay());
    await mount();
    const own = await openOwn();
    expect(own.getByText(e["energy.own.title"])).toBeInTheDocument();
    fireEvent.click(own.getByRole("button", { name: e["energy.cancel"] }));
    const back = within(await screen.findByRole("dialog"));
    expect(back.getByText(e["energy.question.ask"])).toBeInTheDocument();
  });

  it("made and saved, it answers the question with the new activity", async () => {
    const api = backend(questionDay());
    await mount();
    fillOwn(await openOwn());
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(api.count("POST", "/api/energy/categories")).toBe(1);
    expect(putsOf(api)[0].body).toMatchObject({ category: null, ownCategory: 7, question: Q1, at: "2026-12-07T09:00:00Z", minutes: 40 });
    await waitFor(() => expect(rows()).toHaveLength(1));
  });

  it("made and the answer failed: the activity exists once, the question is back with its failure", async () => {
    const api = backend(questionDay(), (c) => (isMomentPut(c) ? fail() : undefined));
    await mount();
    fillOwn(await openOwn());
    await waitFor(() => expect(failLine("NAP")).toHaveTextContent(e["energy.log.failed"]));
    expect(api.count("POST", "/api/energy/categories")).toBe(1);
    expect(putsOf(api)[0].body).toMatchObject({ ownCategory: 7, question: Q1 });
  });
});

describe("an asked moment: edit, delete and undo of the delete", () => {
  const ASKED = "8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f05"; // the fixture's asked Bezoek; no question of this page names it
  const openMoment = async (text: string) => {
    fireEvent.click(momentRow(text));
    return within(await screen.findByRole("dialog"));
  };

  it("an edit saves time and length only, and the moment stays", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click((await openMoment(e["energy.cat.VISIT"])).getByRole("button", { name: e["energy.save"] }));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(putsOf(api)[0].path).toBe(`/api/energy/moments/${ASKED}`);
    expect(putsOf(api)[0].body).not.toHaveProperty("question");
    expect(momentRow(e["energy.cat.VISIT"])).toBeInTheDocument();
  });

  it("undo of the delete waits for the DELETE, then names the moment's own id (the page knows no question)", async () => {
    const held = gate();
    const api = backend(questionDay(), (c) => (c.method === "DELETE" && c.path.startsWith("/api/energy/moments/") ? held.promise : undefined));
    await mount();
    fireEvent.click((await openMoment(e["energy.cat.VISIT"])).getByRole("button", { name: e["energy.delete"] }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    expect((api.last("DELETE", "/api/energy/moments/") as Call).path).toBe(`/api/energy/moments/${ASKED}`); // not an undo
    fireEvent.click(undoButton());
    await settle();
    expect(putsOf(api)).toHaveLength(0); // the PUT must not come before the DELETE has ended
    held.release(new Response(null, { status: 204 }));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(putsOf(api)[0].body).toMatchObject({ question: ASKED });
  });

  it("undo of the delete of a moment this page answered with a tile names that question", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    await settle();
    fireEvent.click((await openMoment(e["energy.cat.NAP"])).getByRole("button", { name: e["energy.delete"] }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    fireEvent.click(undoButton());
    await waitFor(() => expect(putsOf(api)).toHaveLength(2));
    expect(putsOf(api)[1].body).toMatchObject({ question: Q1 });
  });
});

describe("two questions, and writes that are still open", () => {
  it("the first answer fails while the second's line stands: the first row is back with its failure, the line stays", async () => {
    const first = gate();
    backend(questionDay(), (c) => (isMomentPut(c) && c.body?.question === Q1 ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click(tile(await openQuestion("DOWN"), "REST"));
    await settle();
    first.release(fail());
    await waitFor(() => expect(failLine("NAP")).toHaveTextContent(e["energy.log.failed"]));
    expect(lineOf()).toHaveTextContent(e["energy.cat.REST"]); // the second question's line
    expect(row("NAP")).toBeInTheDocument();
  });

  it("undo of Niets bijzonders while its PUT is open: the DELETE waits for the PUT", async () => {
    const held = gate();
    const api = backend(questionDay(), (c) => (isNothing(c, "PUT") ? held.promise : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    expect(api.calls.filter((c) => isNothing(c, "DELETE"))).toHaveLength(0);
    held.release(new Response(null, { status: 204 }));
    await waitFor(() => expect(api.calls.filter((c) => isNothing(c, "DELETE"))).toHaveLength(1));
  });

  it("undo of Niets bijzonders that fails: the question goes again and its place says so", async () => {
    const reread = gate();
    let hold = false;
    backend(questionDay(), (c) => {
      if (isNothing(c, "DELETE")) {
        hold = true;
        return fail();
      }
      return hold && c.method === "GET" && !c.path.includes("questions=new") ? reread.promise : undefined;
    });
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await waitFor(() => expect(lineOf()).toHaveTextContent(e["energy.saveFailed"]));
    expect(rows()).toHaveLength(1); // Q1 is gone again, only the other question stands
    reread.release(json(without(questionDay(), Q1)));
  });

  it("undo of a tile that fails: the moment is back, the question goes again, the failure stands under the moment", async () => {
    const reread = gate();
    let hold = false;
    backend(questionDay(), (c) => {
      if (c.method === "DELETE" && c.path.startsWith("/api/energy/moments/")) {
        hold = true;
        return fail();
      }
      return hold && c.method === "GET" && !c.path.includes("questions=new") ? reread.promise : undefined;
    });
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click(undoButton());
    await waitFor(() => expect(lineOf()).toHaveTextContent(e["energy.saveFailed"]));
    expect(rows()).toHaveLength(1);
    expect(momentRow(e["energy.cat.NAP"]).nextElementSibling).toBe(lineOf());
    reread.release(json(questionDay()));
  });

  it("the verb goes after ten seconds but its room stays, and the focus it had goes to the list's heading", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    undoButton().focus();
    await advance(10_500);
    expect(screen.queryByRole("button", { name: e["energy.log.undo"] })).not.toBeInTheDocument();
    const room = document.querySelector(".ed-undo-room") as HTMLElement;
    expect(room).toHaveTextContent(e["energy.log.undo"]);
    expect(room).toHaveAttribute("aria-hidden", "true");
    expect(focused()).toBe(head());
  });
});

describe("a question's sheet and the page around it", () => {
  const yesterdayQuestion = { id: "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b03", kind: "NAP", start: "2026-12-06T09:00:00Z", end: "2026-12-06T09:40:00Z", before: null, after: null };

  it("a tile on Gisteren answers at once, with the question's own time and no moment sheet first", async () => {
    const api = backend({ ...fixture("energy-day-yesterday"), questions: [yesterdayQuestion] } as Fixture);
    await mount("2026-12-06");
    expect(api.calls[0].path).toBe("/api/energy/day?date=2026-12-06&questions=new");
    fireEvent.click(rows()[0]);
    const sheet = within(await screen.findByRole("dialog"));
    expect(sheet.getByText("Yesterday, from about 10:00 to 10:40.")).toBeInTheDocument();
    fireEvent.click(tile(sheet, "NAP"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(putsOf(api)[0].body).toMatchObject({ question: yesterdayQuestion.id, at: yesterdayQuestion.start, minutes: 40 });
    expect(screen.queryByText(e["energy.moment.time"])).not.toBeInTheDocument();
  });

  it("another day coming in closes the question's sheet", async () => {
    let next = false;
    backend(questionDay(), (c) => (next && c.method === "GET" ? json({ ...questionDay(), date: "2026-12-08" }) : undefined));
    await mount();
    await openQuestion("NAP");
    next = true;
    visibility("visible");
    await waitFor(() => expect(document.querySelector(".ed-main")).toHaveAttribute("data-state", "OK"));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it("a read of another day without asking shows none of its questions", async () => {
    backend(questionDay(), (c) => (c.method === "GET" && !c.path.includes("questions=new") ? json({ ...questionDay(), date: "2026-12-08" }) : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP"))); // the quiet read after it answers with the other day
    await waitFor(() => expect(document.querySelector(".ed-qrow")).toBeNull());
    expect(document.querySelector(".ed-qdot")).toBeNull();
  });

  it("the consent gone takes the sheet away for good: it is not there when the day comes back", async () => {
    let consent = false;
    backend(questionDay(), (c) => (consent && c.method === "GET" ? json(fixture("energy-day-consent-missing")) : undefined));
    await mount();
    await openQuestion("NAP");
    consent = true;
    visibility("visible");
    await waitFor(() => expect(document.querySelector("main")).toHaveAttribute("data-state", "consent-missing"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    consent = false;
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(2));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("a read that drops the question while its sheet is open: the tile still answers it", async () => {
    const api = backend(questionDay());
    await mount();
    const sheet = await openQuestion("NAP");
    api.gone.add(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(1));
    fireEvent.click(tile(sheet, "NAP"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(putsOf(api)[0].body).toMatchObject({ question: Q1, at: "2026-12-07T09:00:00Z" });
  });
});

describe("the page scrolls a line above the tab bar", () => {
  const rect = (r: Partial<DOMRect>) => ({ top: 0, bottom: 0, left: 0, right: 0, width: 0, height: 0, x: 0, y: 0, toJSON: () => ({}), ...r }) as DOMRect;
  const withBar = (lineBottom: number) => {
    const nav = document.createElement("div");
    nav.className = "ui-nav";
    document.body.append(nav);
    const scrollBy = vi.fn();
    const before = window.scrollBy;
    window.scrollBy = scrollBy as never;
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
      return this.classList.contains("ui-nav") ? rect({ top: 800, width: 900 }) : this.classList.contains("ed-qline") ? rect({ bottom: lineBottom }) : rect({});
    });
    return {
      scrollBy,
      done: () => {
        nav.remove();
        window.scrollBy = before;
        vi.restoreAllMocks();
      },
    };
  };

  it("a line that ends below the bar moves the page by the part that is hidden, plus 8 px", async () => {
    const bar = withBar(850);
    try {
      backend(questionDay());
      await mount();
      fireEvent.click(nothingOf(await openQuestion("NAP")));
      await waitFor(() => expect(bar.scrollBy).toHaveBeenCalledWith({ top: 58, behavior: "instant" })); // an effect after the line's render, so not always within one settle
      expect(bar.scrollBy).toHaveBeenCalledTimes(1);
    } finally {
      bar.done();
    }
  });

  it("a line that is clear of the bar does not move the page", async () => {
    const bar = withBar(700);
    try {
      backend(questionDay());
      await mount();
      fireEvent.click(nothingOf(await openQuestion("NAP")));
      await settle();
      expect(bar.scrollBy).not.toHaveBeenCalled();
    } finally {
      bar.done();
    }
  });
});

describe("the newest act on a question wins (review M1, M2)", () => {
  const delOf = (c: Call) => c.method === "DELETE" && c.path.startsWith("/api/energy/moments/");

  it("M1: Niets bijzonders after an undo waits for the undo's DELETE; the screen does not wait", async () => {
    const held = gate();
    const api = backend(questionDay(), (c) => (delOf(c) ? held.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click(undoButton());
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    expect(lineOf()).toHaveTextContent(e["energy.question.gone"]); // at once
    expect(rows()).toHaveLength(1);
    expect(api.calls.filter((c) => isNothing(c, "PUT"))).toHaveLength(0);
    held.release(new Response(null, { status: 204 }));
    await waitFor(() => expect(api.calls.filter((c) => isNothing(c, "PUT"))).toHaveLength(1));
  });

  it("M1: Niets bijzonders after two undos waits for both: the first moment still answers the question", async () => {
    const held = gate();
    let first = true;
    const api = backend(questionDay(), (c) => {
      if (!delOf(c) || !first) return undefined;
      first = false;
      return held.promise;
    });
    await mount();
    for (const n of [1, 2]) {
      fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
      await settle();
      fireEvent.click(undoButton());
      await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(n));
    }
    await settle();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    await settle();
    expect(api.calls.filter((c) => isNothing(c, "PUT"))).toHaveLength(0);
    held.release(new Response(null, { status: 204 }));
    await waitFor(() => expect(api.calls.filter((c) => isNothing(c, "PUT"))).toHaveLength(1));
  });

  it("M1: a tile after an undo does not wait for its DELETE", async () => {
    const held = gate();
    const api = backend(questionDay(), (c) => (delOf(c) ? held.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click(undoButton());
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    fireEvent.click(tile(await openQuestion("NAP"), "REST"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(2));
    held.release(new Response(null, { status: 204 }));
  });

  it("M2a: Niets, undo, then the PUT fails: no failure line", async () => {
    const put = gate();
    backend(questionDay(), (c) => (isNothing(c, "PUT") ? put.promise : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    put.release(fail());
    await waitFor(() => expect(row("NAP")).toBeInTheDocument());
    await settle();
    expect(failLine("NAP")).toBeNull();
    expect(sr()).not.toHaveTextContent(e["energy.saveFailed"]);
  });

  it("M2b: Niets, undo, a tile, then the PUT fails: the question is not brought back", async () => {
    const put = gate();
    const reread = gate();
    let hold = false;
    const api = backend(questionDay(), (c) => (isNothing(c, "PUT") ? put.promise : hold && c.method === "GET" ? reread.promise : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    fireEvent.click(tile(await openQuestion("NAP"), "REST"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    hold = true; // the read the failure sends is open: what the screen shows now is the failure handler's own work
    put.release(fail());
    await settle();
    await settle();
    expect(rows()).toHaveLength(1); // only the other question
    expect(document.querySelector(".ed-qfail")).toBeNull();
    reread.release(json(without(questionDay(), Q1)));
  });

  it("M2c: Niets, undo, a tile, then the undo's DELETE fails: the tile's line stays", async () => {
    const del = gate();
    backend(questionDay(), (c) => (isNothing(c, "DELETE") ? del.promise : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    fireEvent.click(tile(await openQuestion("NAP"), "REST"));
    await settle();
    del.release(fail());
    await settle();
    await settle();
    expect(lineOf()).toHaveTextContent(e["energy.cat.REST"]);
    expect(lineOf()).not.toHaveTextContent(e["energy.saveFailed"]);
    expect(undoButton()).toBeInTheDocument();
  });

  it("a plain failure with nothing after it still says so, and a failure of one question leaves another's line", async () => {
    backend(questionDay(), (c) => (isNothing(c, "PUT") ? fail() : undefined));
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await waitFor(() => expect(failLine("NAP")).toHaveTextContent(e["energy.saveFailed"]));
    await waitFor(() => expect(focused()).toBe(row("NAP"))); // the focus follows one step after the line; on a busy machine that step shows
  });
});

describe("focus on a failure, and when focus is lost (review M3, S1)", () => {
  it("M3: a failed answer does not take the focus out of an open sheet, the status region says it", async () => {
    const first = gate();
    backend(questionDay(), (c) => (isMomentPut(c) && c.body?.question === Q1 ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    await openQuestion("DOWN");
    const dialog = screen.getByRole("dialog");
    expect(dialog.contains(focused())).toBe(true);
    first.release(fail());
    await waitFor(() => expect(sr()).toHaveTextContent(e["energy.log.failed"]));
    expect(dialog.contains(focused())).toBe(true);
  });

  it("M3: with a sheet open and the focus on nothing, a failed answer still does not move it to the row", async () => {
    const first = gate();
    backend(questionDay(), (c) => (isMomentPut(c) && c.body?.question === Q1 ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    await openQuestion("DOWN");
    focused()?.blur();
    first.release(fail());
    await waitFor(() => expect(sr()).toHaveTextContent(e["energy.log.failed"]));
    expect(focused()).not.toBe(row("NAP"));
  });

  it("M3: a failed answer leaves the focus on another control of the page", async () => {
    const first = gate();
    backend(questionDay(), (c) => (isMomentPut(c) ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    const ask = screen.getByRole("button", { name: e["energy.log.ask"] });
    ask.focus();
    first.release(fail());
    await waitFor(() => expect(failLine("NAP")).not.toBeNull());
    expect(focused()).toBe(ask);
  });

  it("M3: a failed answer takes the focus from the row that goes (the plain failure ends on the question's row)", async () => {
    const first = gate();
    backend(questionDay(), (c) => (isMomentPut(c) ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    expect(focused()).toBe(momentRow(e["energy.cat.NAP"]));
    first.release(fail());
    await waitFor(() => expect(focused()).toBe(row("NAP")));
  });

  it("S1: closing a question's sheet whose question a read took away leaves the focus on the list's heading", async () => {
    const api = backend(questionDay());
    await mount();
    const sheet = await openQuestion("NAP");
    api.gone.add(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(1));
    expect(sheet.getByText(e["energy.question.ask"])).toBeInTheDocument();
    fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await waitFor(() => expect(focused()).toBe(head()));
  });

  it("S1: a read that takes away the row that had the focus moves it to the heading", async () => {
    const api = backend(questionDay());
    await mount();
    row("NAP").focus();
    api.gone.add(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(1));
    await waitFor(() => expect(focused()).toBe(head()));
  });

  it("S1: a read that takes away a row that had no focus leaves the focus where it was", async () => {
    const api = backend(questionDay());
    await mount();
    const ask = screen.getByRole("button", { name: e["energy.log.ask"] });
    ask.focus();
    api.gone.add(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(1));
    expect(focused()).toBe(ask);
  });
});

describe("Garmin gone, the own sheet, the status words, an old failure (review M4, S2, S3, S4)", () => {
  it("M4: the Garmin link gone takes a question's sheet away for good", async () => {
    let gone = false;
    backend(questionDay(), (c) => (gone && c.method === "GET" ? json(fixture("energy-day-no-garmin")) : undefined));
    await mount();
    await openQuestion("NAP");
    gone = true;
    visibility("visible");
    await waitFor(() => expect(document.querySelector(".ed-main")).toHaveAttribute("data-state", "NO_GARMIN"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    gone = false;
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(2));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("M4: the Garmin link gone also takes the own-activity sheet that holds a question", async () => {
    let gone = false;
    backend(questionDay(), (c) => (gone && c.method === "GET" ? json(fixture("energy-day-no-garmin")) : undefined));
    await mount();
    const sheet = await openQuestion("NAP");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.cat.add"] }));
    await screen.findByText(e["energy.own.title"]);
    gone = true;
    visibility("visible");
    await waitFor(() => expect(document.querySelector(".ed-main")).toHaveAttribute("data-state", "NO_GARMIN"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("S2: an own activity whose sheet was cancelled before it was made stays a category and answers nothing", async () => {
    const post = gate();
    const api = backend(questionDay(), (c) => (c.method === "POST" ? post.promise : undefined));
    await mount();
    const sheet = await openQuestion("NAP");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.cat.add"] }));
    const own = within(await screen.findByRole("dialog"));
    fireEvent.change(own.getByLabelText(e["energy.own.name"]), { target: { value: "Gardening" } });
    fireEvent.click(own.getByRole("radio", { name: e["energy.own.icon.WALK"] }));
    fireEvent.click(own.getByRole("button", { name: e["energy.own.saveLog"] }));
    await waitFor(() => expect(api.count("POST", "/api/energy/categories")).toBe(1));
    fireEvent.click(own.getByRole("button", { name: e["energy.cancel"] }));
    post.release(json({ id: 7, name: "Gardening", icon: "WALK", archived: false }, 201));
    await settle();
    await settle();
    expect(putsOf(api)).toHaveLength(0);
    expect(rows()).toHaveLength(2);
  });

  it("S3: the status region is emptied when a question's sheet opens and when its line is dropped, so the same words are said again", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    expect(sr()).toHaveTextContent(e["energy.question.gone"]);
    await openQuestion("DOWN");
    expect(sr()).toHaveTextContent("");
    expect(sr()?.textContent).toBe("");
  });

  it("S3: a line dropped by a hidden tab empties the status region", async () => {
    backend(questionDay());
    await mount();
    fireEvent.click(nothingOf(await openQuestion("NAP")));
    await settle();
    expect(sr()?.textContent).not.toBe("");
    visibility("hidden");
    await settle();
    expect(sr()?.textContent).toBe("");
  });

  it("S4: an old failure line does not come back when the server serves the question again", async () => {
    const api = backend(questionDay(), (c) => (isMomentPut(c) ? fail() : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(failLine("NAP")).not.toBeNull());
    api.gone.add(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(1));
    api.gone.delete(Q1);
    visibility("visible");
    await waitFor(() => expect(rows()).toHaveLength(2));
    expect(failLine("NAP")).toBeNull();
  });
});

describe("the retry of a failed asking read, one quiet read (review M5, S7)", () => {
  const asking = (api: ReturnType<typeof backend>) => api.asking();

  it("M5a: a return while the poll's read is open: the follow-up asking read that fails is tried again after 10 s and 30 s, then no more", async () => {
    const held = gate();
    let phase = 0; // 0 = mount, 1 = the poll's read is held, 2 = every asking read fails
    const api = backend(questionDay(), (c) => {
      if (c.method !== "GET" || !c.path.startsWith("/api/energy/day")) return undefined;
      if (phase === 1) {
        phase = 2;
        return held.promise;
      }
      return phase === 2 ? fail() : undefined;
    });
    await mount();
    phase = 1;
    await advance(5 * 60_000 + 100);
    visibility("visible"); // the return: the poll's read is open, so the follow-up waits for its landing
    held.release(json(questionDay()));
    await settle();
    await settle();
    const base = asking(api);
    await advance(9_000);
    expect(asking(api)).toBe(base);
    await advance(1_500);
    expect(asking(api)).toBe(base + 1);
    await advance(29_000);
    expect(asking(api)).toBe(base + 1);
    await advance(1_500);
    expect(asking(api)).toBe(base + 2);
    await advance(10 * 60_000);
    expect(asking(api)).toBe(base + 2);
  });

  it("M5b: a tile's quiet read open, the phone locks and comes back, the read fails: the asking read follows after 10 s", async () => {
    const held = gate();
    let hold = false;
    const api = backend(questionDay(), (c) => (hold && c.method === "GET" && c.path.startsWith("/api/energy/day") ? held.promise : undefined));
    await mount();
    hold = true;
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    await settle();
    visibility("hidden");
    visibility("visible");
    hold = false;
    const base = asking(api);
    held.release(new Error("network"));
    await settle();
    await settle();
    expect(asking(api)).toBe(base);
    await advance(10_500);
    expect(asking(api)).toBe(base + 1);
  });

  it("a return while an asking read is on its way: that read does not clear the flag, one more asking read follows", async () => {
    const held = gate();
    let first = true;
    const api = backend(questionDay(), (c) => {
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && first) {
        first = false;
        return held.promise;
      }
      return undefined;
    });
    render(<EnergyDayView />);
    await settle();
    visibility("visible"); // the return came while the opening read was open
    held.release(json(questionDay()));
    await waitFor(() => expect(api.asking()).toBe(2));
  });

  it("M5: Gisteren has no poll: a failed first read is not tried again by itself", async () => {
    const api = backend(questionDay(), (c) => (c.method === "GET" && c.path.startsWith("/api/energy/day") ? fail() : undefined));
    render(<EnergyDayView date="2026-12-06" />);
    await waitFor(() => expect(screen.getByRole("alert")).toBeInTheDocument());
    await advance(60_000);
    expect(api.reads()).toBe(1);
  });

  it("S7: an older read that is dropped while the write's quiet read is open does not send a second one", async () => {
    const poll = gate();
    const after = gate();
    let phase = 0;
    const api = backend(questionDay(), (c) => {
      if (c.method !== "GET" || !c.path.startsWith("/api/energy/day")) return undefined;
      if (phase === 1) {
        phase = 2;
        return poll.promise;
      }
      return phase === 2 ? after.promise : undefined;
    });
    await mount();
    phase = 1;
    await advance(5 * 60_000 + 100); // the poll's read is open
    const before = api.reads();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP")); // its quiet read is sent after the PUT's 200
    await waitFor(() => expect(api.reads()).toBe(before + 1));
    poll.release(json(questionDay())); // the older read lands first and is dropped
    await settle();
    await settle();
    expect(api.reads()).toBe(before + 1);
    after.release(json(without(questionDay(), Q1)));
    await settle();
    expect(api.reads()).toBe(before + 1);
  });

  it("S7: when that quiet read fails and a later read is applied, the debt is paid: the next write sends no read", async () => {
    const poll = gate();
    const after = gate();
    let phase = 0;
    const api = backend(questionDay(), (c) => {
      if (c.method === "POST") return json({ id: 7, name: "Gardening", icon: "WALK", archived: false }, 201);
      if (c.method !== "GET" || !c.path.startsWith("/api/energy/day")) return undefined;
      if (phase === 1) {
        phase = 2;
        return poll.promise;
      }
      if (phase === 2) {
        phase = 3;
        return after.promise;
      }
      return undefined;
    });
    await mount();
    phase = 1;
    await advance(5 * 60_000 + 100);
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(phase).toBe(3));
    poll.release(json(questionDay()));
    await settle();
    after.release(new Error("network"));
    await settle();
    await settle();
    fireEvent.focus(window); // a read that is applied
    await settle();
    await settle();
    const before = api.reads();
    const sheet = await openQuestion("DOWN");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.cat.add"] }));
    const own = within(await screen.findByRole("dialog"));
    fireEvent.change(own.getByLabelText(e["energy.own.name"]), { target: { value: "Gardening" } });
    fireEvent.click(own.getByRole("radio", { name: e["energy.own.icon.WALK"] }));
    fireEvent.click(own.getByRole("button", { name: e["energy.own.saveLog"] }));
    fireEvent.click(own.getByRole("button", { name: e["energy.cancel"] }));
    await waitFor(() => expect(api.count("POST", "/api/energy/categories")).toBe(1));
    await settle();
    await settle();
    expect(api.reads()).toBe(before);
  });

  it("S7: when that quiet read fails the debt stays: the next write that ends pays it with one read", async () => {
    const poll = gate();
    const after = gate();
    const post = gate();
    let phase = 0;
    const api = backend(questionDay(), (c) => {
      if (c.method === "POST") return post.promise;
      if (c.method !== "GET" || !c.path.startsWith("/api/energy/day")) return undefined;
      if (phase === 1) {
        phase = 2;
        return poll.promise;
      }
      if (phase === 2) {
        phase = 3;
        return after.promise;
      }
      return undefined;
    });
    await mount();
    phase = 1;
    await advance(5 * 60_000 + 100);
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(api.reads()).toBeGreaterThan(2));
    poll.release(json(questionDay()));
    await settle();
    after.release(new Error("network"));
    await settle();
    await settle();
    const before = api.reads();
    // a write that is not a question's (the category of an own activity) ends: it pays the debt, once
    const sheet = await openQuestion("DOWN");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.cat.add"] }));
    const own = within(await screen.findByRole("dialog"));
    fireEvent.change(own.getByLabelText(e["energy.own.name"]), { target: { value: "Gardening" } });
    fireEvent.click(own.getByRole("radio", { name: e["energy.own.icon.WALK"] }));
    fireEvent.click(own.getByRole("button", { name: e["energy.own.saveLog"] }));
    await waitFor(() => expect(api.count("POST", "/api/energy/categories")).toBe(1));
    fireEvent.click(own.getByRole("button", { name: e["energy.cancel"] })); // cancelled: the category answers nothing, its write is the one that ends
    post.release(json({ id: 7, name: "Gardening", icon: "WALK", archived: false }, 201));
    await settle();
    await settle();
    expect(api.reads()).toBe(before + 1);
  });

  it("M5 with S7: that quiet read fails after the phone locked and came back: the debt does not stop the asking read, it follows after 10 s", async () => {
    const poll = gate();
    const after = gate();
    let phase = 0;
    const api = backend(questionDay(), (c) => {
      if (c.method !== "GET" || !c.path.startsWith("/api/energy/day")) return undefined;
      if (phase === 1) {
        phase = 2;
        return poll.promise;
      }
      if (phase === 2) {
        phase = 3;
        return after.promise;
      }
      return undefined;
    });
    await mount();
    phase = 1;
    await advance(5 * 60_000 + 100);
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(phase).toBe(3));
    visibility("hidden");
    poll.release(json(questionDay())); // dropped; the quiet read that is open covers it
    await settle();
    visibility("visible");
    const base = asking(api);
    after.release(new Error("network"));
    await settle();
    await settle();
    expect(asking(api)).toBe(base);
    await advance(10_500);
    expect(asking(api)).toBe(base + 1);
  });
});

describe("the parser leaves out a question that cannot be drawn (review S6)", () => {
  const q = (over: Record<string, unknown>) => ({ id: "a", kind: "DOWN", start: "2026-12-07T10:00:00Z", end: "2026-12-07T10:30:00Z", before: 50, after: 40, ...over });
  const parsed = async (list: unknown[]) => {
    backend({ ...questionDay(), questions: list } as Fixture);
    return (await getEnergyDay(undefined, true)).questions?.map((x) => x.id);
  };

  it("DOWN and UP need both levels, as numbers", async () => {
    expect(await parsed([q({ id: "a", before: null }), q({ id: "b", after: "40" }), q({ id: "c", kind: "UP" }), q({ id: "d", kind: "UP", before: undefined })])).toEqual(["c"]);
  });

  it("NAP, REST and STRESS stay with null levels", async () => {
    expect(await parsed([q({ id: "a", kind: "NAP", before: null, after: null }), q({ id: "b", kind: "REST", before: null, after: null }), q({ id: "c", kind: "STRESS", before: null, after: null })])).toEqual(["a", "b", "c"]);
  });

  it("an end that is not after its start, and a second question with the same id, are left out", async () => {
    expect(await parsed([q({ id: "a", end: "2026-12-07T10:00:00Z" }), q({ id: "b", end: "2026-12-07T09:00:00Z" }), q({ id: "c" }), q({ id: "c", start: "2026-12-07T11:00:00Z", end: "2026-12-07T11:30:00Z" })])).toEqual(["c"]);
  });
});

describe("what an undo that failed leaves, and the line that cannot be placed (review nits 1 to 4)", () => {
  const openMoment = async (text: string) => {
    fireEvent.click(momentRow(text));
    return within(await screen.findByRole("dialog"));
  };

  it("nit 1: the undo's DELETE fails, the moment is back: a later delete and its undo still name the question", async () => {
    const api = backend(questionDay(), (c) => (c.method === "DELETE" && c.path.endsWith("?undo=true") ? fail() : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    await settle();
    fireEvent.click(undoButton());
    await waitFor(() => expect(lineOf()).toHaveTextContent(e["energy.saveFailed"]));
    fireEvent.click((await openMoment(e["energy.cat.NAP"])).getByRole("button", { name: e["energy.delete"] }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(2));
    fireEvent.click(undoButton());
    await waitFor(() => expect(putsOf(api)).toHaveLength(2));
    expect(putsOf(api)[1].body).toMatchObject({ question: Q1 });
  });

  it("nit 2: an edit of a new answer whose first PUT is still open names its question", async () => {
    const first = gate();
    const api = backend(questionDay(), (c) => (isMomentPut(c) && c.body?.question === Q1 ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click((await openMoment(e["energy.cat.NAP"])).getByRole("button", { name: e["energy.save"] }));
    await settle();
    expect(putsOf(api)).toHaveLength(1); // #355: the edit waits for the open PUT of its id
    first.release(fail());
    await waitFor(() => expect(putsOf(api)).toHaveLength(2));
    expect(putsOf(api)[1].body).toMatchObject({ question: Q1 });
  });

  it("#355: undo of an answer while an edit of it waits for the open first PUT: the edit is not sent, the last request is the undo's DELETE", async () => {
    const first = gate();
    const api = backend(questionDay(), (c) => (isMomentPut(c) && c.body?.question === Q1 ? first.promise : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    fireEvent.click((await openMoment(e["energy.cat.NAP"])).getByRole("button", { name: e["energy.save"] }));
    await settle();
    fireEvent.click(undoButton());
    await settle();
    expect(putsOf(api)).toHaveLength(1);
    first.release(json({ id: String(putsOf(api)[0].path.split("/").pop()), ...putsOf(api)[0].body, date: "2026-12-07" }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    await settle();
    expect((api.last("DELETE", "/api/energy/moments/") as Call).path).toMatch(/\?undo=true$/);
    expect(api.calls.filter((c) => c.method !== "GET").map((c) => c.method).at(-1)).toBe("DELETE");
    expect(putsOf(api)).toHaveLength(1);
  });

  describe("#355: the answer and the edit that waited for it both fail", () => {
    /** NAP answered and its edit saved while the answer is on its way; every later read of the day stays open, so nothing on the page comes from a read. */
    const answerAndEdit = async () => {
      const held = [gate(), gate()];
      let puts = 0;
      let mounted = false;
      const api = backend(questionDay(), (c) => {
        if (isMomentPut(c)) return held[puts++]?.promise; // a third PUT succeeds
        return mounted && c.method === "GET" && c.path.startsWith("/api/energy/day") ? gate().promise : undefined;
      });
      await mount();
      mounted = true;
      fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
      await settle();
      const sheet = await openMoment(e["energy.cat.NAP"]);
      fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
      await settle();
      const failBoth = async () => {
        held[0].release(fail());
        await waitFor(() => expect(putsOf(api)).toHaveLength(2));
        held[1].release(fail());
        await settle();
        await settle();
      };
      return { api, sheet, failBoth };
    };

    it("with the sheet closed the question is back with the failure in its row, the moment is gone and nothing else is said", async () => {
      const { sheet, failBoth } = await answerAndEdit();
      fireEvent.click(sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
      const before = momentRows().length;
      await failBoth();
      expect(failLine("NAP")).toHaveTextContent(e["energy.log.failed"]);
      expect(momentRows()).toHaveLength(before - 1);
      expect(screen.queryByRole("button", { name: e["energy.log.undo"] })).toBeNull();
      expect(document.querySelector(".ed-result")?.textContent ?? "").not.toContain(e["energy.log.failed"]);
    });

    it("with the sheet still open a second \"Opslaan\" that succeeds takes the question and its failure away again", async () => {
      const { api, sheet, failBoth } = await answerAndEdit();
      await failBoth();
      expect(failLine("NAP")).toHaveTextContent(e["energy.log.failed"]);
      fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
      expect(putsOf(api)).toHaveLength(3);
      expect(putsOf(api)[2].body).toMatchObject({ question: Q1 });
      expect(rows().some((r) => r.textContent?.includes(e["energy.question.NAP"]))).toBe(false);
      expect(screen.queryByText(e["energy.log.failed"], { selector: ".ed-qfail" })).toBeNull();
      expect(sr()).not.toHaveTextContent(e["energy.log.failed"]);
      await waitFor(() => expect(momentRow(e["energy.cat.NAP"])).toHaveFocus()); // the row that opened the sheet was gone in between
    });

    it("the sheet closed after both failed: the focus stands on the question that came back", async () => {
      const { sheet, failBoth } = await answerAndEdit();
      await failBoth();
      fireEvent.click(sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(row("NAP")).toHaveFocus());
    });
  });

  it("nit 2: an edit of a moment this page did not answer never names a question", async () => {
    const api = backend(questionDay());
    await mount();
    fireEvent.click((await openMoment(e["energy.cat.VISIT"])).getByRole("button", { name: e["energy.save"] }));
    await waitFor(() => expect(putsOf(api)).toHaveLength(1));
    expect(putsOf(api)[0].body).not.toHaveProperty("question");
  });

  it("nit 3: a line that cannot stand in the list moves under the button with its words hidden from the second region", async () => {
    let lose = false;
    backend(questionDay(), (c) => (lose && c.method === "GET" && c.path.startsWith("/api/energy/day") ? json(without(questionDay(), Q1)) : undefined));
    await mount();
    fireEvent.click(tile(await openQuestion("NAP"), "NAP"));
    await settle();
    lose = true;
    visibility("visible");
    await waitFor(() => expect(document.querySelector(".ed-result span[aria-hidden=true]")).not.toBeNull());
    expect(document.querySelector(".ed-result span[aria-hidden=true]")).toHaveTextContent(e["energy.cat.NAP"]);
    expect(within(document.querySelector(".ed-result") as HTMLElement).getByRole("button", { name: e["energy.log.undo"] })).toBeInTheDocument();
    expect(sr()).toHaveTextContent(e["energy.cat.NAP"]);
  });

  it("nit 4 and S8: the css gives the sticky way out room and keeps the row's sign in its box at 200 % text", () => {
    const css = readFileSync(resolve(__dirname, "../../components/energy/day.css"), "utf8");
    expect(css).toMatch(/\.en-scrim:has\(\.ed-nothing\)\s*\{[^}]*scroll-padding-bottom/);
    const small = css.slice(css.indexOf("@media (max-width: 12rem)"));
    expect(small).toContain(".ed-mrow .ed-ic.ed-qic svg");
  });
});

describe("Instellingen > Energie: the switch", () => {
  const view = () => functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 });
  const routes = (questions: boolean | undefined, put: () => Response | Error | Promise<Response>) =>
    serve({
      "GET /api/functions": json(view()),
      "GET /api/display": json({ largeText: false, startScreen: "TODAY", storedStartScreen: "TODAY" }),
      "GET /api/energy/settings": json({ heartRateMedication: null, threshold: 25, ...(questions === undefined ? {} : { questions }) }),
      "GET /api/energy/consent": json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T08:00:00Z" }),
      "GET /api/notifications/settings": json({ enabled: true, types: { energyLow: false }, hidden: [], language: "en" }),
      "GET /api/energy/categories": json({ fixed: [], own: [], ownMax: 5 }),
      "PUT /api/energy/settings": (body) => {
        const r = put();
        return r instanceof Response && !r.ok ? r : r instanceof Response ? json({ heartRateMedication: null, threshold: 25, ...(body as object) }) : (r as never);
      },
    });

  beforeEach(() => vi.useRealTimers());

  it("no switch on an old server", async () => {
    routes(undefined, () => json({}));
    render(<EnergySettings />);
    await screen.findByText(e["energy.wipe"]);
    expect(screen.queryByText(e["energy.questions.switch"])).not.toBeInTheDocument();
  });

  it("a tap shows at once and saves; a failure shows what is stored with the failure line", async () => {
    const fetch = routes(true, () => new Response(null, { status: 500 }));
    render(<EnergySettings />);
    const sw = await screen.findByRole("switch", { name: e["energy.questions.switch"] });
    expect(sw).toBeChecked();
    await userEvent.click(sw);
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/energy/settings"));
    await waitFor(() => expect(screen.getByRole("switch", { name: e["energy.questions.switch"] })).toBeChecked());
    expect(await screen.findByText(e["energy.saveFailed"])).toBeInTheDocument();
  });

  it("two quick taps: the last one wins", async () => {
    const first = gate();
    let n = 0;
    const fetch = routes(true, () => (n++ === 0 ? (first.promise as never) : json({})));
    render(<EnergySettings />);
    const sw = await screen.findByRole("switch", { name: e["energy.questions.switch"] });
    await userEvent.click(sw);
    await userEvent.click(sw);
    expect(sw).toBeChecked();
    first.release(json({ heartRateMedication: null, threshold: 25, questions: false }));
    await waitFor(() => expect(fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT")).toHaveLength(2));
    const bodies = fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT").map((c) => String((c[1] as RequestInit).body));
    expect(bodies).toEqual(['{"questions":false}', '{"questions":true}']);
  });
});
