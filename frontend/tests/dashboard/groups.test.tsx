import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { MetricRow } from "@/components/dashboard/Metric";
import { MetricGroups, hasNoData } from "@/components/dashboard/MetricGroups";
import type { DashboardDay, Metric } from "@/lib/api";
import { DASH } from "@/lib/format";
import { dashboardInsufficient, dashboardNoData, dashboardOk } from "../fixtures/dashboard";
import { drawn } from "../drawnRange";

const group = (name: string) => within(screen.getByRole("region", { name }));
/** A metric row (an li of the ruled list) by its label text. */
function rowIn(root: ParentNode, name: string): HTMLElement {
  const label = [...root.querySelectorAll(".mrow-label")].find((l) => l.textContent === name);
  if (!label) throw new Error(`no metric row "${name}"`);
  return label.closest("li") as HTMLElement;
}
const rowOf = (name: string) => rowIn(document.body, name);
const metric = (name: string) => within(rowOf(name));
const values = (el: HTMLElement) => [...el.querySelectorAll(".mrow-value")].map((v) => v.textContent);
const deltaOf = (name: string) => rowOf(name).querySelector(".mrow-note") as HTMLElement;

describe("groups and headings (U4, C13)", () => {
  it("has two groups, Last night and (on a past day) During the day, under h2 headings, and the metrics as rows of their lists", () => {
    render(<MetricGroups day={dashboardOk} />);
    expect(screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent)).toEqual([
      "Your last sleep",
      "During the day",
    ]);
    expect(screen.getByRole("region", { name: "Your last sleep" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "During the day" })).toBeInTheDocument();
    expect([...document.querySelectorAll(".mrow-label")].map((h) => h.textContent)).toEqual([
      "Sleep score",
      "Sleep duration",
      "HRV",
      "Resting heart rate",
      "Body Battery at wake",
      "Steps",
      "Intensity minutes",
      "Average stress",
      "Body Battery",
    ]);
  });

  it("puts the metrics in the right group (Body Battery and stress are split across them)", () => {
    render(<MetricGroups day={dashboardOk} soFarToday />);
    for (const name of ["Sleep score", "Sleep duration", "HRV", "Resting heart rate", "Body Battery at wake"]) {
      expect(rowIn(screen.getByRole("region", { name: "Your last sleep" }), name)).toBeInTheDocument();
    }
    for (const name of [
      "Steps, so far today",
      "Intensity minutes, so far today",
      "Average stress, so far today",
      "Body Battery",
    ]) {
      expect(rowIn(screen.getByRole("region", { name: "Today so far" }), name)).toBeInTheDocument();
    }
  });

  it("R1: the second group is 'Today so far' with the running-totals note on today, 'During the day' without it on a past day", () => {
    const note = "Running totals. They grow during the day and aren't judged until tomorrow.";
    const { unmount } = render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(screen.getByRole("heading", { level: 2, name: "Today so far" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 2, name: "During the day" })).toBeNull();
    expect(group("Today so far").getByText(note)).toBeInTheDocument();
    unmount();
    render(<MetricGroups day={dashboardOk} />);
    expect(screen.getByRole("heading", { level: 2, name: "During the day" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 2, name: "Today so far" })).toBeNull();
    expect(group("During the day").queryByText(note)).toBeNull();
  });

  it("explains running totals on the current day only", () => {
    const note = "Running totals. They grow during the day and aren't judged until tomorrow.";
    const { unmount } = render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(screen.getByText(note)).toBeInTheDocument();
    unmount();
    render(<MetricGroups day={dashboardOk} />);
    expect(screen.queryByText(note)).not.toBeInTheDocument();
  });
});

describe("Last night: recovery metrics are judged (direction colour with words)", () => {
  it("sleep: score and duration better, quality, stages and need", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    const score = deltaOf("Sleep score");
    // 3.6 is below the personal margin (sd 4.2, P1): in line.
    expect(score).toHaveTextContent("In line with your 7-day average (78.4)");
    expect(score).toHaveAttribute("data-tone", "neutral");
    expect(metric("Sleep score").getByText("Quality: Good")).toBeInTheDocument();
    const duration = metric("Sleep duration");
    expect(duration.getByText("7:25")).toBeInTheDocument();
    // 0:13 is below the 20 min margin (R16): in line, neutral, no valence word.
    expect(deltaOf("Sleep duration").textContent).toBe("In line with your 7-day average (7:12)");
    expect(deltaOf("Sleep duration")).toHaveAttribute("data-tone", "neutral");
    for (const t of ["1:30", "4:00", "1:40", "0:15"]) expect(duration.getByText(t)).toBeInTheDocument();
    expect(duration.getByText("Sleep need 8:15 (usually 8:30)")).toBeInTheDocument();
    expect(container.querySelectorAll(".stackBar .stackSeg")).toHaveLength(8);
  });

  it("hrv: value, delta in line, status, band text and the balanced band on the sparkline", () => {
    render(<MetricGroups day={dashboardOk} />);
    const hrv = metric("HRV");
    expect(hrv.getByText("58 ms")).toBeInTheDocument();
    // 2.1 ms is below the 3 ms margin (R16).
    expect(deltaOf("HRV").textContent).toBe("2.1 below your 7-day average (60.1), within your balanced range"); // 58 is in 52-71 (P2)
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", "neutral");
    expect(hrv.getByText("61 ms")).toBeInTheDocument();
    expect(hrv.getByText("Balanced")).toBeInTheDocument();
    expect(hrv.getByText(drawn("Balanced 52–71 ms, low below 45 ms"))).toBeInTheDocument();
    expect(rowOf("HRV").querySelector(".sparkBand")).not.toBeNull();
    expect(rowOf("Sleep score").querySelector(".sparkBand")).toBeNull();
  });

  it("hrv with no Garmin band and status NONE: a sentence instead of the dash, no 'None' status (R11)", () => {
    const day = {
      ...dashboardOk,
      hrv: { ...dashboardOk.hrv, status: "NONE", band: { lowUpper: null, balancedLow: null, balancedUpper: null } },
    };
    render(<MetricGroups day={day} />);
    const hrv = metric("HRV");
    expect(hrv.getByText("Garmin hasn't set your range yet.")).toBeInTheDocument();
    expect(hrv.queryByText("Status")).not.toBeInTheDocument();
    expect(hrv.queryByText("None")).not.toBeInTheDocument();
    expect(hrv.queryByText(DASH)).not.toBeInTheDocument();
  });

  it("hrv with a null status leaves the status fact out too (R11)", () => {
    render(<MetricGroups day={{ ...dashboardOk, hrv: { ...dashboardOk.hrv, status: null } }} />);
    expect(metric("HRV").queryByText("Status")).not.toBeInTheDocument();
  });

  it("resting heart rate: lower is better, so a rise is worse (C9 one label)", () => {
    render(<MetricGroups day={dashboardOk} />);
    expect(metric("Resting heart rate").getByText("55 bpm")).toBeInTheDocument();
    expect(deltaOf("Resting heart rate")).toHaveTextContent("5.6 above your 7-day average (49.4), a strain sign");
    expect(deltaOf("Resting heart rate")).toHaveAttribute("data-tone", "worse");
    expect(screen.queryByText("Resting HR")).not.toBeInTheDocument();
  });

  it("body battery at wake: judged, with highest and lowest", () => {
    render(<MetricGroups day={dashboardOk} />);
    expect(deltaOf("Body Battery at wake")).toHaveTextContent("6.3 below your 7-day average (70.3), a strain sign");
    expect(deltaOf("Body Battery at wake")).toHaveAttribute("data-tone", "worse");
    const bb = metric("Body Battery at wake");
    expect(bb.getByText("88")).toBeInTheDocument();
    expect(bb.getByText("21")).toBeInTheDocument();
  });

  it("shows 'In line with' for a non-null delta that rounds to zero, and only the average for a null one", () => {
    const day = {
      ...dashboardOk,
      restingHeartRate: { ...dashboardOk.restingHeartRate, deltaVs7d: 0.02 },
      sleep: { ...dashboardOk.sleep, score: { ...dashboardOk.sleep.score, deltaVs7d: null } },
    };
    render(<MetricGroups day={day} />);
    expect(deltaOf("Resting heart rate")).toHaveTextContent("In line with your 7-day average (49.4)");
    expect(deltaOf("Resting heart rate")).toHaveAttribute("data-tone", "neutral");
    expect(deltaOf("Sleep score")).toHaveTextContent(/^7-day average 78\.4$/);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "neutral");
  });

  it("R6: a recovery delta says its valence in words, better or worse, and nothing when zero", () => {
    const rhr = (deltaVs7d: number) => ({ ...dashboardOk, restingHeartRate: { ...dashboardOk.restingHeartRate, deltaVs7d } });
    const { unmount } = render(<MetricGroups day={rhr(5.6)} />);
    expect(deltaOf("Resting heart rate").textContent).toBe("5.6 above your 7-day average (49.4), a strain sign");
    unmount();
    const better = render(<MetricGroups day={rhr(-5.6)} />);
    expect(deltaOf("Resting heart rate").textContent).toBe("5.6 below your 7-day average (49.4), a good sign");
    better.unmount();
    render(<MetricGroups day={rhr(0.02)} />);
    expect(deltaOf("Resting heart rate").textContent).toBe("In line with your 7-day average (49.4)");
  });

  it("a null value with a valid baseline shows just the average and is empty", () => {
    const day = {
      ...dashboardOk,
      sleep: { ...dashboardOk.sleep, score: { ...dashboardOk.sleep.score, value: null, deltaVs7d: null } },
    };
    render(<MetricGroups day={day} />);
    expect(deltaOf("Sleep score")).toHaveTextContent(/^7-day average 78\.4$/);
    expect(rowOf("Sleep score")).toHaveAttribute("data-state", "empty");
  });
});

describe("U8: cumulative metrics are never judged, on any day", () => {
  const CUMULATIVE = ["Steps", "Intensity minutes", "Average stress"];

  it("a past day: sign and neutral words, tone neutral, state compared (never judged), no verdict colour", () => {
    render(<MetricGroups day={dashboardOk} />);
    expect(deltaOf("Steps")).toHaveTextContent(/^1,291 above your 7-day average \(8,121\)$/);
    expect(deltaOf("Intensity minutes")).toHaveTextContent(/^19 above your 7-day average \(31\)$/);
    expect(deltaOf("Average stress")).toHaveTextContent(/^3\.4 above your 7-day average \(27\.6\)$/);
    for (const name of CUMULATIVE) {
      expect(deltaOf(name)).toHaveAttribute("data-tone", "neutral");
      expect(rowOf(name)).toHaveAttribute("data-state", "compared");
      expect(rowOf(name)).not.toHaveTextContent(/better|worse|than usual/);
    }
    expect(rowIn(screen.getByRole("region", { name: "During the day" }), "Body Battery")).toHaveAttribute("data-state", "compared");
    expect(group("During the day").queryByText(/so far today/)).toBeNull();
    // Only recovery metrics are ever "judged".
    expect(screen.getByRole("region", { name: "During the day" }).querySelector('[data-state="judged"]')).toBeNull();
    // No better/worse tone anywhere in the today group.
    const todayGroup = screen.getByRole("region", { name: "During the day" });
    expect(todayGroup.querySelector('[data-tone="better"], [data-tone="worse"]')).toBeNull();
  });

  it("a past day: a falling stress or step count is neutral too, not 'better' or 'worse'", () => {
    const day = {
      ...dashboardOk,
      stress: { ...dashboardOk.stress, average: { ...dashboardOk.stress.average, deltaVs7d: -6 } },
      activity: { ...dashboardOk.activity, steps: { ...dashboardOk.activity.steps, deltaVs7d: -2000 } },
    };
    render(<MetricGroups day={day} />);
    expect(deltaOf("Average stress")).toHaveTextContent(/^6\.0 below your 7-day average \(27\.6\)$/);
    expect(deltaOf("Average stress")).toHaveAttribute("data-tone", "neutral");
    expect(deltaOf("Steps")).toHaveTextContent(/^2,000 below your 7-day average \(8,121\)$/);
    expect(deltaOf("Steps")).toHaveAttribute("data-tone", "neutral");
  });

  it("a past day: the cumulative metrics carry no valence word, whatever the delta", () => {
    render(<MetricGroups day={dashboardOk} />);
    for (const name of CUMULATIVE) expect(deltaOf(name).textContent).not.toMatch(/sign|good|strain/);
    const bb = rowIn(screen.getByRole("region", { name: "During the day" }), "Body Battery");
    expect(bb).not.toHaveTextContent(/sign|good|strain/);
  });

  it("recovery metrics are still judged on a past day", () => {
    render(<MetricGroups day={dashboardOk} />);
    const night = screen.getByRole("region", { name: "Your last sleep" });
    expect(night.querySelectorAll('[data-tone="better"]')).toHaveLength(0); // sleep score 3.6 < sd 4.2 (P1), duration 0:13 < sd 25 min
    expect(night.querySelectorAll('[data-tone="worse"]')).toHaveLength(2); // resting HR 5.6 > sd 1.8, BB at wake 6.3 > sd 4.8 (HRV in band)
  });

  it("today: 'so far today', no delta, no verdict, only the full-day average as neutral context", () => {
    render(<MetricGroups day={dashboardOk} soFarToday />);
    for (const [name, avg] of [
      ["Steps, so far today", "8,121"],
      ["Intensity minutes, so far today", "31"],
      ["Average stress, so far today", "27.6"],
    ]) {
      const block = rowOf(name);
      expect(block).toHaveAttribute("data-state", "sofar");
      const delta = block.querySelector(".mrow-note") as HTMLElement;
      expect(delta).toHaveAttribute("data-tone", "neutral");
      expect(delta).toHaveTextContent(new RegExp(`^7-day average ${avg} \\(full days\\)$`));
      expect(delta).not.toHaveTextContent(/above|below|better|worse|than usual|[+−]/);
    }
    const bb = rowIn(screen.getByRole("region", { name: "Today so far" }), "Body Battery");
    expect(within(bb).getByText("charged / drained so far")).toBeInTheDocument();
    expect(within(bb).getByText("+62 / −55")).toBeInTheDocument();
    expect(bb).toHaveAttribute("data-state", "sofar");
    expect(screen.getByRole("region", { name: "Today so far" }).querySelector('[data-state="judged"]')).toBeNull();
  });

  it("today: the overnight metrics keep their verdict", () => {
    render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "neutral"); // 3.6 < sd 4.2 (P1)
    expect(deltaOf("Resting heart rate")).toHaveAttribute("data-tone", "worse");
    expect(deltaOf("Body Battery at wake")).toHaveAttribute("data-tone", "worse");
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", "neutral"); // HRV 58 lies inside the balanced band 52–71 (P2)
    expect(rowOf("Sleep score")).toHaveAttribute("data-state", "judged");
  });
});

describe("sparkline partial point (U9)", () => {
  it("is hollow and dotted only on the current day, and only on the cumulative metrics", () => {
    const { container, unmount } = render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(container.querySelectorAll("circle.sparkPartial")).toHaveLength(3);
    expect(container.querySelectorAll("path.sparkPartialLine")).toHaveLength(3);
    for (const name of ["Steps, so far today", "Intensity minutes, so far today", "Average stress, so far today"]) {
      expect(rowOf(name).querySelector("circle.sparkPartial")).not.toBeNull();
      expect(rowOf(name).querySelector("circle.sparkLast")).toBeNull();
    }
    expect(screen.getByRole("region", { name: "Your last sleep" }).querySelector(".sparkPartial")).toBeNull();
    expect(rowOf("Steps, so far today").querySelector("svg")).toHaveAttribute(
      "aria-label",
      expect.stringContaining("19 Nov 9,412 so far today"),
    );
    unmount();

    const past = render(<MetricGroups day={dashboardOk} />);
    expect(past.container.querySelector(".sparkPartial")).toBeNull();
    expect(past.container.querySelector(".sparkPartialLine")).toBeNull();
    expect(past.container.querySelectorAll("circle.sparkLast")).toHaveLength(8);
  });

  it("the sparkline names the 7-day average once per group", () => {
    render(<MetricGroups day={dashboardOk} soFarToday />);
    expect(group("Your last sleep").getByText("Dashed line: your 7-day average.")).toBeInTheDocument();
    expect(group("Today so far").getByText("Dashed line: your 7-day average. Hollow dot: today so far.")).toBeInTheDocument();
  });
});

describe("28-day averages (U7)", () => {
  it("sit in a closed disclosure per group, not under each metric", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    const details = container.querySelectorAll(".mrow-more details");
    expect(details).toHaveLength(2);
    for (const d of details) expect((d as HTMLDetailsElement).open).toBe(false);
    expect(group("Your last sleep").getByText("28-day average 76.9")).toBeInTheDocument();
    expect(group("During the day").getByText("28-day average 8,544")).toBeInTheDocument();
    for (const m of container.querySelectorAll(".mrow")) expect(m).not.toHaveTextContent(/28-day/);
  });
});

describe("with insufficient data", () => {
  it("shows the baseline progress instead of a delta, with the building state", () => {
    render(<MetricGroups day={dashboardInsufficient} />);
    expect(metric("Sleep score").getByText("Learning your normal: 3 of 4 days")).toBeInTheDocument();
    expect(metric("Body Battery at wake").getByText("Learning your normal: 2 of 4 days")).toBeInTheDocument();
    expect(rowOf("Sleep score")).toHaveAttribute("data-state", "building");
    expect(screen.queryByText(/above your|below your/)).toBeNull();
    // 28-day progress is in the disclosure (C6).
    expect(screen.getAllByText("Learning your 28-day average: 3 of 14 days").length).toBeGreaterThan(0);
    expect(screen.queryByText(/Building/)).toBeNull();
  });

  it("adds an aria-hidden dot counter next to the learning text (§1.5.5); the text stays the accessible carrier", () => {
    render(<MetricGroups day={dashboardInsufficient} />);
    const delta = rowOf("Sleep score").querySelector(".mrow-note")!;
    expect(delta).toHaveTextContent(/^Learning your normal: 3 of 4 days$/);
    const dots = delta.querySelector(".baselineDots")!;
    expect(dots).toHaveAttribute("aria-hidden", "true");
    expect(dots.querySelectorAll(".baselineDot")).toHaveLength(4);
    expect(dots.querySelectorAll('.baselineDot[data-filled="true"]')).toHaveLength(3);
    // The 28-day line in the disclosure counts to 14.
    const dd = screen.getAllByText("Learning your 28-day average: 3 of 14 days")[0];
    const dots28 = dd.querySelector(".baselineDots")!;
    expect(dots28).toHaveAttribute("aria-hidden", "true");
    expect(dots28.querySelectorAll(".baselineDot")).toHaveLength(14);
    expect(dots28.querySelectorAll('.baselineDot[data-filled="true"]')).toHaveLength(3);
  });

  it("has no dot counter once the baseline is valid", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    expect(container.querySelector(".mrow .baselineDots")).toBeNull();
  });

  it("shows HRV values as a dash and no reference line without a valid baseline", () => {
    render(<MetricGroups day={dashboardInsufficient} />);
    const section = rowOf("HRV");
    expect(values(section)).toEqual([DASH]);
    expect(section).toHaveAttribute("data-state", "empty");
    expect(within(section).getByText("Learning your normal: 0 of 4 days")).toBeInTheDocument();
    expect(within(section).getByText("Nothing recorded in the last 7 days")).toBeInTheDocument();
    expect(section.querySelector(".metricNote:last-child")).toHaveTextContent("Garmin hasn't set your range yet.");
    expect(section).not.toHaveTextContent(/\b0 ms/);
    expect(rowOf("Sleep score").querySelector(".sparkRef")).toBeNull();
  });

  it("builds bars from the present segments and dashes the null ones", () => {
    const { container } = render(<MetricGroups day={dashboardInsufficient} />);
    const sleep = metric("Sleep duration");
    expect(rowOf("Sleep duration").querySelectorAll(".stackBar .stackSeg")).toHaveLength(3);
    expect(sleep.getByText("Light").closest("li")).toHaveTextContent(`Light ${DASH}`);
    const stress = metric("Average stress");
    expect(rowOf("Average stress").querySelectorAll(".stackBar .stackSeg")).toHaveLength(2);
    expect(stress.getByText("Low").closest("li")).toHaveTextContent(`Low ${DASH}`);
    expect(stress.getByText("High").closest("li")).toHaveTextContent(`High ${DASH}`);
    expect(sleep.getByText("Sleep need 8:00")).toBeInTheDocument(); // unknown baseline: no "(usually —)"
    expect(container.querySelector(".stackSeg")).not.toBeNull();
  });

  it("shows a real zero as 0, not a dash", () => {
    render(<MetricGroups day={dashboardInsufficient} />);
    expect(metric("Intensity minutes").getByText("0 min")).toBeInTheDocument();
    expect(metric("Intensity minutes").getByText("0 moderate, 0 vigorous")).toBeInTheDocument();
  });
});

describe("stacked bars: one ordered ramp and direct labels (§1.5.3)", () => {
  it("sleep ranks deep to awake 1..4, stress ranks high to rest 1..4, never a verdict colour class", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    const ranks = (name: string) =>
      [...rowOf(name).querySelectorAll(".stackBar .stackSeg")].map(
        (s) => `${s.getAttribute("data-seg")}:${s.getAttribute("data-rank")}`,
      );
    expect(ranks("Sleep duration")).toEqual(["deep:1", "light:2", "rem:3", "awake:4"]);
    expect(ranks("Average stress")).toEqual(["rest:4", "low:3", "medium:2", "high:1"]);
    // Attributes only (class and data-*): "a good sign" is real copy now (R6).
    expect(container.innerHTML).not.toMatch(/(class|data-[a-z-]+)="[^"]*(tileSeg|factor-|good|warn|bad)/);
  });

  it("labels each list by a visible caption and gives every segment h:mm", () => {
    render(<MetricGroups day={dashboardOk} />);
    expect(metric("Sleep duration").getByRole("list", { name: "Sleep stages" })).toHaveTextContent("Deep 1:30");
    expect(metric("Average stress").getByRole("list", { name: "Time in stress levels" })).toHaveTextContent("Rest 8:20");
    expect(screen.getByText("Sleep stages")).toBeInTheDocument();
  });
});

describe("activity details", () => {
  it("steps with goal and intensity breakdown", () => {
    render(<MetricGroups day={dashboardOk} />);
    const steps = metric("Steps");
    expect(steps.getByText("9,412")).toBeInTheDocument();
    expect(steps.getByText("9,412 of 8,000")).toBeInTheDocument();
    expect(steps.getByRole("progressbar")).toHaveAttribute("aria-valuenow", "8000");
    expect(steps.getByRole("progressbar")).toHaveAttribute("aria-valuetext", "9,412 of 8,000 steps");
    const intensity = metric("Intensity minutes");
    expect(intensity.getByText("50 min")).toBeInTheDocument();
    expect(intensity.getByText("20 moderate, 15 vigorous")).toBeInTheDocument();
    expect(intensity.getByText("weekly goal 150")).toBeInTheDocument();
  });

  it("gives every metric a sparkline with a dated label and the first and last weekday", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    const imgs = screen.getAllByRole("img");
    expect(imgs).toHaveLength(8);
    expect(imgs[0]).toHaveAttribute("aria-label", expect.stringMatching(/^Last 7 days: 13 Nov 74, .*19 Nov 82$/));
    expect(container.querySelector(".sparkAxis")).toHaveTextContent("FriThu");
  });
});

describe("a day with no data (U10, R21)", () => {
  it("R21: keeps both headings, each with the one sentence; no metrics, dashes or sparklines", () => {
    const { container, unmount } = render(<MetricGroups day={dashboardNoData} />);
    expect(screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent)).toEqual(["Your last sleep", "During the day"]);
    expect(group("Your last sleep").getByText("No sleep was recorded.")).toBeInTheDocument();
    expect(group("During the day").getByText("No activity was recorded on this day.")).toBeInTheDocument();
    expect(container.querySelectorAll(".dayEmpty")).toHaveLength(2);
    unmount();
    render(<MetricGroups day={dashboardNoData} soFarToday />);
    expect(screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent)).toEqual(["Your last sleep", "Today so far"]);
    expect(group("Today so far").getByText("No activity was recorded on this day.")).toBeInTheDocument();
  });

  it("shows no metric rows, dashes or sparklines", () => {
    const { container } = render(<MetricGroups day={dashboardNoData} />);
    expect(container.querySelector(".mrow")).toBeNull();
    expect(container.querySelector("svg")).toBeNull();
    expect(screen.queryByText(DASH)).toBeNull();
    expect(hasNoData(dashboardNoData)).toBe(true);
  });

  it("is not collapsed as soon as one value exists, even a single stress maximum", () => {
    const day = { ...dashboardNoData, stress: { ...dashboardNoData.stress, max: 40 } };
    expect(hasNoData(day)).toBe(false);
    expect(hasNoData(dashboardInsufficient)).toBe(false);
    expect(hasNoData(dashboardOk)).toBe(false);
  });

  it("a day with one value still shows a dash for every missing value and never a zero", () => {
    const day = { ...dashboardNoData, stress: { ...dashboardNoData.stress, max: 40 } };
    const { container } = render(<MetricGroups day={day} />);
    const shown = values(container);
    expect(shown).toHaveLength(9); // the 8 metrics and the Body Battery charged / drained line
    expect(new Set(shown)).toEqual(new Set([DASH]));
    expect(screen.queryByText(/^0$/)).toBeNull();
    expect(screen.queryByText(/(^|\s)0 (ms|bpm|min)\b/)).toBeNull();
    expect(screen.getByText(`${DASH} of ${DASH}`)).toBeInTheDocument();
    expect(screen.getByText(`${DASH} moderate, ${DASH} vigorous`)).toBeInTheDocument();
    expect(screen.getByText(`weekly goal ${DASH}`)).toBeInTheDocument();
    expect(screen.getByText(`Sleep need ${DASH}`)).toBeInTheDocument();
    expect(screen.getByText(`Quality: ${DASH}`)).toBeInTheDocument();
    expect(container.querySelector(".stackBar")).toBeNull();
    expect(container.querySelector(".goalTrack")).toBeNull();
    expect(container.querySelector("svg")).toBeNull();
    expect(screen.getAllByText("Nothing recorded in the last 7 days")).toHaveLength(8);
  });
});

describe("open-set values", () => {
  it("renders an unknown qualifier as raw text and an unknown HRV status as words, as the days table does (R9)", () => {
    const day = {
      ...dashboardOk,
      sleep: { ...dashboardOk.sleep, qualifier: "SUPERB" },
      hrv: { ...dashboardOk.hrv, status: "NEW_STATUS" },
    };
    render(<MetricGroups day={day} />);
    expect(screen.getByText("Quality: SUPERB")).toBeInTheDocument();
    expect(screen.getByText("New status")).toBeInTheDocument();
    expect(screen.queryByText("NEW_STATUS")).not.toBeInTheDocument();
  });
});

describe("nothing is carried by colour alone", () => {
  it("every tone is accompanied by a direction word and a valence word in the text", () => {
    const { container } = render(<MetricGroups day={dashboardOk} />);
    for (const delta of container.querySelectorAll('.mrow-note[data-tone="better"], .mrow-note[data-tone="worse"]')) {
      expect(delta.textContent).toMatch(/^\d\S* (above|below) your 7-day average \(\d\S*\), a (good|strain) sign$/);
    }
    // No hidden duplicate verdict text.
    expect(container.querySelector(".srOnly, .tileSrOnly")).toBeNull();
  });
});

const noSd = (m: Metric): Metric => ({ ...m, baseline28d: { ...m.baseline28d, sd: null } });

describe("R16 fallback: fixed margins apply when baseline28d.sd is null", () => {
  const withDelta = (path: "score" | "duration" | "hrv" | "rhr" | "bb", deltaVs7d: number): DashboardDay => {
    const d = dashboardOk;
    switch (path) {
      case "score": return { ...d, sleep: { ...d.sleep, score: { ...noSd(d.sleep.score), deltaVs7d } } };
      case "duration": return { ...d, sleep: { ...d.sleep, duration: { ...noSd(d.sleep.duration), deltaVs7d } } };
      // band nulled: the P2 balanced-band rule is tested separately; here the plain R16 margin applies
      case "hrv": return { ...d, hrv: { ...d.hrv, band: { lowUpper: null, balancedLow: null, balancedUpper: null }, lastNight: { ...noSd(d.hrv.lastNight), deltaVs7d } } };
      case "rhr": return { ...d, restingHeartRate: { ...noSd(d.restingHeartRate), deltaVs7d } };
      case "bb": return { ...d, bodyBattery: { ...d.bodyBattery, atWake: { ...noSd(d.bodyBattery.atWake), deltaVs7d } } };
    }
  };
  const cases: [string, "score" | "duration" | "hrv" | "rhr" | "bb", string, number, boolean, string, string][] = [
    ["sleep score", "score", "Sleep score", 2, true, "78.4", "2.0"],
    ["sleep duration", "duration", "Sleep duration", 1200, true, "7:12", "0:20"],
    ["HRV", "hrv", "HRV", 3, true, "60.1", "3.0"],
    ["resting HR", "rhr", "Resting heart rate", 2, false, "49.4", "2.0"],
    ["Body Battery at wake", "bb", "Body Battery at wake", 5, true, "70.3", "5.0"],
  ];
  const EPS = 0.001;

  describe.each(cases)("%s", (_n, path, label, margin, higherIsBetter, avg, size) => {
    const inLine = `In line with your 7-day average (${avg})`;
    const sign = (d: number) => (d > 0 === higherIsBetter ? "a good sign" : "a strain sign");
    const tone = (d: number) => (d > 0 === higherIsBetter ? "better" : "worse");

    it.each([-1, 1])("just under the margin (direction %i): in line, neutral, no valence word", (dir) => {
      render(<MetricGroups day={withDelta(path, dir * (margin - EPS))} />);
      expect(deltaOf(label).textContent).toBe(inLine);
      expect(deltaOf(label)).toHaveAttribute("data-tone", "neutral");
      expect(deltaOf(label).textContent).not.toMatch(/sign/);
    });

    it.each([-1, 1])("exactly the margin (direction %i): judged with colour and a valence word", (dir) => {
      const d = dir * margin;
      render(<MetricGroups day={withDelta(path, d)} />);
      expect(deltaOf(label).textContent).toBe(`${size} ${d > 0 ? "above" : "below"} your 7-day average (${avg}), ${sign(d)}`);
      expect(deltaOf(label)).toHaveAttribute("data-tone", tone(d));
    });

    it.each([-1, 1])("above the margin (direction %i): judged", (dir) => {
      const d = dir * (margin + (path === "duration" ? 600 : 1));
      render(<MetricGroups day={withDelta(path, d)} />);
      expect(deltaOf(label).textContent).toMatch(new RegExp(`${d > 0 ? "above" : "below"} your 7-day average \\(${avg.replace(".", "\\.")}\\), ${sign(d)}$`));
      expect(deltaOf(label)).toHaveAttribute("data-tone", tone(d));
    });
  });

  it("does not touch cumulative metrics: a small delta is still plain neutral words, never 'In line' by margin", () => {
    const day = { ...dashboardOk, activity: { ...dashboardOk.activity, steps: { ...dashboardOk.activity.steps, deltaVs7d: 1 } } };
    render(<MetricGroups day={day} />);
    expect(deltaOf("Steps").textContent).toMatch(/^1 above your 7-day average \(/);
    expect(deltaOf("Steps")).toHaveAttribute("data-tone", "neutral");
  });
});

describe("P1: the verdict margin is the personal 28-day SD", () => {
  const withSd = (path: "score" | "rhr", deltaVs7d: number, sd: number | null): DashboardDay =>
    path === "score"
      ? { ...dashboardOk, sleep: { ...dashboardOk.sleep, score: { ...dashboardOk.sleep.score, deltaVs7d, baseline28d: { ...dashboardOk.sleep.score.baseline28d, sd } } } }
      : { ...dashboardOk, restingHeartRate: { ...dashboardOk.restingHeartRate, deltaVs7d, baseline28d: { ...dashboardOk.restingHeartRate.baseline28d, sd } } };
  const cases: [string, "score" | "rhr", string, number, string][] = [
    ["sleep score", "score", "Sleep score", 4.2, "78.4"],
    ["resting HR", "rhr", "Resting heart rate", 1.8, "49.4"],
  ];

  describe.each(cases)("%s (sd %#)", (_n, path, label, sd, avg) => {
    it.each([-1, 1])("just under sd (direction %i): in line, neutral", (dir) => {
      render(<MetricGroups day={withSd(path, dir * (sd - 0.1), sd)} />);
      expect(deltaOf(label).textContent).toBe(`In line with your 7-day average (${avg})`);
      expect(deltaOf(label)).toHaveAttribute("data-tone", "neutral");
    });
    it.each([-1, 1])("exactly sd (direction %i): judged", (dir) => {
      render(<MetricGroups day={withSd(path, dir * sd, sd)} />);
      expect(deltaOf(label).textContent).toMatch(/, a (good|strain) sign$/);
      expect(deltaOf(label)).not.toHaveAttribute("data-tone", "neutral");
    });
    it.each([-1, 1])("just over sd (direction %i): judged", (dir) => {
      render(<MetricGroups day={withSd(path, dir * (sd + 0.1), sd)} />);
      expect(deltaOf(label).textContent).toMatch(/, a (good|strain) sign$/);
      expect(deltaOf(label)).not.toHaveAttribute("data-tone", "neutral");
    });
  });

  it("a larger sd widens the margin beyond the fixed one: delta 3 with sd 5 is in line, with sd null (margin 2) it is judged", () => {
    const { unmount } = render(<MetricGroups day={withSd("score", 3, 5)} />);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "neutral");
    unmount();
    render(<MetricGroups day={withSd("score", 3, null)} />);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "better");
  });

  it("a smaller sd narrows the margin: resting HR delta 1.5 with sd 1.0 is judged though the fixed margin is 2", () => {
    render(<MetricGroups day={withSd("rhr", 1.5, 1.0)} />);
    expect(deltaOf("Resting heart rate")).toHaveAttribute("data-tone", "worse");
  });

  it("sd null falls back to the fixed margin: just under 2 in line, exactly 2 judged", () => {
    const { unmount } = render(<MetricGroups day={withSd("score", 1.9, null)} />);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "neutral");
    unmount();
    render(<MetricGroups day={withSd("score", 2, null)} />);
    expect(deltaOf("Sleep score")).toHaveAttribute("data-tone", "better");
  });

  it("the P2 band wins over sd: HRV inside the band is never judged, even far above a tiny sd", () => {
    const day: DashboardDay = {
      ...dashboardOk,
      hrv: { ...dashboardOk.hrv, lastNight: { ...dashboardOk.hrv.lastNight, value: 60, deltaVs7d: 9, baseline28d: { ...dashboardOk.hrv.lastNight.baseline28d, sd: 1 } } },
    };
    render(<MetricGroups day={day} />);
    expect(deltaOf("HRV").textContent).toBe("9.0 above your 7-day average (60.1), within your balanced range");
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", "neutral");
  });

  it("a cumulative metric ignores sd", () => {
    const steps = { ...dashboardOk.activity.steps, deltaVs7d: 1 };
    render(<MetricGroups day={{ ...dashboardOk, activity: { ...dashboardOk.activity, steps: { ...steps, baseline28d: { ...steps.baseline28d, sd: 0.1 } } } }} />);
    expect(deltaOf("Steps")).toHaveAttribute("data-tone", "neutral");
    expect(deltaOf("Steps").textContent).toMatch(/^1 above your 7-day average/);
  });
});

describe("P2: HRV inside Garmin's balanced band is not judged", () => {
  const hrvDay = (value: number, deltaVs7d: number, band: DashboardDay["hrv"]["band"] = { lowUpper: 45, balancedLow: 52, balancedUpper: 71 }): DashboardDay => ({
    ...dashboardOk,
    hrv: { ...dashboardOk.hrv, band, lastNight: { ...dashboardOk.hrv.lastNight, value, deltaVs7d } },
  });
  const neutral = () => {
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", "neutral");
    expect(deltaOf("HRV").textContent).not.toMatch(/sign/);
  };

  it("inside the band, below the average: neutral, 'within your balanced range'", () => {
    render(<MetricGroups day={hrvDay(60, -5.3)} />);
    expect(deltaOf("HRV").textContent).toBe("5.3 below your 7-day average (60.1), within your balanced range");
    neutral();
  });

  it("inside the band, above the average: neutral, 'within your balanced range'", () => {
    render(<MetricGroups day={hrvDay(60, 5.3)} />);
    expect(deltaOf("HRV").textContent).toBe("5.3 above your 7-day average (60.1), within your balanced range");
    neutral();
  });

  it("a zero delta inside the band reads 'In line' as before", () => {
    render(<MetricGroups day={hrvDay(60, 0)} />);
    expect(deltaOf("HRV").textContent).toBe("In line with your 7-day average (60.1)");
    neutral();
  });

  it("a delta that rounds to zero inside the band reads plain 'In line', with no suffix", () => {
    render(<MetricGroups day={hrvDay(60, 0.04)} />);
    expect(deltaOf("HRV").textContent).toBe("In line with your 7-day average (60.1)");
    neutral();
  });

  it.each([52, 71])("exactly at a band edge (%i) counts as inside", (value) => {
    render(<MetricGroups day={hrvDay(value, -6)} />);
    expect(deltaOf("HRV").textContent).toBe("6.0 below your 7-day average (60.1), within your balanced range");
    neutral();
  });

  it.each([
    [51.9, -8, "worse", "a strain sign", "below"],
    [71.1, 8, "better", "a good sign", "above"],
  ])("just outside the band (%f): R16 applies, colour and valence", (value, delta, tone, sign, dir) => {
    render(<MetricGroups day={hrvDay(value, delta)} />);
    expect(deltaOf("HRV").textContent).toBe(`8.0 ${dir} your 7-day average (60.1), ${sign}`);
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", tone);
  });

  it("just outside the band but within the margin: R16 says in line", () => {
    render(<MetricGroups day={hrvDay(51.9, -2)} />);
    expect(deltaOf("HRV").textContent).toBe("In line with your 7-day average (60.1)");
  });

  it.each([
    ["null band", { lowUpper: null, balancedLow: null, balancedUpper: null }],
    ["incomplete band", { lowUpper: 45, balancedLow: 52, balancedUpper: null }],
    ["band without a lower edge", { lowUpper: 45, balancedLow: null, balancedUpper: 71 }],
  ])("%s: R16 applies", (_n, band) => {
    render(<MetricGroups day={hrvDay(60, -8, band)} />);
    expect(deltaOf("HRV").textContent).toBe("8.0 below your 7-day average (60.1), a strain sign");
    expect(deltaOf("HRV")).toHaveAttribute("data-tone", "worse");
  });

  it("other recovery metrics are unaffected by the HRV band", () => {
    render(<MetricGroups day={hrvDay(60, -5.3)} />);
    expect(deltaOf("Resting heart rate").textContent).not.toMatch(/balanced range/);
    expect(deltaOf("Body Battery at wake").textContent).not.toMatch(/balanced range/);
    expect(deltaOf("Body Battery at wake").textContent).toMatch(/strain sign$/);
  });
});

describe("R19: sleep need", () => {
  const need = (actual: number | null, baseline: number | null): DashboardDay => ({
    ...dashboardOk,
    sleep: { ...dashboardOk.sleep, needMinutes: { actual, baseline } },
  });
  it("drops '(usually …)' when actual equals baseline as displayed", () => {
    render(<MetricGroups day={need(480, 480)} />);
    expect(screen.getByText("Sleep need 8:00")).toBeInTheDocument();
    expect(screen.queryByText(/usually/)).toBeNull();
  });
  it("keeps it when they differ", () => {
    render(<MetricGroups day={need(525, 480)} />);
    expect(screen.getByText("Sleep need 8:45 (usually 8:00)")).toBeInTheDocument();
  });
});

describe("R16 margin cannot be forgotten (types)", () => {
  it("a judged metric without its recovery margin does not compile; a cumulative one cannot take a margin", () => {
    const ok = () => (
      <>
        <MetricRow label="x" metric={dashboardOk.sleep.score} higherIsBetter recoveryKey="sleepScore" />
        <MetricRow label="y" metric={dashboardOk.activity.steps} higherIsBetter={null} />
      </>
    );
    // @ts-expect-error: a recovery metric must name its R16 margin.
    const missingKey = () => <MetricRow label="x" metric={dashboardOk.sleep.score} higherIsBetter />;
    // @ts-expect-error: a cumulative metric is never judged, so it has no margin.
    const keyOnCumulative = () => <MetricRow label="y" metric={dashboardOk.activity.steps} higherIsBetter={null} recoveryKey="hrv" />;
    expect([ok, missingKey, keyOnCumulative]).toHaveLength(3);
  });
});
