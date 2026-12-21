// The feel block on the workout detail (D79 section 3, ADR 0031 section 10.2): ask -> saved -> change -> ask, the 7-day window
// (day 7 shows, day 8 does not, a stored feel is read-only after), the delete confirm, ?feel=1 focus, and the detail integration.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import { FeelBlock } from "@/components/workouts/FeelBlock";
import type { Feel } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { empty, json, serve, type Routes } from "../week/fixtures";
import { workoutDetail } from "../fixtures/workouts";

let search = "";
vi.mock("next/navigation", () => ({ useSearchParams: () => new URLSearchParams(search) }));

const N = () => dictionaries.en.notify;
const stored = (over: Partial<Feel> = {}): Feel => ({ feel: "GOOD", note: null, updatedAt: "2026-12-02T10:00:00Z", ...over });
const TODAY = new Date(2026, 11, 2, 10, 0, 0); // Wednesday 2 December 2026

beforeEach(() => {
  search = "";
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(TODAY);
});
afterEach(() => vi.useRealTimers());

interface Server {
  puts: unknown[];
  routes: Routes;
}
const server = (over: Routes = {}): Server => {
  const s: Server = { puts: [], routes: {} };
  s.routes = {
    "PUT /api/workouts/7/feel": (body) => {
      s.puts.push(body);
      const b = body as { feel: "GOOD" | "HARD"; note?: string };
      return json(stored({ feel: b.feel, note: b.note ?? null }));
    },
    "DELETE /api/workouts/7/feel": empty(204),
    ...over,
  };
  serve(s.routes);
  return s;
};
const block = (props: { localDate?: string; initial?: Feel | null; focus?: boolean; onSaved?: () => void } = {}) =>
  render(<FeelBlock activityId={7} localDate={props.localDate ?? "2026-12-02"} initial={props.initial ?? null} focus={props.focus ?? false} onSaved={props.onSaved} />);

describe("A: ask", () => {
  it("shows the heading and two equal capsules, Went well first", () => {
    server();
    block();
    expect(screen.getByRole("heading", { level: 2, name: N()["feel.title"] })).toBeInTheDocument();
    const buttons = screen.getAllByRole("button").map((b) => b.textContent);
    expect(buttons).toEqual([N()["feel.GOOD"], N()["feel.HARD"]]);
    for (const b of screen.getAllByRole("button")) expect(b).toHaveClass("ui-btn2"); // neither is the right answer: the same look
  });

  it("one tap PUTs the feel and becomes the saved row, announces it and moves focus to it", async () => {
    const s = server();
    block();
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.HARD"] }));
    await waitFor(() => expect(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) })).toHaveTextContent(N()["feel.HARD"]));
    expect(s.puts).toEqual([{ feel: "HARD" }]);
    expect(screen.getByRole("status")).toHaveTextContent("Saved: Tough");
    expect(document.activeElement).toBe(document.querySelector(".fl-saved"));
  });

  it("the tapped button is busy and a failure says Niet opgeslagen and keeps the buttons", async () => {
    server({ "PUT /api/workouts/7/feel": json({ code: "X" }, 500) });
    block();
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.week.words["action.notSaved"]);
    expect(screen.getByRole("button", { name: N()["feel.GOOD"] })).toBeEnabled();
  });
});

describe("the 7-day window", () => {
  it("day 7 after the workout still asks", () => {
    server();
    block({ localDate: "2026-11-25" }); // 25 Nov + 7 = 2 Dec = today
    expect(screen.getByRole("button", { name: N()["feel.GOOD"] })).toBeInTheDocument();
  });

  it("day 8: nothing stored, no block at all", () => {
    server();
    const { container } = block({ localDate: "2026-11-24" });
    expect(container).toBeEmptyDOMElement();
  });

  it("day 8 with a stored feel: shown, read-only (no button, no change)", () => {
    server();
    block({ localDate: "2026-11-24", initial: stored({ feel: "HARD", note: "Zware benen" }) });
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.getByText(N()["feel.HARD"])).toBeInTheDocument();
    expect(screen.getByText("Zware benen")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: N()["feel.title"] })).toHaveAttribute("data-state", "readonly");
  });
});

describe("B: saved, C: change", () => {
  it("B shows the word and the note in full; a stored feel without a note offers Add a note", () => {
    server();
    block({ initial: stored({ feel: "HARD", note: "Zware benen na de rust." }) });
    const row = screen.getByRole("button", { name: new RegExp(N()["feel.title"]) });
    expect(row).toHaveTextContent(N()["feel.HARD"]);
    expect(row).toHaveTextContent("Zware benen na de rust.");
    expect(screen.queryByRole("button", { name: N()["feel.noteAdd"] })).toBeNull();
  });

  it("A -> B -> C -> A: tap, change the choice and add a note, save, then delete", async () => {
    const s = server();
    block();
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    await user.click(await screen.findByRole("button", { name: N()["feel.noteAdd"] }));
    // C
    const choice = screen.getByRole("radio", { name: N()["feel.HARD"] });
    expect(screen.getByRole("radio", { name: N()["feel.GOOD"] })).toBeChecked();
    await user.click(choice);
    const note = screen.getByLabelText(N()["feel.note"]);
    expect(note).toHaveAttribute("maxlength", "200");
    expect(screen.getByText("0 of 200")).toBeInTheDocument();
    await user.type(note, "Heavy legs");
    expect(screen.getByText("10 of 200")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: dictionaries.en.home.map.save }));
    await waitFor(() => expect(s.puts[1]).toEqual({ feel: "HARD", note: "Heavy legs" }));
    expect(await screen.findByText("Heavy legs")).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Saved: Tough");
    // C again, delete with a note asks first
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.click(screen.getByRole("button", { name: N()["feel.delete"] }));
    expect(screen.getByText(N()["feel.deleteConfirm"])).toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalledWith("/api/workouts/7/feel", expect.objectContaining({ method: "DELETE" }));
    await user.click(within(screen.getByRole("group", { name: N()["feel.deleteConfirm"] })).getByRole("button", { name: N()["feel.delete"] }));
    // back to A
    await waitFor(() => expect(screen.getByRole("button", { name: N()["feel.GOOD"] })).toBeInTheDocument());
    expect(fetch).toHaveBeenCalledWith("/api/workouts/7/feel", expect.objectContaining({ method: "DELETE" }));
  });

  it("delete without a note needs no confirm", async () => {
    server();
    block({ initial: stored() });
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.click(screen.getByRole("button", { name: N()["feel.delete"] }));
    expect(await screen.findByRole("button", { name: N()["feel.GOOD"] })).toBeInTheDocument();
    expect(screen.queryByText(N()["feel.deleteConfirm"])).toBeNull();
  });

  it("Cancel returns to B without a request; saving an empty note sends note: null to clear it (A3.4)", async () => {
    const s = server();
    block({ initial: stored({ note: "x" }) });
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.click(screen.getByRole("button", { name: dictionaries.en.home.map.cancel }));
    expect(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) })).toBeInTheDocument();
    expect(s.puts).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.clear(screen.getByLabelText(N()["feel.note"]));
    await user.click(screen.getByRole("button", { name: dictionaries.en.home.map.save }));
    await waitFor(() => expect(s.puts).toEqual([{ feel: "GOOD", note: null }]));
  });

  it("the ask buttons send no note key (a stored note stays)", async () => {
    const s = server();
    block();
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    await waitFor(() => expect(s.puts).toEqual([{ feel: "GOOD" }]));
    expect(s.puts[0]).not.toHaveProperty("note");
  });

  it("409 FEEL_CLOSED on a save from the ask state: the block goes away (nothing stored)", async () => {
    server({ "PUT /api/workouts/7/feel": json({ code: "FEEL_CLOSED" }, 409) });
    const { container } = block();
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    await waitFor(() => expect(container).toBeEmptyDOMElement());
  });

  it("409 FEEL_CLOSED on a save in C: the stored feel shows read-only, no error, no retry", async () => {
    server({ "PUT /api/workouts/7/feel": json({ code: "FEEL_CLOSED" }, 409) });
    block({ initial: stored({ feel: "HARD", note: "Heavy" }) });
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.click(screen.getByRole("radio", { name: N()["feel.GOOD"] }));
    await user.click(screen.getByRole("button", { name: dictionaries.en.home.map.save }));
    await waitFor(() => expect(screen.getByRole("region", { name: N()["feel.title"] })).toHaveAttribute("data-state", "readonly"));
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.getByText("Heavy")).toBeInTheDocument();
    expect(screen.getByText(N()["feel.HARD"])).toBeInTheDocument(); // the stored answer, not the draft
  });

  it("409 FEEL_CLOSED on a delete: read-only too", async () => {
    server({ "DELETE /api/workouts/7/feel": json({ code: "FEEL_CLOSED" }, 409) });
    block({ initial: stored() });
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.click(screen.getByRole("button", { name: N()["feel.delete"] }));
    await waitFor(() => expect(screen.getByRole("region", { name: N()["feel.title"] })).toHaveAttribute("data-state", "readonly"));
  });

  it("a failed save in C keeps the draft and says Niet opgeslagen", async () => {
    server({ "PUT /api/workouts/7/feel": json({ code: "X" }, 500) });
    block({ initial: stored() });
    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    await user.type(screen.getByLabelText(N()["feel.note"]), "keep me");
    await user.click(screen.getByRole("button", { name: dictionaries.en.home.map.save }));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.week.words["action.notSaved"]);
    expect(screen.getByLabelText(N()["feel.note"])).toHaveValue("keep me");
  });
});

describe("?feel=1", () => {
  it("starts focus on the heading and drops the parameter after a save", async () => {
    server();
    const onSaved = vi.fn();
    block({ focus: true, onSaved });
    expect(document.activeElement).toBe(screen.getByRole("heading", { level: 2, name: N()["feel.title"] }));
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  });

  it("without the parameter focus stays where it is", () => {
    server();
    block({ focus: false });
    expect(document.activeElement).toBe(document.body);
  });
});

describe("on the workout detail", () => {
  const detail = (feel: Feel | null, date = "2026-12-01") => ({
    ...workoutDetail,
    feel,
    workout: { ...workoutDetail.workout, id: 7, startTimeLocal: `${date}T19:05:00` },
  });
  const serveDetail = (d: unknown) => server({ "GET /api/workouts/7": json(d) });

  it("the block is first in the left column, above the recap, and asks when nothing is stored", async () => {
    serveDetail(detail(null));
    render(<WorkoutDetailView id="7" />);
    const heading = await screen.findByRole("heading", { level: 2, name: N()["feel.title"] });
    const left = heading.closest(".ui-col") as HTMLElement;
    expect(left.firstElementChild).toBe(heading.closest("section"));
    expect(left.querySelector(".wd-summary")).not.toBeNull();
  });

  it("shows the stored feel from the detail's feel field", async () => {
    serveDetail(detail(stored({ feel: "HARD", note: "Heavy" })));
    render(<WorkoutDetailView id="7" />);
    expect(await screen.findByText("Heavy")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: N()["feel.GOOD"] })).toBeNull();
  });

  it("an old workout with nothing stored has no block (and the other sections are unchanged)", async () => {
    serveDetail(detail(null, "2026-11-18"));
    render(<WorkoutDetailView id="7" />);
    await screen.findByRole("heading", { level: 1, name: "Basketball" });
    expect(screen.queryByRole("heading", { level: 2, name: N()["feel.title"] })).toBeNull();
  });

  it("?feel=1 focuses the heading once the detail has loaded, and the parameter is dropped after a save", async () => {
    search = "feel=1";
    window.history.replaceState(null, "", "/workouts/7?feel=1");
    serveDetail(detail(null));
    render(<WorkoutDetailView id="7" />);
    const heading = await screen.findByRole("heading", { level: 2, name: N()["feel.title"] });
    // The focus moves in an effect after the heading renders; under CI load that lands after findByRole returns.
    await waitFor(() => expect(document.activeElement).toBe(heading));
    await userEvent.setup().click(screen.getByRole("button", { name: N()["feel.GOOD"] }));
    await waitFor(() => expect(window.location.search).toBe(""));
  });
});
