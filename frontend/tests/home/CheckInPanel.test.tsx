import userEvent from "@testing-library/user-event";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CheckInPanel, HOME_ROWS } from "@/components/home/CheckInPanel";
import { followUpQuestion, spotState } from "@/lib/followUps";
import type { FollowUp } from "@/lib/api";
import { body, bodyAnswerOnly } from "../fixtures/home";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }) }));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => vi.unstubAllGlobals());
const TODAY = "2026-11-20";

const PARTS = ["lower-back", "gastrocnemius-left", "abs", "neck-back", "hip-flexor-left"];
const due = (n: number): FollowUp[] => PARTS.slice(0, n).map((part) => ({ ...body.followUps[0], part }));
const saved = { date: TODAY, energy: 4, updatedAt: "x" };

/** Routes PUTs by path; `fail` lists follow-up parts that answer 500 (or the given status). */
function stub(fail: Record<string, number> = {}) {
  const fn = vi.fn<(path: string, init?: RequestInit) => Promise<Response>>((path) => {
    if (path === "/api/checkin/today") return Promise.resolve(json(saved));
    const part = decodeURIComponent(path.split("/")[4]);
    return Promise.resolve(fail[part] ? json({ code: fail[part] === 409 ? "NO_FOLLOW_UP" : "X" }, fail[part]) : json(bodyAnswerOnly));
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const puts = (fn: ReturnType<typeof stub>) => fn.mock.calls.filter(([, i]) => i?.method === "PUT").map(([p, i]) => [p, JSON.parse(i?.body as string)]);

function panel(n = 2, extra: { all?: boolean; checkin?: typeof saved | null; tagOptions?: typeof body.tagOptions } = {}) {
  const onSaved = vi.fn().mockResolvedValue(true);
  const utils = render(<CheckInPanel followUps={due(n)} tagOptions={extra.tagOptions ?? []} checkin={extra.checkin ?? null} today={TODAY} all={extra.all} onSaved={onSaved} />);
  return { onSaved, ...utils };
}
const group = (name: string | RegExp) => screen.getByRole("group", { name });
const row = (name: RegExp) => screen.getByRole("button", { name });
const save = () => screen.getByRole("button", { name: /^Save / });

describe("followUpQuestion", () => {
  it("builds the question from the part name and the onset activity", () => {
    expect(followUpQuestion(body.followUps[0], TODAY)).toBe("Yesterday your lower back was sore (after basketball). Today?");
    const noCause = { ...body.followUps[0], onsetAfter: [{ ...body.followUps[0].onsetAfter[0], name: null, typeKey: "strength_training" }] };
    expect(followUpQuestion(noCause, TODAY)).toContain("(after strength training)");
    expect(followUpQuestion({ ...body.followUps[0], onsetAfter: [], last: { date: "2026-11-18", kind: "PAIN", severity: "BAD" } }, TODAY)).toBe("On Wednesday your lower back was painful. Today?");
  });
  it("says the state of a spot in a few words", () => {
    expect(spotState(body.followUps[0], TODAY)).toBe("sore, moderate, since Thu");
    expect(spotState({ ...body.followUps[0], since: TODAY }, TODAY)).toBe("sore, moderate, today");
    expect(spotState({ ...body.followUps[0], since: "2026-11-05" }, TODAY)).toBe("sore, moderate, since 5 Nov");
  });
});

describe("CheckInPanel: one Save for energy and every spot", () => {
  it("starts unanswered: nothing pre-picked, the label says Save energy and is disabled, the label is live", () => {
    panel(2);
    screen.getAllByRole("radio").forEach((r) => expect(r).not.toBeChecked());
    expect(save()).toHaveTextContent("Save energy");
    expect(save()).toBeDisabled();
    expect(save()).toHaveAttribute("aria-live", "polite");
    expect(screen.getAllByRole("button", { name: /Not yet/ })).toHaveLength(2);
    expect(screen.getAllByRole("button").filter((b) => b.classList.contains("ui-btn"))).toHaveLength(1); // one primary action
  });

  it("energy is NOT saved on tap; Save energy writes only the check-in, once", async () => {
    const fn = stub();
    const { onSaved } = panel(2);
    fireEvent.click(within(group(/How much energy/)).getByRole("radio", { name: "OK" }));
    expect(fn).not.toHaveBeenCalled();
    expect(save()).toBeEnabled();
    expect(save()).toHaveTextContent("Save energy");
    fireEvent.click(save());
    expect(await screen.findByText("Saved. Today’s call is updated.")).toBeInTheDocument();
    expect(puts(fn)).toEqual([["/api/checkin/today", { energy: 3 }]]);
    expect(onSaved).toHaveBeenCalledWith({ checkin: saved, body: null });
    expect(save()).toBeDisabled(); // nothing left to save
  });

  it("does not resend an energy that is already saved", () => {
    stub();
    panel(1, { checkin: { ...saved, energy: 4 } });
    expect(within(group(/How much energy/)).getByRole("radio", { name: "Fresh" })).toBeChecked();
    fireEvent.click(within(group(/How much energy/)).getByRole("radio", { name: "Fresh" }));
    expect(save()).toBeDisabled();
  });

  it("the live label counts the answers; one Save sends energy once and every answered spot with its tag, nothing else", async () => {
    const fn = stub();
    const { onSaved } = panel(3, { tagOptions: body.tagOptions });
    fireEvent.click(within(group(/How much energy/)).getByRole("radio", { name: "Tired" }));
    fireEvent.click(row(/Lower back/));
    fireEvent.click(within(group(/Today\?/)).getByRole("radio", { name: "Worse" }));
    fireEvent.change(screen.getByRole("combobox", { name: "It came from (optional)" }), { target: { value: "1234567890" } });
    expect(screen.getByRole("option", { name: "Workout, Tue 08:00" })).toBeInTheDocument(); // type and name both null
    expect(save()).toHaveTextContent("Save check-in (1 answer)");
    fireEvent.click(row(/Left upper calf/));
    fireEvent.click(within(group(/Today\?/)).getByRole("radio", { name: "Gone" }));
    expect(save()).toHaveTextContent("Save check-in (2 answers)");
    fireEvent.click(save());
    expect(await screen.findByText("Saved. Today’s call is updated.")).toBeInTheDocument();
    expect(puts(fn)).toEqual([
      ["/api/checkin/today", { energy: 2 }],
      ["/api/body/today/lower-back/follow-up", { answer: "WORSE", tagActivityId: 1234567890 }],
      ["/api/body/today/gastrocnemius-left/follow-up", { answer: "GONE", tagActivityId: null }],
    ]);
    expect(onSaved).toHaveBeenCalledTimes(1);
    expect(onSaved).toHaveBeenCalledWith({ checkin: saved, body: bodyAnswerOnly });
    // The unanswered spot stays open; the saved ones read as saved.
    expect(row(/Abs/)).toHaveTextContent("Not yet");
    expect(row(/Lower back/)).toHaveTextContent("Worse (saved)");
    expect(save()).toBeDisabled();
  });

  it("'All spots since yesterday' answers every spot in one tap, then reflects when an exception differs", () => {
    panel(3);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" }));
    expect(save()).toHaveTextContent("Save check-in (3 answers)");
    screen.getAllByRole("button", { name: /Same/ }).forEach((b) => expect(b).toHaveTextContent("Same"));
    expect(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" })).toBeChecked();
    fireEvent.click(row(/Left upper calf/));
    fireEvent.click(within(group(/Today\?/)).getByRole("radio", { name: "Worse" }));
    expect(row(/Left upper calf/)).toHaveTextContent("Worse");
    expect(row(/Lower back/)).toHaveTextContent("Same");
    expect(save()).toHaveTextContent("Save check-in (3 answers)");
    expect(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" })).not.toBeChecked(); // honest: they differ now
  });

  it("an exception moves focus into its control and back to the row when closed (Escape or the row again)", async () => {
    panel(2);
    const lower = row(/Lower back/);
    fireEvent.click(lower);
    await waitFor(() => expect(group(/Today\?/).contains(document.activeElement)).toBe(true));
    expect(lower).toHaveAttribute("aria-expanded", "true");
    fireEvent.keyDown(document.activeElement!, { key: "Escape" });
    expect(lower).toHaveAttribute("aria-expanded", "false");
    expect(lower).toHaveFocus();
    fireEvent.click(lower);
    await waitFor(() => expect(group(/Today\?/).contains(document.activeElement)).toBe(true));
    fireEvent.click(lower);
    expect(lower).toHaveFocus();
    // only one exception is open at a time
    fireEvent.click(lower);
    fireEvent.click(row(/Left upper calf/));
    expect(screen.getAllByRole("group", { name: /Today\?/ })).toHaveLength(1);
  });

  it("a partial failure says which spots failed, keeps their answers and the rest; a retry sends only those still unsaved", async () => {
    const fn = stub({ "gastrocnemius-left": 500 });
    const { onSaved } = panel(3);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Better" }));
    fireEvent.click(save());
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("The rest is saved. Could not save left upper calf. Your answers are kept; Save again sends only those.");
    expect(onSaved).toHaveBeenCalledTimes(1); // the saved ones are kept and the page re-reads
    expect(row(/Left upper calf/)).toHaveTextContent("Better (not saved)");
    expect(row(/Lower back/)).toHaveTextContent("Better (saved)");
    expect(save()).toHaveTextContent("Save check-in (1 answer)");
    expect(puts(fn)).toHaveLength(3);

    fn.mockClear();
    fn.mockImplementation(() => Promise.resolve(json(bodyAnswerOnly))); // now it works
    fireEvent.click(save());
    expect(await screen.findByText("Saved. Today’s call is updated.")).toBeInTheDocument();
    expect(puts(fn)).toEqual([["/api/body/today/gastrocnemius-left/follow-up", { answer: "BETTER", tagActivityId: null }]]); // only the failed one
    expect(screen.queryByRole("alert")).toBeNull();
    expect(save()).toBeDisabled();
  });

  it("when everything fails, nothing is claimed saved, the answers stay and the backend being down is said plainly", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("down")));
    const { onSaved } = panel(2);
    fireEvent.click(within(group(/How much energy/)).getByRole("radio", { name: "Full" }));
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Gone" }));
    fireEvent.click(save());
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(/^Cannot reach the backend right now\. Could not save your energy, lower back, left upper calf\./);
    expect(alert).not.toHaveTextContent(/Network error|Request failed/);
    expect(onSaved).not.toHaveBeenCalled();
    expect(save()).toHaveTextContent("Save check-in (2 answers)");
    expect(save()).toBeEnabled();
    expect(screen.queryByText(/^Saved/)).toBeNull();
  });

  it("a spot that was already closed (409 NO_FOLLOW_UP) is said so, is not an error and the page re-reads", async () => {
    stub({ "lower-back": 409 });
    const { onSaved } = panel(2);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" }));
    fireEvent.click(save());
    expect(await screen.findByText(/^Saved/)).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(row(/Lower back/)).toHaveTextContent("Already closed");
    expect(onSaved).toHaveBeenCalledTimes(1);
    expect(save()).toBeDisabled();
  });

  it("keeps an answered spot's row after it leaves followUps on the re-read", async () => {
    stub();
    const onSaved = vi.fn().mockResolvedValue(true);
    const { rerender } = render(<CheckInPanel followUps={due(2)} tagOptions={[]} checkin={null} today={TODAY} onSaved={onSaved} />);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Better" }));
    fireEvent.click(save());
    await screen.findByText(/^Saved/);
    rerender(<CheckInPanel followUps={[]} tagOptions={[]} checkin={saved} today={TODAY} onSaved={onSaved} />);
    expect(row(/Lower back/)).toHaveTextContent("Better (saved)");
    expect(row(/Lower back/)).toBeDisabled(); // saved = done for today, locked
  });

  it("a later Save never re-sends a saved spot: 'All spots' and the count only touch the spots still open", async () => {
    const fn = stub();
    panel(3);
    fireEvent.click(row(/Lower back/));
    fireEvent.click(within(group(/Today\?/)).getByRole("radio", { name: "Better" }));
    fireEvent.click(save());
    await screen.findByText(/^Saved/);
    expect(row(/Lower back/)).toBeDisabled();
    fn.mockClear();
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Worse" }));
    expect(save()).toHaveTextContent("Save check-in (2 answers)");
    expect(row(/Lower back/)).toHaveTextContent("Better (saved)"); // not overwritten by "All spots"
    fireEvent.click(save());
    await waitFor(() => expect(puts(fn)).toHaveLength(2));
    expect(puts(fn).map(([p]) => p)).not.toContain("/api/body/today/lower-back/follow-up");
  });

  it("when only 'Already closed' happened it does not claim a save", async () => {
    stub({ "lower-back": 409, "gastrocnemius-left": 409 });
    panel(2);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" }));
    fireEvent.click(save());
    expect(await screen.findByText(/Already closed elsewhere/)).toBeInTheDocument();
    expect(screen.queryByText(/^Saved/)).toBeNull();
  });

  it("has ONE live region for the Save: the button label; the message under it is not a second status", () => {
    const { container } = panel(2);
    expect(container.querySelectorAll('[aria-live], [role="status"]')).toHaveLength(1);
    expect(save()).toHaveAttribute("aria-live", "polite");
  });
});

describe("CheckInPanel: Show all", () => {
  const hiddenRows = (c: HTMLElement) => [...c.querySelectorAll(".ui-spots > li")].filter((li) => li.classList.contains("ui-wide-only"));

  it("home: at most 3 rows on a phone (the rest are wide-only); 'Show all N' is a button, not a link", () => {
    const { container } = panel(5);
    expect(container.querySelectorAll(".ui-spots > li")).toHaveLength(5);
    expect(hiddenRows(container)).toHaveLength(5 - HOME_ROWS);
    const more = screen.getByRole("button", { name: "Show all 5" });
    expect(more).toHaveAttribute("aria-expanded", "false");
    expect(more).toHaveClass("ui-phone-only"); // from 64rem every row shows, so the control goes
    // The one link is the section's "Show all" into the check-in page (v2 mock `today`); the in-place control is a button.
    expect(screen.getAllByRole("link").map((l) => l.getAttribute("href"))).toEqual(["/check-in"]);
    expect(screen.getByText("5 spots to check")).toBeInTheDocument();
  });

  it("expands in place, keeps the answers, keeps focus on the control and says 'Show fewer'", () => {
    const { container } = panel(5);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" }));
    const more = screen.getByRole("button", { name: "Show all 5" });
    more.focus();
    fireEvent.click(more);
    expect(hiddenRows(container)).toHaveLength(0);
    expect(more).toHaveAttribute("aria-expanded", "true");
    expect(more).toHaveTextContent("Show fewer");
    expect(more).toHaveFocus();
    expect(save()).toHaveTextContent("Save check-in (5 answers)");
    expect(row(/Hip flexor|hip/i)).toHaveTextContent("Same");
    fireEvent.click(more);
    expect(hiddenRows(container)).toHaveLength(2);
    expect(more).toHaveTextContent("Show all 5");
    expect(save()).toHaveTextContent("Save check-in (5 answers)");
  });

  it("collapsing closes an exception that sat in a row that is hidden again", () => {
    panel(5);
    fireEvent.click(screen.getByRole("button", { name: "Show all 5" }));
    fireEvent.click(row(/Hip flexor|hip/i));
    expect(screen.getByRole("group", { name: /Today\?/ })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Show fewer" }));
    expect(screen.queryByRole("group", { name: /Today\?/ })).toBeNull();
  });

  it("orders the rows worst first (bad > moderate > mild), then the oldest onset first; ties keep their order", () => {
    const f = (part: string, severity: "MILD" | "MODERATE" | "BAD", since: string): FollowUp => ({ ...body.followUps[0], part, since, last: { date: "2026-11-19", kind: "SORE", severity } });
    const list = [f("abs", "MILD", "2026-11-10"), f("lower-back", "MODERATE", "2026-11-18"), f("neck-back", "BAD", "2026-11-19"), f("gastrocnemius-left", "MODERATE", "2026-11-15"), f("hip-flexor-left", "MILD", "2026-11-10")];
    const { container } = render(<CheckInPanel followUps={list} tagOptions={[]} checkin={null} today={TODAY} onSaved={vi.fn()} />);
    const names = [...container.querySelectorAll(".ui-spots .ui-spot-name")].map((e) => e.firstChild?.textContent);
    expect(names).toEqual(["Back of neck", "Left upper calf", "Lower back", "Abs", "Left hip flexor"]);
  });

  it("no control and no cap with 3 or fewer", () => {
    const { container } = panel(3);
    expect(screen.queryByRole("button", { name: /Show/ })).toBeNull();
    expect(container.querySelectorAll(".ui-wide-only")).toHaveLength(0);
  });

  it("the check-in page lists every spot and has no 'Show all'", () => {
    const { container } = panel(5, { all: true });
    expect(screen.queryByRole("button", { name: /Show/ })).toBeNull();
    expect(container.querySelectorAll(".ui-wide-only")).toHaveLength(0);
  });

  it("answers in rows hidden on a phone still count (the label says how many will be saved)", () => {
    panel(5);
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Gone" }));
    expect(save()).toHaveTextContent("Save check-in (5 answers)");
  });

  it("with nothing due it is just the energy question", () => {
    panel(0);
    expect(screen.getByText("No spots to check")).toBeInTheDocument();
    expect(screen.queryByRole("group", { name: "All spots since yesterday" })).toBeNull();
    expect(screen.queryByRole("list")).toBeNull();
  });
});


describe("CheckInPanel: controls and Save", () => {
  it("the Save label is live (aria-live polite) and follows the answers", () => {
    panel(3);
    const button = save();
    expect(button).toHaveAttribute("aria-live", "polite");
    fireEvent.click(within(group("All spots since yesterday")).getByRole("radio", { name: "Same" }));
    expect(button).toHaveTextContent("Save check-in (3 answers)");
  });

  it("disabled Save says what to do, in words (not a dimmed slab)", () => {
    panel(2);
    expect(save()).toBeDisabled();
    expect(screen.getByText("Pick your energy or answer a spot to save.")).toBeInTheDocument();
    fireEvent.click(within(group(/How much energy/)).getByRole("radio", { name: "OK" }));
    expect(screen.queryByText("Pick your energy or answer a spot to save.")).toBeNull();
  });

  it("the segments are native radios in a fieldset with a legend, and arrow keys move the selection", async () => {
    panel(2);
    const energy = group(/How much energy/);
    expect(energy.tagName).toBe("FIELDSET");
    expect(within(energy).getAllByRole("radio").every((r) => r instanceof HTMLInputElement && r.type === "radio")).toBe(true);
    const user = userEvent.setup();
    await user.click(within(energy).getByRole("radio", { name: "Tired" }));
    await user.keyboard("{ArrowRight}");
    expect(within(energy).getByRole("radio", { name: "OK" })).toBeChecked();
    await user.keyboard("{ArrowLeft}{ArrowLeft}");
    expect(within(energy).getByRole("radio", { name: "Empty" })).toBeChecked();
  });

  it("Save comes after the spots at every width (v2: the check-in is one column in the answer column)", () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: true, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    const { container } = panel(2);
    const list = container.querySelector(".ui-spots")!;
    expect(list.compareDocumentPosition(save()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("on a phone Save is last", () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: false, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    const { container } = panel(2);
    const list = container.querySelector(".ui-spots")!;
    expect(list.compareDocumentPosition(save()) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});
