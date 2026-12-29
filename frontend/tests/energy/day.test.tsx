// ADR 0034 sections 5-6 and 11 (E8b): the Energie day screen. The days are the E5 contract fixtures (docs/adr/0034-fixtures), the clock is
// theirs (2026-12-07 13:55Z = 14:55 in Amsterdam), the backend is a stub fetch that records every call and can hold an answer.
process.env.TZ = "Europe/Amsterdam";

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { LangProvider } from "@/components/i18n/LangProvider";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture, fixture35, type Fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

type Call = { method: string; path: string; body: Record<string, unknown> | undefined };
type Answer = Response | Error | Promise<Response | Error> | undefined;

/** A held answer: the test releases it when it wants the server to "answer". */
function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

function backend(day: Fixture, handler: (c: Call) => Answer = () => undefined) {
  const calls: Call[] = [];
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
      if (call.method === "GET" && path.startsWith("/api/energy/day")) return json(day);
      if (call.method === "GET" && path === "/api/energy/categories") return json(fixture("energy-categories"));
      if (call.method === "PUT" && path.startsWith("/api/energy/moments/")) return json({ id: path.split("/").pop(), ...call.body, date: "2026-12-07" });
      if (call.method === "POST" && path === "/api/energy/categories") return json({ id: 7, ...call.body }, 201);
      if (call.method === "DELETE") return new Response(null, { status: 204 });
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  return {
    calls,
    count: (method: string, prefix: string) => calls.filter((c) => c.method === method && c.path.startsWith(prefix)).length,
    last: (method: string, prefix: string) => calls.filter((c) => c.method === method && c.path.startsWith(prefix)).at(-1),
  };
}

const fail = () => json({ code: "X" }, 500);
/** The big number on screen (the same level also shows in other rows, so it is read from its own element). */
const shown = () => document.querySelector(".ed-num b")?.textContent ?? null;
const settle = () => act(async () => undefined);
const advance = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));
const mount = async (date?: string) => {
  const view = render(<EnergyDayView date={date} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const openGrid = async (text = e["energy.log.ask"]) => {
  fireEvent.click(screen.getByRole("button", { name: text }));
  return within(await screen.findByRole("dialog"));
};
const visibility = (state: "visible" | "hidden") => {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => state });
  document.dispatchEvent(new Event("visibilitychange"));
};

beforeEach(() => clock());
afterEach(() => {
  vi.useRealTimers();
  visibility("visible");
});

describe("logging a moment", () => {
  it("one tap stores a moment at now with a client id and offers undo for ten seconds", async () => {
    const api = backend(fixture("energy-day-ok-fine"));
    await mount();
    const grid = await openGrid();
    fireEvent.click(grid.getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    const put = api.last("PUT", "/api/energy/moments/") as Call;
    expect(put.path.split("/").pop()).toMatch(UUID);
    expect(put.body).toMatchObject({ category: "NAP", ownCategory: null, minutes: null });
    expect(put.body?.at).toMatch(/^2026-12-07T13:55:0\d\.\d{3}Z$/); // now, to the second (the fake clock also runs a little with real time)
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    const line = screen.getByRole("status");
    expect(line).toHaveTextContent("Logged: Nap at 14:55.");
    expect(within(line).getByRole("button", { name: e["energy.log.undo"] })).toBeInTheDocument();
    await advance(9_000);
    expect(within(screen.getByRole("status")).queryByRole("button", { name: e["energy.log.undo"] })).toBeInTheDocument();
    await advance(1_500);
    expect(within(screen.getByRole("status")).queryByRole("button", { name: e["energy.log.undo"] })).not.toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Logged: Nap at 14:55."); // the line stays, the verb goes
  });

  it("a retried tap does not log twice", async () => {
    let first = true;
    const api = backend(fixture("energy-day-ok-fine"), (c) => {
      if (c.method === "PUT" && first) {
        first = false;
        return new TypeError("network");
      }
      return undefined;
    });
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent(e["energy.log.failed"]));
    await advance(50_000);
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
    const puts = api.calls.filter((c) => c.method === "PUT");
    expect(puts[1].path).toBe(puts[0].path); // the same client id: the server stores one row
    expect(puts[1].body).toMatchObject({ category: "NAP", ownCategory: null, minutes: null });
    // a deliberate tap 50 s later is "now" again: the id is kept, the time is not
    expect(Date.parse(puts[1].body?.at as string) - Date.parse(puts[0].body?.at as string)).toBeGreaterThanOrEqual(50_000);
  });

  it("a retried tap while the first PUT is still on its way: undo waits for both PUTs before the DELETE", async () => {
    const held = [gate(), gate()];
    let n = 0;
    const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" ? held[n++]?.promise : undefined));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await settle();
    expect(api.count("PUT", "/api/energy/moments/")).toBe(1); // the retry stands in the line of its id: it goes when the first has ended
    fireEvent.click(within(screen.getByRole("status")).getByRole("button", { name: e["energy.log.undo"] }));
    const ok = (c: Call) => json({ id: c.path.split("/").pop(), ...c.body, date: "2026-12-07" });
    held[0].release(ok(api.calls.filter((c) => c.method === "PUT")[0]));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
    const puts = api.calls.filter((c) => c.method === "PUT");
    expect(puts[1].path).toBe(puts[0].path);
    await settle();
    expect(api.count("DELETE", "/api/energy/moments/")).toBe(0); // the DELETE waits for the second PUT too
    held[1].release(ok(puts[1]));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
  });

  it("a failed tap shows no moment and says it was not logged", async () => {
    const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" ? fail() : undefined));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent(e["energy.log.failed"]));
    expect(screen.getByText(e["energy.moments.none"])).toBeInTheDocument();
    await waitFor(() => expect(api.count("GET", "/api/energy/day")).toBe(2)); // one read after the failed write
  });

  it("undo removes the moment with a DELETE of the same id", async () => {
    const api = backend(fixture("energy-day-ok-fine"));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(within(screen.getByRole("status")).getByRole("button", { name: e["energy.log.undo"] }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    expect((api.last("DELETE", "/api/energy/moments/") as Call).path).toBe((api.last("PUT", "/api/energy/moments/") as Call).path);
    expect(screen.getByRole("status")).toHaveTextContent(e["energy.log.undone"]);
    expect(screen.getByText(e["energy.moments.none"])).toBeInTheDocument();
  });

  it("an undo tapped while the PUT is still on its way deletes only after the PUT answered", async () => {
    const held = gate();
    const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" ? held.promise : undefined));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(within(screen.getByRole("status")).getByRole("button", { name: e["energy.log.undo"] }));
    await settle();
    expect(api.count("DELETE", "/api/energy/moments/")).toBe(0);
    const put = api.last("PUT", "/api/energy/moments/") as Call;
    held.release(json({ id: put.path.split("/").pop(), ...put.body, date: "2026-12-07" }));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
  });

  it("an edit of the time while the first PUT of the moment is open is sent only after it ended, and the edit's time wins", async () => {
    const held = gate();
    let n = 0;
    const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" && n++ === 0 ? held.promise : undefined));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    fireEvent.click(await screen.findByRole("button", { name: /^Nap\s*14:55/ }));
    const sheet = within(await screen.findByRole("dialog"));
    fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "14:30" } });
    fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
    await settle();
    expect(api.count("PUT", "/api/energy/moments/")).toBe(1); // the edit waits
    const first = api.calls.filter((c) => c.method === "PUT")[0];
    held.release(json({ id: first.path.split("/").pop(), ...first.body, date: "2026-12-07" }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
    const puts = api.calls.filter((c) => c.method === "PUT");
    expect(puts[1].path).toBe(puts[0].path);
    expect(String(puts[1].body?.at)).toMatch(/T13:30:00\.000Z$/);
    await waitFor(() => expect(screen.getByRole("button", { name: /^Nap\s*14:30/ })).toBeInTheDocument());
  });

  describe("the writes of one moment go one after the other (ADR 0034 section 20.14, #355)", () => {
    const ok = (c: Call) => json({ id: c.path.split("/").pop(), ...c.body, date: "2026-12-07" });
    /** A new moment whose first PUT is held; its row is open in the moment sheet with the time changed and "Opslaan" tapped (the edit waits). */
    async function editWaiting(time: string) {
      const held = gate();
      let n = 0;
      const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" && n++ === 0 ? held.promise : undefined));
      await mount();
      fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
      await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
      const edit = async (t: string) => {
        fireEvent.click(await screen.findByRole("button", { name: /^Nap\s*\d\d:\d\d/ }));
        const sheet = within(await screen.findByRole("dialog"));
        fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: t } });
        fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
        await settle();
        return sheet;
      };
      const sheet = await edit(time);
      return { held, api, sheet, edit, first: () => api.calls.filter((c) => c.method === "PUT")[0] };
    }
    const undo = () => fireEvent.click(within(screen.getByRole("status", { hidden: true })).getByRole("button", { name: e["energy.log.undo"], hidden: true }));
    const methods = (api: { calls: Call[] }) => api.calls.filter((c) => c.method !== "GET").map((c) => c.method);

    it("an edit, then \"Ongedaan maken\": the edit is not sent, the last request is the DELETE", async () => {
      const t = await editWaiting("14:30");
      undo();
      t.held.release(ok(t.first()));
      await waitFor(() => expect(t.api.count("DELETE", "/api/energy/moments/")).toBe(1));
      await settle();
      expect(methods(t.api)).toEqual(["PUT", "DELETE"]);
    });

    it("an edit, then \"Verwijderen\" in the sheet: the edit is not sent, the last request is the DELETE", async () => {
      const t = await editWaiting("14:30");
      fireEvent.click(t.sheet.getByRole("button", { name: e["energy.delete"] }));
      t.held.release(ok(t.first()));
      await waitFor(() => expect(t.api.count("DELETE", "/api/energy/moments/")).toBe(1));
      await settle();
      expect(methods(t.api)).toEqual(["PUT", "DELETE"]);
    });

    it("two edits while the first PUT is open: only the newest arrives", async () => {
      const t = await editWaiting("14:30");
      fireEvent.click(t.sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
      await t.edit("14:20");
      t.held.release(ok(t.first()));
      await waitFor(() => expect(t.api.count("PUT", "/api/energy/moments/")).toBe(2));
      await settle();
      const puts = t.api.calls.filter((c) => c.method === "PUT");
      expect(puts).toHaveLength(2);
      expect(String(puts[1].body?.at)).toMatch(/T13:20:00\.000Z$/);
    });

    it("closing the sheet does not take a tapped Opslaan back: the edit is still sent", async () => {
      const t = await editWaiting("14:30");
      fireEvent.click(t.sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
      t.held.release(ok(t.first()));
      await waitFor(() => expect(t.api.count("PUT", "/api/energy/moments/")).toBe(2));
      expect(String((t.api.last("PUT", "/api/energy/moments/") as Call).body?.at)).toMatch(/T13:30:00\.000Z$/);
      expect(await screen.findByRole("button", { name: /^Nap\s*14:30/ })).toBeInTheDocument(); // the answer lands on the row, the sheet is gone
    });

    it("the same tile tapped again after an edit is a new moment: the edit is sent and keeps its time", async () => {
      const t = await editWaiting("14:30");
      fireEvent.click(t.sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
      fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
      t.held.release(ok(t.first()));
      await waitFor(() => expect(t.api.count("PUT", "/api/energy/moments/")).toBe(3));
      const puts = t.api.calls.filter((c) => c.method === "PUT");
      const same = puts.filter((c) => c.path === t.first().path);
      expect(same).toHaveLength(2);
      expect(String(same[1].body?.at)).toMatch(/T13:30:00\.000Z$/);
    });

    it("a delete, then undo of it while the DELETE is open: the PUT goes only after the DELETE has ended", async () => {
      const held = gate();
      const api = backend(fixture("energy-day-ok-mixed"), (c) => (c.method === "DELETE" ? held.promise : undefined));
      await mount();
      fireEvent.click(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ }));
      fireEvent.click(await screen.findByRole("button", { name: e["energy.delete"] }));
      await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
      fireEvent.click(within(screen.getByRole("status")).getByRole("button", { name: e["energy.log.undo"] }));
      await settle();
      expect(api.count("PUT", "/api/energy/moments/")).toBe(0);
      held.release(new Response(null, { status: 204 }));
      await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
      expect(methods(api)).toEqual(["DELETE", "PUT"]);
    });

    it("a failed DELETE after a skipped edit brings back the moment as the server has it (the first save's time)", async () => {
      const t = await editWaiting("14:30");
      const first = t.first();
      undo();
      // the DELETE fails; the server still holds the first save
      vi.stubGlobal("fetch", vi.fn(async (path: string, init?: RequestInit) => (init?.method === "DELETE" ? fail() : path.startsWith("/api/energy/day") ? json({ ...fixture("energy-day-ok-fine"), moments: [{ id: first.path.split("/").pop(), ...first.body, effect: null, asked: false }] }) : json({ code: "X" }, 500))));
      t.held.release(ok(first));
      await waitFor(() => expect(screen.getByRole("status", { hidden: true })).toHaveTextContent(e["energy.saveFailed"]));
      expect(screen.getByRole("button", { name: /^Nap\s*14:55/, hidden: true })).toBeInTheDocument();
    });

    const line = () => screen.getByRole("status", { hidden: true });
    const closeSheet = async (sheet: ReturnType<typeof within>) => {
      fireEvent.click(sheet.getByRole("button", { name: e["energy.cancel"] }));
      await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    };
    /** The nap of 13:00 in the mixed day, moved to `time` in its sheet, "Opslaan" tapped. */
    async function moveNap(time: string) {
      fireEvent.click(await screen.findByRole("button", { name: /^Nap\s*40 min\s*13:00/ }));
      const sheet = within(await screen.findByRole("dialog"));
      fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: time } });
      fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
      await settle();
      return sheet;
    }
    /** "Gisteren": a new nap at 15:00, "Opslaan" tapped. */
    async function newYesterday() {
      await mount("2026-12-06");
      fireEvent.click((await openGrid(e["energy.log.askYesterday"])).getByRole("button", { name: e["energy.cat.NAP"] }));
      const sheet = within(await screen.findByRole("dialog"));
      fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "15:00" } });
      fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
      await settle();
      return sheet;
    }

    it("a delete after an edit that was already sent, then its undo: the edit's time is put back, never the old one", async () => {
      const held = gate();
      let n = 0;
      const api = backend(fixture("energy-day-ok-mixed"), (c) => (c.method === "PUT" && n++ === 0 ? held.promise : undefined));
      await mount();
      await closeSheet(await moveNap("13:20"));
      expect(api.count("PUT", "/api/energy/moments/")).toBe(1); // on its way; the row still says 13:00
      fireEvent.click(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ }));
      fireEvent.click(await screen.findByRole("button", { name: e["energy.delete"] }));
      held.release(ok(api.last("PUT", "/api/energy/moments/") as Call));
      await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
      await settle();
      fireEvent.click(within(line()).getByRole("button", { name: e["energy.log.undo"] }));
      await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
      expect(String((api.last("PUT", "/api/energy/moments/") as Call).body?.at)).toMatch(/T12:20:00/);
      expect(await screen.findByRole("button", { name: /^Nap\s*40 min\s*13:20/ })).toBeInTheDocument();
    });

    it("a failed DELETE brings back what the last read showed, not an older answer to a save", async () => {
      const day = fixture("energy-day-ok-mixed") as Fixture & { moments: { category: string | null; at: string }[] };
      const elsewhere = { ...day, moments: day.moments.map((m) => (m.category === "NAP" ? { ...m, at: "2026-12-07T12:45:00Z" } : m)) };
      const after = gate();
      let reads = 0;
      const api = backend(day, (c) => {
        if (c.method === "DELETE") return fail();
        if (c.method === "GET" && c.path.startsWith("/api/energy/day")) return ++reads === 1 ? json(day) : reads === 2 ? json(elsewhere) : after.promise;
        return undefined;
      });
      await mount();
      await moveNap("13:20"); // the answer to this save is kept
      await screen.findByRole("button", { name: /^Nap\s*40 min\s*13:20/ });
      window.dispatchEvent(new Event("focus")); // another device moved it to 13:45 since
      fireEvent.click(await screen.findByRole("button", { name: /^Nap\s*40 min\s*13:45/ }));
      fireEvent.click(await screen.findByRole("button", { name: e["energy.delete"] }));
      await waitFor(() => expect(line()).toHaveTextContent(e["energy.saveFailed"]));
      expect(api.count("DELETE", "/api/energy/moments/")).toBe(1);
      expect(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:45/ })).toBeInTheDocument();
      after.release(json(elsewhere));
      await settle();
    });

    it("a new moment whose save fails after its sheet was closed: the page says it was not logged", async () => {
      const held = gate();
      backend(fixture("energy-day-yesterday"), (c) => (c.method === "PUT" ? held.promise : undefined));
      await closeSheet(await newYesterday());
      held.release(fail());
      await waitFor(() => expect(line()).toHaveTextContent(e["energy.log.failed"]));
      expect(screen.queryByRole("button", { name: /^Nap/ })).not.toBeInTheDocument();
    });

    it("an edit that fails after its sheet was closed: the page says it was not saved and the row keeps its time; with the sheet open only the sheet says it", async () => {
      const held = [gate(), gate()];
      let n = 0;
      backend(fixture("energy-day-ok-mixed"), (c) => (c.method === "PUT" ? held[n++].promise : undefined));
      await mount();
      await closeSheet(await moveNap("13:20"));
      held[0].release(fail());
      await waitFor(() => expect(line()).toHaveTextContent(e["energy.saveFailed"]));
      expect(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ })).toBeInTheDocument();
      cleanup();
      n = 1;
      await mount();
      const sheet = await moveNap("13:20");
      held[1].release(fail());
      expect(await sheet.findByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
      expect(screen.queryByText(e["energy.saveFailed"], { selector: "[role=status] *, [role=status]" })).toBeNull();
    });

    it("a stored edit whose sheet was closed and then one that fails: the row shows the stored time", async () => {
      const held = [gate(), gate()];
      const puts: Call[] = [];
      let mounted = false;
      backend(fixture("energy-day-ok-mixed"), (c) => {
        if (c.method === "PUT") return held[puts.push(c) - 1].promise;
        return mounted && c.method === "GET" && c.path.startsWith("/api/energy/day") ? gate().promise : undefined;
      });
      await mount();
      mounted = true;
      await closeSheet(await moveNap("13:20"));
      await closeSheet(await moveNap("13:40"));
      held[0].release(ok(puts[0]));
      await waitFor(() => expect(puts).toHaveLength(2));
      held[1].release(fail());
      await waitFor(() => expect(line()).toHaveTextContent(e["energy.saveFailed"]));
      expect(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:20/ })).toBeInTheDocument();
    });

    it("the first save fails and then the edit that waited too: the row and its \"logged\" line go, the page says it was not logged", async () => {
      const held = [gate(), gate()];
      let n = 0;
      const api = backend(fixture("energy-day-ok-fine"), (c) => (c.method === "PUT" ? held[n++].promise : undefined));
      await mount();
      fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
      fireEvent.click(await screen.findByRole("button", { name: /^Nap\s*14:55/ }));
      const sheet = within(await screen.findByRole("dialog"));
      fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "14:30" } });
      fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
      await settle();
      await closeSheet(sheet);
      held[0].release(fail());
      await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(2));
      held[1].release(fail());
      await waitFor(() => expect(line()).toHaveTextContent(e["energy.log.failed"]));
      expect(within(line()).queryByRole("button")).toBeNull(); // no undo of a moment that does not exist
      expect(screen.queryByRole("button", { name: /^Nap/ })).not.toBeInTheDocument();
    });

    it("the late answer of a closed sheet adds its row, but takes neither a newer line with its undo nor another open sheet away", async () => {
      const held = gate();
      backend(fixture("energy-day-yesterday"), (c) => (c.method === "PUT" ? held.promise.then((r) => r) : undefined));
      await closeSheet(await newYesterday());
      const put = vi.mocked(fetch).mock.calls.find(([, init]) => init?.method === "PUT") as [string, RequestInit];
      fireEvent.click(screen.getAllByRole("button", { name: /16:00/ })[0]);
      fireEvent.click(await screen.findByRole("button", { name: e["energy.delete"] }));
      await waitFor(() => expect(line()).toHaveTextContent(/^Deleted/));
      await openGrid(e["energy.log.askYesterday"]);
      held.release(json({ id: put[0].split("/").pop(), ...JSON.parse(String(put[1].body)), date: "2026-12-06" }));
      expect(await screen.findByRole("button", { name: /^Nap\s*15:00/, hidden: true })).toBeInTheDocument();
      expect(line()).toHaveTextContent(/^Deleted/);
      expect(within(line()).getByRole("button", { name: e["energy.log.undo"], hidden: true })).toBeInTheDocument();
      expect(screen.getByRole("dialog")).toBeInTheDocument();
    });
  });

  it("a failed undo says \"Niet opgeslagen\" with the energy word and puts the moment back", async () => {
    const day = fixture("energy-day-ok-fine");
    const stored: Record<string, unknown>[] = [];
    backend(day, (c) => {
      if (c.method === "DELETE") return fail(); // the row stays on the server
      if (c.method === "PUT") stored.push({ id: c.path.split("/").pop(), ...c.body });
      // after a PUT the server's day lists the moment (a read after the failed DELETE must say so)
      if (c.method === "GET" && c.path.startsWith("/api/energy/day")) return json({ ...day, moments: stored });
      return undefined;
    });
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(screen.getByRole("button", { name: /^Nap\s*14:55/ })).toBeInTheDocument());
    fireEvent.click(within(screen.getByRole("status")).getByRole("button", { name: e["energy.log.undo"] }));
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent(e["energy.saveFailed"]));
    expect(e["energy.saveFailed"]).toBe("Not saved.");
    expect(screen.getByRole("button", { name: /^Nap\s*14:55/ })).toBeInTheDocument();
  });

  it("a failed move in the moment sheet says it was not saved", async () => {
    backend(fixture("energy-day-ok-mixed"), (c) => (c.method === "PUT" ? fail() : undefined));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ }));
    const sheet = within(await screen.findByRole("dialog"));
    fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "13:30" } });
    fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
    expect(await sheet.findByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
  });

  it("an own activity is created and logged in one go", async () => {
    const api = backend(fixture("energy-day-ok-fine"));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.add"] }));
    const sheet = within(await screen.findByRole("dialog"));
    fireEvent.change(sheet.getByLabelText(e["energy.own.name"]), { target: { value: "Lezen" } });
    fireEvent.click(sheet.getByRole("radio", { name: e["energy.own.icon.BOOK"] }));
    fireEvent.click(sheet.getByRole("button", { name: e["energy.own.saveLog"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    expect(api.last("POST", "/api/energy/categories")?.body).toEqual({ name: "Lezen", icon: "BOOK" });
    expect((api.last("PUT", "/api/energy/moments/") as Call).body).toMatchObject({ category: null, ownCategory: 7, minutes: null });
    expect(screen.getByRole("status")).toHaveTextContent("Logged: Lezen at 14:55.");
  });
});

describe("the moment sheet", () => {
  it("saves a new time and duration", async () => {
    const api = backend(fixture("energy-day-ok-mixed"));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ }));
    const sheet = within(await screen.findByRole("dialog"));
    fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "13:30" } });
    fireEvent.click(sheet.getByRole("radio", { name: "30 min" }));
    fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    const put = api.last("PUT", "/api/energy/moments/") as Call;
    expect(put.path).toBe("/api/energy/moments/8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f03");
    expect(put.body).toEqual({ category: "NAP", ownCategory: null, at: "2026-12-07T12:30:00.000Z", minutes: 30 });
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it("deleting offers undo, and undo puts the same moment back", async () => {
    const api = backend(fixture("energy-day-ok-mixed"));
    const { container } = await mount();
    const nap = screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ });
    nap.focus();
    fireEvent.click(nap);
    fireEvent.click((await screen.findByRole("button", { name: e["energy.delete"] })));
    await waitFor(() => expect(api.count("DELETE", "/api/energy/moments/")).toBe(1));
    await waitFor(() => expect(container.querySelector(".ed-done h2")).toHaveFocus()); // sheet and row are both gone
    const line = screen.getByRole("status");
    expect(line).toHaveTextContent("Deleted: Nap.");
    fireEvent.click(within(line).getByRole("button", { name: e["energy.log.undo"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    expect(api.last("PUT", "/api/energy/moments/")).toMatchObject({
      path: "/api/energy/moments/8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f03",
      body: { category: "NAP", ownCategory: null, at: "2026-12-07T12:00:00Z", minutes: 40 },
    });
    expect(screen.getByRole("button", { name: /^Nap\s*40 min\s*13:00/ })).toBeInTheDocument();
  });
});

describe("the chart", () => {
  it("the chart draws one line, the threshold and one marker per moment", async () => {
    backend(fixture("energy-day-ok-fine"));
    const fine = await mount();
    expect(fine.container.querySelectorAll("path.ed-line")).toHaveLength(1); // 56 points, no gap over an hour: one line
    expect(fine.container.querySelectorAll("line.ed-limit")).toHaveLength(1);
    expect(screen.getByText(`Your limit 25`)).toBeInTheDocument(); // named in the key above the plot
    fine.unmount();
    backend(fixture("energy-day-ok-mixed"));
    const mixed = await mount();
    expect(mixed.container.querySelectorAll("line.ed-limit")).toHaveLength(1);
    // 11:00, 13:00 and 13:30 are within a tap area of each other on a phone-wide plot: one marker on the line, one count for the two after it
    expect(mixed.container.querySelectorAll("button.ed-marker")).toHaveLength(2);
  });

  it("one marker per moment where they are far enough apart", async () => {
    const day = fixture("energy-day-ok-mixed");
    const moments = (day.moments as { id: string; at: string }[]).map((m, i) => ({ ...m, at: ["2026-12-07T04:00:00Z", "2026-12-07T09:00:00Z", "2026-12-07T14:00:00Z"][i] }));
    backend({ ...day, moments });
    const { container } = await mount();
    expect(container.querySelectorAll("button.ed-marker")).toHaveLength(3);
  });

  // D13: the boundary is the server's `curve.firstOwnAt`; the variants below are made in the test from the fixture's objects.
  const withCurve = (curve: Record<string, unknown>): Fixture => ({ ...fixture("energy-day-ok-mixed"), curve });
  const at = (hhmm: string) => `2026-12-07T${hhmm}:00Z`;
  const pts = (list: [string, number][]) => list.map(([t, level]) => ({ at: at(t), level }));
  const drawn = async (day: Fixture) => {
    backend(day);
    const view = await mount();
    const out = { paths: view.container.querySelectorAll("path.ed-line").length, dots: view.container.querySelectorAll(".ed-dot").length };
    view.unmount();
    return out;
  };

  it("a mixed day connects the Garmin night part up to firstOwnAt whatever its spacing", async () => {
    const day = fixture("energy-day-ok-mixed");
    const points = (day.curve as { points: unknown[] }).points;
    expect(await drawn(withCurve({ source: "MIXED", points, firstOwnAt: at("12:50") }))).toEqual({ paths: 1, dots: 0 });
    // no own point at all: the whole line is the Garmin part
    expect(await drawn(withCurve({ source: "MIXED", points, firstOwnAt: null }))).toEqual({ paths: 1, dots: 0 });
  });

  it("the break over an hour applies from the first own sample on, even when own samples are sparse", async () => {
    // Garmin until 06:00, then own samples 07:10, 08:50, 09:05: the 100-minute hole between own samples is not drawn
    const points = pts([["00:00", 45], ["03:00", 58], ["06:00", 62], ["07:10", 60], ["08:50", 50], ["09:05", 48]]);
    expect(await drawn(withCurve({ source: "MIXED", points, firstOwnAt: at("07:10") }))).toEqual({ paths: 2, dots: 0 });
  });

  it("without firstOwnAt (an older server) nothing over an hour is connected: sparse points show as dots", async () => {
    const points = (fixture("energy-day-ok-mixed").curve as { points: unknown[] }).points;
    // local 01:00 04:00 07:30 and 12:30 are alone; 10:45-11:15 and 13:50-14:30-14:45 are lines (gaps over an hour break)
    expect(await drawn(withCurve({ source: "MIXED", points }))).toEqual({ paths: 2, dots: 4 });
  });

  it("a GARMIN day breaks over an hour and ignores firstOwnAt", async () => {
    const points = pts([["06:00", 60], ["06:15", 61], ["09:00", 50], ["09:15", 49]]);
    expect(await drawn(withCurve({ source: "GARMIN", points, firstOwnAt: null }))).toEqual({ paths: 2, dots: 0 });
  });

  it("the chart has a text alternative", async () => {
    backend(fixture("energy-day-ok-mixed"));
    const { container } = await mount();
    expect(container.querySelector("svg.ed-plot")).toHaveAttribute("aria-hidden", "true");
    const caption = container.querySelector("figcaption") as HTMLElement;
    expect(caption).toHaveTextContent("Chart of your energy today.");
    expect(caption).toHaveTextContent("At waking 55.");
    expect(caption).toHaveTextContent("Now 22, around 14:45.");
    expect(caption).toHaveTextContent("Your limit is 25.");
    expect(caption).toHaveTextContent("Logged: Visit, Nap, Wandelen."); // fixed names and the own category's own name, in time order
    expect(screen.getByRole("button", { name: "Visit at 11:00. Edit" })).toBeInTheDocument();
  });
});

describe("the number", () => {
  it("shows the level, the time, the age and one comparison sentence", async () => {
    backend(fixture("energy-day-ok-mixed"));
    await mount();
    expect(shown()).toBe("22");
    const when = document.querySelector(".ed-when") as HTMLElement;
    expect(when).toHaveTextContent("around 14:45");
    expect(when).toHaveTextContent("10 min ago");
    expect(screen.getByText("Lower than you usually have around this time (31 to 45).")).toBeInTheDocument();
    expect(screen.getByText("Below your limit of 25.")).toBeInTheDocument();
    // no colour mark beside the number (colour carries no meaning here): the level and "of 100", nothing else
    expect(document.querySelector(".ed-num")?.children).toHaveLength(2);
  });

  it("a stale value shows the age and the stale line", async () => {
    backend(fixture("energy-day-stale"));
    await mount();
    expect(shown()).toBe("40");
    const when = document.querySelector(".ed-when") as HTMLElement;
    expect(when).toHaveTextContent("around 11:30");
    expect(when).toHaveTextContent("3 h ago");
    expect(when).toHaveClass("ed-stale");
    expect(screen.getByText(e["energy.stale"])).toBeInTheDocument();
    expect(screen.queryByText(/usually have around this time/)).not.toBeInTheDocument(); // the outlook line ("This morning: ... usually have") stays
    expect(screen.queryByText(/After 7 days/)).not.toBeInTheDocument();
  });

  it("the usual sentence and the learning line are only for a live number", async () => {
    backend(fixture("energy-day-no-data-yet"));
    await mount();
    expect(screen.queryByText(/usually have|After 7 days/)).not.toBeInTheDocument();
    expect(screen.getByText(e["energy.none"])).toBeInTheDocument();
  });

  it("without a Garmin the door goes to the key card on the settings page, not to a page that has none", async () => {
    backend(fixture("energy-day-no-garmin"));
    await mount();
    expect(screen.getByRole("link", { name: e["energy.noGarmin.connect"] })).toHaveAttribute("href", "/settings#garmin");
  });

  it("a changing number is never announced", async () => {
    let level = 29;
    const day = fixture("energy-day-ok-fine");
    backend(day, (c) => (c.method === "GET" && c.path.startsWith("/api/energy/day") ? json({ ...day, now: { ...(day.now as object), level } }) : undefined));
    const { container } = await mount();
    const num = () => container.querySelector(".ed-num") as HTMLElement;
    expect(num().closest("[aria-live],[role=status],[role=alert],[role=log]")).toBeNull();
    expect(container.querySelector("[aria-live]")).toBeNull();
    level = 33;
    await advance(300_000);
    expect(shown()).toBe("33"); // it moved on its own...
    expect(num().closest("[aria-live],[role=status],[role=alert],[role=log]")).toBeNull(); // ...and nobody was told
    expect(screen.getByRole("status")).toBeEmptyDOMElement();
  });
});

describe("the states", () => {
  it("no Garmin shows logging and the check only", async () => {
    backend(fixture("energy-day-no-garmin"));
    const { container } = await mount();
    expect(screen.getByText(b["battery.noGarmin"])).toBeInTheDocument(); // ADR 0035 7.6: the questions about body, feeling and mind work without Garmin
    expect(screen.queryByText(e["energy.noGarmin"])).not.toBeInTheDocument();
    expect(container.querySelector(".ed-num")).toBeNull();
    expect(container.querySelector("figure")).toBeNull();
    expect(screen.queryByText(e["energy.rows.title"])).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: e["energy.log.ask"] })).toBeInTheDocument();
    expect(screen.getByText("Rest")).toBeInTheDocument(); // the logged moment
    expect(screen.getByText(/Tiredness:/)).toHaveTextContent("Tiredness: A little tired"); // the old check of the deploy day (ADR 0035 3.4), read only
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toBeInTheDocument(); // and the new card
  });

  it("a consent that is missing offers the terms and shows no data", async () => {
    backend(fixture("energy-day-consent-missing"));
    await mount();
    expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument();
    expect(screen.getByText(e["energy.consentMissing.kept"])).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
  });

  it("a read that fails with nothing shown says so and tries again on request", async () => {
    let up = false;
    backend(fixture("energy-day-ok-fine"), (c) => (!up && c.path.startsWith("/api/energy/day") ? fail() : undefined));
    render(<EnergyDayView />);
    expect(await screen.findByText(e["energy.error"])).toBeInTheDocument();
    up = true;
    fireEvent.click(screen.getByRole("button", { name: e["energy.retry"] }));
    await waitFor(() => expect(shown()).toBe("29"));
  });

  it("yesterday has a back link, a chart and no number, and a new moment asks for a time first", async () => {
    const api = backend(fixture("energy-day-yesterday"));
    const { container } = await mount("2026-12-06");
    expect(api.calls[0].path).toBe("/api/energy/day?date=2026-12-06&questions=new"); // opening the page ("Gisteren" too) asks (ADR 0034 section 20.14)
    expect(container.querySelector(".ed-num")).toBeNull();
    expect(screen.getByRole("link", { name: new RegExp(e["energy.backToday"]) })).toHaveAttribute("href", "/energie");
    expect(screen.getByRole("link", { name: new RegExp(e["energy.backToday"]) })).toHaveClass("ed-back"); // sized by a class, not by its href
    expect(container.querySelector("figure.ed-chart")).not.toBeNull();
    const grid = await openGrid(e["energy.log.askYesterday"]);
    fireEvent.click(grid.getByRole("button", { name: e["energy.cat.NAP"] }));
    const sheet = within(await screen.findByRole("dialog"));
    expect(sheet.getByLabelText(e["energy.moment.time"])).toHaveValue("");
    fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
    expect(await sheet.findByText(e["energy.moment.error.time"])).toBeInTheDocument();
    expect(api.count("PUT", "/api/energy/moments/")).toBe(0);
    fireEvent.change(sheet.getByLabelText(e["energy.moment.time"]), { target: { value: "15:00" } });
    fireEvent.click(sheet.getByRole("button", { name: e["energy.save"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    expect((api.last("PUT", "/api/energy/moments/") as Call).body).toMatchObject({ category: "NAP", at: "2026-12-06T14:00:00.000Z" });
  });

  it("yesterday is not polled", async () => {
    const api = backend(fixture("energy-day-yesterday"));
    await mount("2026-12-06");
    await advance(900_000);
    expect(api.count("GET", "/api/energy/day")).toBe(1);
  });
});

describe("the card of the three parts: its place (ADR 0035 2.6)", () => {
  const order = (container: HTMLElement) => {
    const card = container.querySelector(".bt-card") as HTMLElement;
    const chart = container.querySelector(".ed-panel:not(.bt-card)") as HTMLElement;
    return card.compareDocumentPosition(chart) & Node.DOCUMENT_POSITION_FOLLOWING ? "card-first" : "chart-first";
  };

  it("the card moves up after 16:00 until complete", async () => {
    backend(fixture("energy-day-ok-fine"));
    const afternoon = await mount();
    expect(order(afternoon.container)).toBe("chart-first"); // 14:55: low on the screen
    afternoon.unmount();
    vi.setSystemTime(new Date("2026-12-07T15:30:00Z")); // 16:30
    const evening = await mount();
    expect(order(evening.container)).toBe("card-first");
    evening.unmount();
    backend(fixture35("battery-day-complete")); // complete: back in its low place, even at 16:30
    const done = await mount();
    expect(order(done.container)).toBe("chart-first");
  });

  it("a consent given in the evening still puts the check up under the number", async () => {
    vi.setSystemTime(new Date("2026-12-07T15:30:00Z")); // 16:30
    let agreed = false;
    backend(fixture("energy-day-ok-fine"), (c) => {
      if (c.method === "POST" && c.path === "/api/energy/consent") {
        agreed = true;
        return json(fixture35("energy-consent-current"));
      }
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && !agreed) return json(fixture("energy-day-consent-missing"));
      return undefined;
    });
    const { container } = await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    fireEvent.click(await screen.findByRole("button", { name: e["energy.consent.agree"] }));
    await waitFor(() => expect(container.querySelector(".bt-card")).not.toBeNull());
    expect(order(container)).toBe("card-first"); // the card comes before the chart
  });
});

describe("the numbers of the day", () => {
  it("medication greys resting HR and HRV with the note", async () => {
    const { container } = (backend(fixture("energy-day-ok-mixed")), await mount());
    for (const key of ["restingHr", "hrv"]) {
      const row = container.querySelector(`[data-row=${key}]`) as HTMLElement;
      expect(row).toHaveClass("ed-greyed");
      expect(row.querySelector(".ed-w")).toBeNull(); // no comparison word, though the JSON carries one
    }
    expect(within(container.querySelector("[data-row=stress]") as HTMLElement).getByText(e["energy.cmp.WITHIN"])).toBeInTheDocument();
    expect(screen.getByText(e["energy.med.note"])).toBeInTheDocument();
  });

  it("without medication nothing is greyed and there is no note", async () => {
    const { container } = (backend(fixture("energy-day-ok-fine")), await mount());
    expect(container.querySelector(".ed-greyed")).toBeNull();
    expect(screen.queryByText(e["energy.med.note"])).not.toBeInTheDocument();
    expect(within(container.querySelector("[data-row=restingHr]") as HTMLElement).getByText(e["energy.cmp.ABOVE"])).toBeInTheDocument();
  });

  it("a null value is an em dash", async () => {
    const day = fixture("energy-day-ok-fine");
    const rows = { ...(day.rows as object), hrv: null, hrvCmp: null };
    const { container } = (backend({ ...day, rows }), await mount());
    expect(within(container.querySelector("[data-row=hrv]") as HTMLElement).getByText("—")).toBeInTheDocument();
  });

  // #374: a screen reader may skip a dash, so the row says it in words. Before 08:00 an ordinary day (OK, with a curve) has no lowest yet (ADR 0034 §6.1).
  it("before 8 in the morning the lowest of an OK day draws a dash and says that it has no value", async () => {
    const day = fixture("energy-day-ok-fine");
    expect(day.state).toBe("OK");
    expect((day.curve as { points: unknown[] }).points.length).toBeGreaterThan(0);
    const { container } = (backend({ ...day, lowest: null }), await mount());
    const row = container.querySelector("[data-row=lowest]") as HTMLElement;
    expect(within(row).getByText("—")).toHaveAttribute("aria-hidden", "true");
    expect(within(row).getByText(e["energy.row.none"])).toHaveClass("ed-sr");
    expect(row.querySelector("dt")?.textContent).toBe("Lowest from 8 in the morning"); // #373: the name explains the dash too
    expect(row.querySelector(".ed-w")).toBeNull(); // no "around …" without a value
    // only that row: the others have a value
    expect(screen.getAllByText(e["energy.row.none"])).toHaveLength(1);
  });

  // #373: the chart starts at midnight and can go under the lowest, so the row says from when it counts
  it.each([
    ["energy-day-ok-fine", undefined],
    ["energy-day-yesterday", "2026-12-06"],
  ])("the lowest says that it counts from 8 in the morning (%s)", async (name, date) => {
    backend(fixture(name));
    const { container } = render(
      <LangProvider initial="nl">
        <EnergyDayView date={date} />
      </LangProvider>,
    );
    await waitFor(() => expect(container.querySelector("[data-row=lowest]")).not.toBeNull());
    const label = container.querySelector("[data-row=lowest] dt")?.textContent;
    const nb = String.fromCharCode(0xa0); // "’s" never ends a line
    expect(label).toBe(`Laagste vanaf 8 uur ’s${nb}ochtends`);
  });
});

describe("reads, writes and the poll", () => {
  it("the poll stops when the screen is hidden", async () => {
    const api = backend(fixture("energy-day-ok-fine"));
    await mount();
    await advance(300_000);
    expect(api.count("GET", "/api/energy/day")).toBe(2); // visible: one read every five minutes
    visibility("hidden");
    await advance(1_200_000);
    expect(api.count("GET", "/api/energy/day")).toBe(2); // hidden: none
    visibility("visible");
    await settle();
    expect(api.count("GET", "/api/energy/day")).toBe(3); // back: read at once
  });

  it("a failed background read keeps the last view", async () => {
    let down = false;
    const api = backend(fixture("energy-day-ok-fine"), (c) => (down && c.path.startsWith("/api/energy/day") ? fail() : undefined));
    await mount();
    down = true;
    await advance(300_000);
    expect(api.count("GET", "/api/energy/day")).toBe(2);
    expect(shown()).toBe("29");
    expect(screen.queryByText(e["energy.error"])).not.toBeInTheDocument();
  });

  it("a poll during a write: the answer of that read never replaces the moment just logged", async () => {
    const held = gate();
    const day = fixture("energy-day-ok-fine");
    let stored: Record<string, unknown> | null = null; // the server holds the moment once it has answered the PUT
    const api = backend(day, (c) => (c.method === "PUT" ? held.promise : c.method === "GET" && c.path.startsWith("/api/energy/day") && stored ? json({ ...day, moments: [...day.moments, stored] }) : undefined));
    await mount();
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("PUT", "/api/energy/moments/")).toBe(1));
    await advance(300_000); // the poll fires while the PUT is on its way; its answer (a day without the moment) comes back at once
    expect(api.count("GET", "/api/energy/day")).toBe(2);
    expect(screen.getByRole("button", { name: /^Nap\s*14:55/ })).toBeInTheDocument();
    const put = api.last("PUT", "/api/energy/moments/") as Call;
    stored = { id: put.path.split("/").pop(), ...put.body, date: "2026-12-07" };
    held.release(json(stored));
    await settle();
    expect(screen.getByRole("button", { name: /^Nap\s*14:55/ })).toBeInTheDocument();
    await waitFor(() => expect(api.count("GET", "/api/energy/day")).toBe(3)); // R25 (#61): the dropped poll read is done again after the write
    await settle();
    expect(api.count("GET", "/api/energy/day")).toBe(3);
    expect(screen.getByRole("button", { name: /^Nap\s*14:55/ })).toBeInTheDocument();
  });

  it("deferred reads answering out of order: the older answer never applies", async () => {
    const day = fixture("energy-day-ok-fine");
    const slow = gate();
    let reads = 0;
    const withLevel = (level: number) => json({ ...day, now: { ...(day.now as object), level } });
    const api = backend(day, (c) => {
      if (c.method === "GET" && c.path.startsWith("/api/energy/day")) {
        reads += 1;
        if (reads === 1) return withLevel(29);
        if (reads === 2) return slow.promise; // the poll: held
        return withLevel(50); // the read after the failed write: answers first
      }
      if (c.method === "PUT") return fail();
      return undefined;
    });
    await mount();
    await advance(300_000); // read 2 is on its way
    fireEvent.click((await openGrid()).getByRole("button", { name: e["energy.cat.NAP"] }));
    await waitFor(() => expect(api.count("GET", "/api/energy/day")).toBe(3));
    await waitFor(() => expect(shown()).toBe("50"));
    slow.release(withLevel(33)); // older than what is shown
    await settle();
    expect(shown()).toBe("50");
  });
});

// ---- E8b design review ----

/** A day of the ok-fine fixture with its own line (15-minute points from local midnight at `level`, up to `untilMin` minutes) and moments. */
function dayWith(level: number, untilMin: number, moments: { id: string; at: string }[] = [], check: unknown = null): Fixture {
  const day = fixture("energy-day-ok-fine");
  const points = [];
  for (let m = 0; m <= untilMin; m += 15) points.push({ at: new Date(Date.UTC(2026, 11, 6, 23, m)).toISOString(), level });
  return { ...day, curve: { source: "GARMIN", firstOwnAt: null, points }, moments: moments.map((m) => ({ ...m, category: "NAP", ownCategory: null, minutes: null })), check };
}
const markers = (container: HTMLElement) => Array.from(container.querySelectorAll<HTMLElement>(".ed-marker"));

describe("the markers on the chart", () => {
  const busy = [
    { id: "m1", at: "2026-12-07T07:00:00Z" }, // 08:00
    { id: "m2", at: "2026-12-07T08:30:00Z" }, // 09:30
    { id: "m3", at: "2026-12-07T10:00:00Z" }, // 11:00
  ];

  it("three moments within four hours at a high level: one marker on the line, one stem and a count that opens the list", async () => {
    backend(dayWith(90, 14 * 60 + 45, busy));
    const { container } = await mount();
    const all = markers(container);
    expect(all).toHaveLength(2); // never a tower of three
    expect(container.querySelectorAll(".ed-stem")).toHaveLength(1); // one stem per stack, never "||"
    const count = all[1];
    expect(count).toHaveTextContent("+2");
    expect(count).toHaveAccessibleName("2 more");
    expect(count.style.top).toContain("+ 56px"); // no room above a line at level 90: it goes below the line, not out of the chart
    fireEvent.click(count);
    expect(document.activeElement).toHaveTextContent(e["energy.moments.title"]); // the list, where every moment has its row
    expect(screen.getAllByRole("button", { name: /^Nap\s*\d\d:\d\d/ })).toHaveLength(3);
  });

  it("a low line leaves room above, so the second marker goes up", async () => {
    backend(dayWith(30, 14 * 60 + 45, busy.slice(0, 2)));
    const { container } = await mount();
    const all = markers(container);
    expect(all).toHaveLength(2);
    expect(all[1].style.top).toContain("- 56px");
    expect(all[1]).not.toHaveTextContent("+");
  });

  it("a marker in a data gap rests on the base line, with no stem", async () => {
    backend(dayWith(60, 12 * 60, [{ id: "g1", at: "2026-12-07T15:00:00Z" }])); // 16:00, four hours after the line ended
    const { container } = await mount();
    const [spot] = markers(container);
    expect(spot.style.top).toBe("calc(100% - 18px)"); // its bottom edge is on the base line: no level is claimed
    expect(container.querySelector(".ed-stem")).toBeNull();
  });

  it("on a stale day the now dot is a ring, not a filled dot", async () => {
    backend(fixture("energy-day-stale"));
    const { container } = await mount();
    expect(container.querySelector(".ed-nowdot")).toHaveClass("ed-hollow");
  });

  it("on a live day the now dot is filled", async () => {
    backend(fixture("energy-day-ok-fine"));
    const { container } = await mount();
    expect(container.querySelector(".ed-nowdot")).not.toHaveClass("ed-hollow");
  });
});

describe("the header and the rows of the screen", () => {
  it("the header has no + on Energie (its own Wat deed je? is the one plus), and Instellingen is a 56 px target", async () => {
    backend(fixture("energy-day-ok-fine"));
    const { container } = await mount();
    expect(container.querySelector(".ui-addbtn")).toBeNull();
    expect(container.querySelector(".ui-actions.ed-actions .ui-setbtn")).not.toBeNull();
  });

  it("the settings door is one link, named once: the nav carries no label of its own", async () => {
    backend(fixture("energy-day-ok-fine"));
    const { container } = await mount();
    const nav = container.querySelector("nav.ed-doors") as HTMLElement;
    expect(nav).not.toHaveAttribute("aria-label");
    // three doors since #241: looking back first, then the patterns, then the settings; each is one link named by its own words
    expect(within(nav).getAllByRole("link")).toHaveLength(3);
    expect(within(nav).getAllByRole("link", { name: e["energy.settingsDoor"] })).toHaveLength(1);
  });

  it("sleep reads in the screen's one duration format", async () => {
    const { container } = (backend(fixture("energy-day-ok-fine")), await mount());
    expect(within(container.querySelector("[data-row=sleep]") as HTMLElement).getByText("6 h 52 min")).toBeInTheDocument(); // 412 minutes
  });

  it("before the first data only rows that have a value are drawn", async () => {
    const day = fixture("energy-day-no-data-yet");
    const rows = { ...(day.rows as object), hrv: null, hrvCmp: null };
    const { container } = (backend({ ...day, rows }), await mount());
    expect(container.querySelector("[data-row=hrv]")).toBeNull();
    expect(container.querySelector("[data-row=wake]")).toBeNull(); // no wake level yet
    expect(container.querySelector("[data-row=sleep]")).not.toBeNull();
  });
});
