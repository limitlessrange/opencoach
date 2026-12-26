import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { YourMorning } from "@/components/dashboard/YourMorning";
import type { Agreement, DashboardDay } from "@/lib/api";
import { dashboardOk, youVsGarmin14 } from "../fixtures/dashboard";
import { checkinDone, checkinLow } from "../fixtures/checkin";
import { dashboardLevel4Full, dashboardPast, dashboardPastCheckin } from "../fixtures/dashboardLevel4";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const today: DashboardDay = { ...dashboardOk, checkin: null, youVsGarmin: youVsGarmin14() };
const saved = { ...checkinDone, date: "2026-11-19" };

function stub(...responses: (Response | Error | Promise<Response>)[]) {
  const fn = vi.fn();
  for (const r of responses) {
    if (r instanceof Error) fn.mockRejectedValueOnce(r);
    else fn.mockResolvedValueOnce(r);
  }
  vi.stubGlobal("fetch", fn);
  return fn;
}
const radio = (name: RegExp | string) => screen.getByRole("radio", { name });
const inGroup = (group: string, n: string) => within(screen.getByRole("group", { name: new RegExp(`^${group}`) })).getByRole("radio", { name: n });
const energy = (n: string) => inGroup("Energy", n);
const saveButton = () => screen.getByRole("button", { name: /^(Save|Saving|Try again)/ });

afterEach(() => vi.unstubAllGlobals());

async function fillAndSave(user: ReturnType<typeof userEvent.setup>) {
  await user.click(radio("5"));
  await user.click(saveButton());
}

describe("YourMorning prompt", () => {
  it("shows an empty form with Save disabled by aria until energy is chosen", async () => {
    const fn = stub();
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    expect(screen.getByRole("heading", { level: 2, name: "Your morning" })).toBeInTheDocument();
    expect(screen.getAllByRole("radio")).toHaveLength(5);
    expect(screen.getAllByRole("radio").filter((r) => (r as HTMLInputElement).checked)).toHaveLength(0);
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
    expect(screen.queryByRole("group", { name: "Soreness" })).not.toBeInTheDocument();
    const save = saveButton();
    expect(save).toHaveAttribute("aria-disabled", "true");
    expect(save).not.toBeDisabled();
    await user.click(save);
    expect(fn).not.toHaveBeenCalled();
    expect(screen.getByText("Pick your energy first.")).toBeInTheDocument();
    expect(screen.getAllByRole("radio")[0]).toHaveFocus(); // inside the named group, so the group name is read
    await user.click(energy("3"));
    expect(saveButton()).toHaveAttribute("aria-disabled", "false");
  });

  it("selects with the keyboard, after the row that opens the form", async () => {
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    await user.tab();
    expect(screen.getByText("How is your energy today?").closest("summary")).toHaveFocus();
    expect(screen.getByText("Not answered")).toBeInTheDocument(); // the closed row opens the form
    await user.tab();
    expect(screen.getAllByRole("radio")[0]).toHaveFocus();
    await user.keyboard("{ArrowRight}{ArrowRight}");
    expect(screen.getAllByRole("radio")[2]).toBeChecked();
  });

  it("labels the ends of the energy scale in the group name and under the scale", () => {
    render(<YourMorning day={today} isToday />);
    expect(screen.getByRole("group", { name: "Energy, 1 drained to 5 full of energy" })).toBeInTheDocument();
    expect(screen.getByText("Drained")).toBeInTheDocument();
    expect(screen.getByText("Full of energy")).toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: /sore/ })).not.toBeInTheDocument();
  });
});

describe("YourMorning saving", () => {
  it("shows Saving while the request runs, sends energy only, then the saved state", async () => {
    let resolve!: (r: Response) => void;
    const fn = stub(new Promise<Response>((r) => (resolve = r)), json(dashboardOk));
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    await user.click(energy("4"));
    await user.click(saveButton());
    const save = screen.getByRole("button", { name: "Saving…" });
    expect(save).toHaveAttribute("aria-disabled", "true");
    expect(energy("4")).toBeChecked();
    const [url, init] = fn.mock.calls[0];
    expect(url).toBe("/api/checkin/today");
    expect(init.method).toBe("PUT");
    expect(JSON.parse(init.body)).toEqual({ energy: 4 });
    resolve(json({ ...saved, energy: 4 }));
    expect(await screen.findByRole("status")).toHaveTextContent("Check-in saved.");
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    expect(screen.getByText(/^Energy 4/)).toBeInTheDocument();
    expect(screen.getByText(/^You 4\/5/)).not.toHaveFocus(); // the status line announces; one announcement
    expect(screen.getByRole("button", { name: "Edit" })).toHaveFocus();
  });

  it("updates the strip's last energy and takes agreement from a re-read", async () => {
    const reread = {
      ...today,
      youVsGarmin: youVsGarmin14(Array(13).fill({}).concat([
        { energy: 5, readinessScore: 58, readinessBand: "MODERATE", agreement: "YOU_HIGHER" },
      ])),
    };
    stub(json({ ...saved, energy: 5 }), json(reread));
    const user = userEvent.setup();
    const day = { ...today, youVsGarmin: youVsGarmin14(Array(12).fill({}).concat([{ energy: 3 }, { energy: 3 }])) };
    render(<YourMorning day={day} isToday />);
    await fillAndSave(user);
    expect(await screen.findByText("You 5/5, readiness 58: you feel better than Garmin thinks.")).toBeInTheDocument();
  });

  it("edits and re-saves with another PUT", async () => {
    const fn = stub(json({ ...saved, energy: 2 }), json(dashboardOk));
    const user = userEvent.setup();
    render(<YourMorning day={{ ...today, checkin: saved }} isToday />);
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    expect(screen.getByText(/^Energy 4/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Edit" }));
    expect(energy("4")).toHaveFocus();
    expect(energy("4")).toBeChecked();
    await user.click(energy("2"));
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(screen.queryByRole("radio")).not.toBeInTheDocument());
    expect(fn.mock.calls[0][1].method).toBe("PUT");
    expect(screen.getByText(/^Energy 2/)).toBeInTheDocument();
  });

  it("Cancel restores the saved values and focus returns to Edit", async () => {
    const user = userEvent.setup();
    render(<YourMorning day={{ ...today, checkin: saved }} isToday />);
    await user.click(screen.getByRole("button", { name: "Edit" }));
    await user.click(radio("1"));
    await user.click(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.getByText(/Energy 4/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Edit" })).toHaveFocus();
  });
});

describe("YourMorning save failures", () => {
  const problem = (status: number, code: string) => json({ code }, status);
  it.each([
    ["400 INVALID_CHECKIN", () => problem(400, "INVALID_CHECKIN"), /values were not accepted/],
    ["502", () => problem(502, "BACKEND_UNREACHABLE"), /^Can't reach the server\. Your answers are still here; try again in a moment\./],
    ["network", () => new TypeError("failed"), /^Can't reach the server\. Your answers are still here; try again in a moment\./],
    ["500", () => problem(500, "X"), /Couldn't save your check-in/],
  ])("%s shows an alert and keeps the answers", async (_n, make, text) => {
    stub(make());
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    await fillAndSave(user);
    expect(await screen.findByRole("alert")).toHaveTextContent(text);
    expect(radio("5")).toBeChecked();
    expect(screen.getByRole("button", { name: "Try again" })).toHaveAttribute("aria-disabled", "false");
  });

  it("retries with the same answers", async () => {
    const fn = stub(problem(502, "X"), json({ ...saved, energy: 5 }), json(dashboardOk));
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    await fillAndSave(user);
    await user.click(await screen.findByRole("button", { name: "Try again" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Check-in saved.");
    expect(JSON.parse(fn.mock.calls[1][1].body)).toEqual({ energy: 5 });
  });
});

describe("YourMorning past dates", () => {
  it("shows the stored check-in read-only, no form or Edit", () => {
    render(<YourMorning day={dashboardPastCheckin} isToday={false} />);
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.getByText(/^Energy 1/)).toBeInTheDocument();
  });

  it("renders nothing for a past date without a check-in and without strip data", () => {
    const { container } = render(<YourMorning day={dashboardPast} isToday={false} />);
    expect(container).toBeEmptyDOMElement();
  });

  it("shows the strip without a form on a past date with a null check-in", () => {
    render(<YourMorning day={{ ...dashboardLevel4Full, checkin: null }} isToday={false} />);
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    expect(screen.getByRole("table")).toBeInTheDocument();
  });
});

describe("you vs Garmin sentence", () => {
  const withAgreement = (agreement: Agreement | null, score: number | null = 62): DashboardDay => ({
    ...today,
    checkin: { ...saved, energy: 3 },
    youVsGarmin: youVsGarmin14(Array(13).fill({}).concat([
      { energy: 3, readinessScore: score, readinessBand: score === null ? null : "MODERATE", agreement },
    ])),
  });
  it.each([
    ["YOU_HIGHER", "You 3/5, readiness 62: you feel better than Garmin thinks."],
    ["YOU_LOWER", "You 3/5, readiness 62: you feel worse than Garmin thinks."],
    ["SAME", "You 3/5, readiness 62: you and Garmin agree."],
    [null, "You 3/5, readiness 62."],
  ] as const)("%s", (agreement, text) => {
    render(<YourMorning day={withAgreement(agreement)} isToday />);
    expect(screen.getByText(text)).toBeInTheDocument();
  });
  it("says there is no readiness call when Garmin has none", () => {
    render(<YourMorning day={withAgreement(null, null)} isToday />);
    expect(screen.getByText("You 3/5. Garmin has no readiness call today to compare with.")).toBeInTheDocument();
  });
  it("renders the lowest energy with its save time", () => {
    render(<YourMorning day={{ ...today, checkin: checkinLow }} isToday />);
    expect(screen.getByText(/^Energy 1 · saved \d\d:\d\d/)).toBeInTheDocument();
  });
});

describe("14-day strip", () => {
  it("is a table with 14 date columns, oldest first, and gaps with text", () => {
    render(<YourMorning day={dashboardLevel4Full} isToday />);
    const table = screen.getByRole("table", { name: "Your energy and Garmin readiness, last 14 days" });
    const heads = within(table).getAllByRole("columnheader");
    expect(heads).toHaveLength(15); // the corner cell plus 14 days
    heads.shift();
    expect(heads[0]).toHaveTextContent("6 Nov");
    expect(heads[13]).toHaveTextContent("Today");
    expect(heads[13]).toHaveAttribute("aria-current", "date");
    expect(heads[13]).toHaveTextContent("19 Nov");
    const rows = within(table).getAllByRole("row");
    const you = within(rows[1]);
    const read = within(rows[2]);
    expect(you.getByRole("rowheader")).toHaveTextContent("You");
    expect(read.getByRole("rowheader")).toHaveTextContent("Readiness");
    const youCells = you.getAllByRole("cell");
    const readCells = read.getAllByRole("cell");
    expect(youCells).toHaveLength(14);
    expect(youCells[0]).toHaveTextContent("No check-in"); // energy null, readiness 70
    expect(readCells[0]).toHaveTextContent("70");
    expect(youCells[1]).toHaveTextContent("3");
    expect(readCells[1]).toHaveTextContent("No call");
    expect(youCells[2]).toHaveTextContent("No check-in");
    expect(readCells[2]).toHaveTextContent("No call");
    expect(readCells[13]).toHaveTextContent("58");
  });

  it("shows only a progress line below two check-ins", () => {
    render(<YourMorning day={today} isToday />);
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(screen.getByText("The comparison builds up as you check in: 0 of 14 days so far.")).toBeInTheDocument();
  });

  it("labels a past date by its date, not Today", () => {
    render(<YourMorning day={dashboardLevel4Full} isToday={false} />);
    expect(screen.getAllByRole("columnheader")[14]).not.toHaveTextContent("Today");
  });
});

describe("post-save re-read", () => {
  const dayWith = (agreement: Agreement | null): DashboardDay => ({
    ...today,
    checkin: saved,
    youVsGarmin: youVsGarmin14(Array(13).fill({}).concat([
      { energy: 4, readinessScore: 62, readinessBand: "MODERATE", agreement },
    ])),
  });
  const reread = (agreement: Agreement | null, score = 62): DashboardDay => ({
    ...today,
    youVsGarmin: youVsGarmin14(Array(13).fill({}).concat([
      { energy: 4, readinessScore: score, readinessBand: "MODERATE", agreement },
    ])),
  });

  it("keeps the previous agreement when the re-read fails, without an error", async () => {
    stub(json({ ...saved, energy: 4 }), json({ code: "X" }, 500));
    const user = userEvent.setup();
    render(<YourMorning day={dayWith("YOU_HIGHER")} isToday />);
    await user.click(screen.getByRole("button", { name: "Edit" }));
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await screen.findByRole("status");
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.getByText("You 4/5, readiness 62: you feel better than Garmin thinks.")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("drops the agreement clause when the energy changed and the re-read fails", async () => {
    stub(json({ ...saved, energy: 5 }), json({ code: "X" }, 500));
    const user = userEvent.setup();
    render(<YourMorning day={dayWith("YOU_HIGHER")} isToday />);
    await user.click(screen.getByRole("button", { name: "Edit" }));
    await user.click(screen.getAllByRole("radio", { name: /^5/ })[0]);
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await screen.findByRole("status");
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.getByText("You 5/5, readiness 62.")).toBeInTheDocument();
  });

  it("lets only the latest re-read write the strip", async () => {
    let first!: (r: Response) => void;
    let second!: (r: Response) => void;
    stub(
      json({ ...saved, energy: 4 }),
      new Promise<Response>((r) => (first = r)),
      json({ ...saved, energy: 4 }),
      new Promise<Response>((r) => (second = r)),
    );
    const user = userEvent.setup();
    render(<YourMorning day={dayWith("SAME")} isToday />);
    for (let i = 0; i < 2; i++) {
      await user.click(screen.getByRole("button", { name: "Edit" }));
      await user.click(screen.getByRole("button", { name: "Save changes" }));
      await screen.findByRole("button", { name: "Edit" });
    }
    second(json(reread("YOU_LOWER")));
    expect(await screen.findByText(/you feel worse than Garmin thinks/)).toBeInTheDocument();
    first(json(reread("YOU_HIGHER")));
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.getByText(/you feel worse than Garmin thinks/)).toBeInTheDocument();
  });

  it("does not throw when unmounted before the re-read resolves", async () => {
    let late!: (r: Response) => void;
    stub(json({ ...saved, energy: 4 }), new Promise<Response>((r) => (late = r)));
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    const user = userEvent.setup();
    const { unmount } = render(<YourMorning day={dayWith("SAME")} isToday />);
    await user.click(screen.getByRole("button", { name: "Edit" }));
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await screen.findByRole("status");
    unmount();
    late(json(reread("YOU_LOWER")));
    await new Promise((r) => setTimeout(r, 20));
    expect(errors).not.toHaveBeenCalled();
    errors.mockRestore();
  });

  it("does not write a check-in saved for another date into the viewed day", async () => {
    stub(json({ ...saved, date: "2026-11-20" }));
    const user = userEvent.setup();
    render(<YourMorning day={today} isToday />);
    await fillAndSave(user);
    await screen.findByRole("status");
    expect(screen.queryByText(/Energy 5/)).not.toBeInTheDocument();
  });
});
