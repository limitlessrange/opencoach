import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ActivitiesTable, DaysTable, StreamsTable } from "@/components/Tables";
import { setActiveLang } from "@/lib/i18n";

// /settings overflowed at 360 px: every table must sit in the horizontal scroll wrapper (.tableWrap,
// overflow-x: auto, guarded in layout.test.ts) so a wide table scrolls instead of widening the page.
describe("settings tables scroll inside a wrapper", () => {
  it.each([
    ["Streams", () => (
      <StreamsTable
        remote={{ state: "ready", data: [{ stream: "SLEEP", oldestSyncedDate: "2026-05-01", newestSyncedDate: "2026-11-19",
          backfillComplete: true, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] }}
      />
    )],
    ["Recent days", () => (
      <DaysTable
        remote={{ state: "ready", data: [{ date: "2026-11-19", restingHeartRate: 50, steps: 9000, stressAvg: 30,
          bodyBatteryMax: 80, bodyBatteryMin: 20, sleepScore: 80, sleepSeconds: 27000, hrvLastNightAvg: 60, hrvStatus: "BALANCED" }] }}
      />
    )],
    ["Recent activities", () => (
      <ActivitiesTable
        remote={{ state: "ready", data: [{ activityId: 1, name: "Run", typeKey: "running", startTimeLocal: "2026-11-19T07:00:00",
          durationSeconds: 1800, averageHeartRate: 140, maxHeartRate: 170, trainingLoad: 80, fileStatus: "PARSED", heartRateSampleCount: 1800 }] }}
      />
    )],
  ])("%s", (_, ui) => {
    const { container } = render(ui());
    const tables = container.querySelectorAll("table");
    expect(tables.length).toBe(1);
    tables.forEach((t) => expect(t.parentElement).toHaveClass("tableWrap"));
  });
});

describe("quiet tables", () => {
  it("error state leads with Problem: and uses no badge class", () => {
    const { container } = render(
      <StreamsTable remote={{ state: "error", message: "Could not load the sync status. Try again in a moment." }} />,
    );
    expect(screen.getByRole("alert")).toHaveTextContent(/^Problem: Could not load/);
    expect(container.querySelector('[class*="badge"], [class*="pill"]')).toBeNull();
  });
});

describe("enum codes as words (R9)", () => {
  it("stream names and activity types", () => {
    render(
      <>
        <StreamsTable
          remote={{ state: "ready", data: [{ stream: "DAILY_HEART_RATE", oldestSyncedDate: null, newestSyncedDate: null,
            backfillComplete: false, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] }}
        />
        <ActivitiesTable
          remote={{ state: "ready", data: [{ activityId: 2, name: null, typeKey: "strength_training", startTimeLocal: "2026-11-19T07:00:00",
            durationSeconds: null, averageHeartRate: null, maxHeartRate: null, trainingLoad: null, fileStatus: null, heartRateSampleCount: null }] }}
        />
      </>,
    );
    expect(screen.getByText("Daily heart rate")).toBeInTheDocument();
    expect(screen.getByText("Strength training")).toBeInTheDocument();
    expect(screen.queryByText("DAILY_HEART_RATE")).not.toBeInTheDocument();
  });

  it.each([
    ["nl", "WEIGHT", "Gewicht"],
    ["nl", "WEIGHT_GOAL", "Gewichtsdoel"],
    ["en", "WEIGHT", "Weight"],
    ["en", "WEIGHT_GOAL", "Weight goal"],
  ] as const)("%s names the %s sync stream", (lang, stream, label) => {
    setActiveLang(lang);
    render(
      <StreamsTable
        remote={{ state: "ready", data: [{ stream, oldestSyncedDate: null, newestSyncedDate: null,
          backfillComplete: false, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] }}
      />,
    );
    expect(screen.getByText(label)).toBeInTheDocument();
    expect(screen.queryByText(stream)).not.toBeInTheDocument();
  });
});
