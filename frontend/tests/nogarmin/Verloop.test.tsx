// ADR 0033 section 5.1 (design D92): Verloop for mode NONE is one line instead of Garmin numbers.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { VerloopView } from "@/components/status/VerloopView";
import { setActiveLang } from "@/lib/i18n";
import * as s from "../fixtures/status";
import { json, serve } from "../week/fixtures";
import { checkinStatus, functionsNone, functionsPending } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/verloop", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

/** E42: the current week of a NONE person carries the manual sessions as sport lines. */
const manualWeek = () => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0033-fixtures/verloop-week-manual-run.json"), "utf8"));
const LINE ="Zonder Garmin zie je hier je ingevoerde trainingen, je dagboek en je plekken.";

describe("Verloop without a Garmin", () => {
  it("B7 (E42/E32): NONE: the line is the lede (a p, not the h1), Per week stays with sport lines only; no Per dag, slope, Garmin doors, top line or date", async () => {
    const st = checkinStatus("energy4");
    const weeks = [...st.weeks.slice(0, -1), { ...st.weeks[st.weeks.length - 1], ...manualWeek() }];
    serve({ "GET /api/status": json({ ...st, weeks }), "GET /api/functions": json(functionsNone()) });
    const { container } = render(<VerloopView />);
    const lede = await screen.findByText(LINE);
    expect(lede.tagName).toBe("P");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Verloop"); // the accessible page name stays
    expect(screen.getByRole("heading", { level: 2, name: "Per week" })).toBeInTheDocument();
    const sports = [...container.querySelectorAll(".v3-sports li")].map((li) => li.textContent);
    expect(sports.length).toBeGreaterThan(0);
    expect(container.querySelector(".v4-wword")).toBeNull(); // no Garmin week word
    expect(container.querySelector(".v3-w3")).toBeNull(); // no load / HRV / sleep marks
    expect(screen.queryByRole("heading", { name: /Per dag/ })).not.toBeInTheDocument();
    expect(container.querySelector(".v3-date")).toBeNull(); // E32: no "Zonder Garmin" top line, no date
    expect(container.textContent).not.toContain("Zonder Garmin ·");
    expect(screen.queryByRole("button", { name: /bijgewerkt/i })).not.toBeInTheDocument();
    expect(container.querySelector('a[href="/insights"]')).toBeNull();
  });

  it("W1: NONE is one column (no .v3-cols, no empty first column): the lede, then Per week, in one 40rem column", async () => {
    serve({ "GET /api/status": json(checkinStatus("energy4")), "GET /api/functions": json(functionsNone()) });
    const { container } = render(<VerloopView />);
    const lede = await screen.findByText(LINE);
    expect(container.querySelector(".v3-cols")).toBeNull();
    expect(container.querySelector(".v3-col")).toBeNull();
    const column = container.querySelector(".v4-verloop-nog");
    expect(column).not.toBeNull();
    const weeks = screen.getByRole("heading", { level: 2, name: "Per week" }).closest("section");
    expect(lede.parentElement).toBe(column);
    expect(weeks?.parentElement).toBe(column);
    expect(lede.compareDocumentPosition(weeks!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("C3 (E45): NONE: a week without a manual session keeps its heading and says Geen trainingen ingevoerd.; a week with one does not", async () => {
    const st = checkinStatus("energy4");
    const blank = st.weeks.map((w) => ({ ...w, sports: [] }));
    const weeks = [...blank.slice(0, -1), { ...blank[blank.length - 1], ...manualWeek() }];
    serve({ "GET /api/status": json({ ...st, weeks }), "GET /api/functions": json(functionsNone()) });
    const { container } = render(<VerloopView />);
    await screen.findByText(LINE);
    const rows = [...container.querySelectorAll(".v3-weeks > li")];
    expect(rows.length).toBe(4); // D84: the four weeks stay a fixed frame
    const withSessions = rows.filter((li) => li.querySelector(".v3-sports"));
    const empty = rows.filter((li) => li.querySelector(".v3-wk-empty"));
    expect(withSessions.length).toBe(1);
    expect(empty.length).toBe(3);
    for (const li of empty) {
      expect(li.querySelector(".v3-wk")).not.toBeNull(); // the heading stays
      expect(li.querySelector(".v3-wk-empty")).toHaveTextContent("Geen trainingen ingevoerd.");
    }
  });

  it("C3: a Garmin call never shows the NONE empty-week line", async () => {
    serve({ "GET /api/status": json({ ...s.morning, weeks: s.morning.weeks.map((w) => ({ ...w, sports: [] })) }), "GET /api/history": json({ from: s.morning.date, to: s.morning.date, days: [], bands: {} }) });
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector(".v4-verloop")).not.toBeNull());
    expect(container.querySelector(".v3-wk-empty")).toBeNull();
    expect(container.textContent).not.toContain("Geen trainingen ingevoerd.");
  });

  it("while the mode of a check-in call is being read nothing from Garmin is flashed", async () => {
    serve({ "GET /api/status": json(checkinStatus("energy4")), "GET /api/functions": () => new Promise<Response>(() => undefined) as never });
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector('[data-state="loading"]')).not.toBeNull());
    expect(container.querySelector(".v4-verloop")).toBeNull();
  });

  it("PENDING keeps the Garmin Verloop (its numbers arrive with the first sync)", async () => {
    serve({ "GET /api/status": json(checkinStatus("energy4")), "GET /api/functions": json(functionsPending()), "GET /api/history": json({ from: "2026-12-05", to: "2026-12-05", days: [], bands: {} }) });
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector(".v4-verloop")).not.toBeNull());
    expect(screen.queryByText(LINE)).not.toBeInTheDocument();
  });

  it("a Garmin call never reads the mode and keeps its Verloop", async () => {
    const fetch = serve({ "GET /api/status": json(s.morning), "GET /api/history": json({ from: s.morning.date, to: s.morning.date, days: [], bands: {} }) });
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector(".v4-verloop")).not.toBeNull());
    expect(fetch.calls()).not.toContain("GET /api/functions");
  });
});
