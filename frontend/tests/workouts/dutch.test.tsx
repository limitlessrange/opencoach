import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { GarminConnectionCard } from "@/components/GarminConnectionCard";
import { RouteLine, formatRouteDistance } from "@/components/route/RouteLine";
import { SyncStatusCard } from "@/components/SyncStatusCard";
import { ActivitiesTable, StreamsTable } from "@/components/Tables";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import { setActiveLang } from "@/lib/i18n";
import { formatDistanceKm, formatPace, formatTypeKey, formatWhen, formatZoneTime, overlapSentence } from "@/lib/workouts";
import { route } from "../fixtures/home";
import { workoutDetail, workoutListPage1 } from "../fixtures/workouts";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const stub = (...r: Response[]) => {
  const fn = vi.fn();
  for (const x of r) fn.mockResolvedValueOnce(x);
  // The Kracht door on the list reads /api/strength on its own; it must not take the list's answer.
  vi.stubGlobal("fetch", (path: string, init?: RequestInit) =>
    path === "/api/strength"
      ? Promise.resolve(new Response(JSON.stringify({ advice: [], exercises: [] })))
      : path === "/api/functions"
        ? Promise.resolve(new Response("{}", { status: 404 })) // an older server: CONNECTED (ADR 0033 section 9)
        : path === "/api/workouts/manual"
          ? Promise.resolve(new Response(JSON.stringify({ workouts: [] }))) // the group "Zelf ingevoerd" (ADR 0033)
          : fn(path, init),
  );
};

describe("Dutch workouts", () => {
  it("the list speaks Dutch: title, headings, row text and filter", async () => {
    setActiveLang("nl");
    stub(json(workoutListPage1));
    render(<WorkoutList />);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Trainingen");
    expect(screen.getByRole("status")).toHaveTextContent("Trainingen laden");
    const link = await screen.findByRole("link", { name: /Basketball/ });
    expect(link).toHaveTextContent("wo 18 nov");
    expect(link).not.toHaveTextContent("19:05");
    expect(link).toHaveTextContent("geen afstand");
    expect(screen.getByRole("group", { name: "Filter op type" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Alles" })).toBeInTheDocument();
  });

  it("the detail page speaks Dutch: sections, stat labels and zone text", async () => {
    setActiveLang("nl");
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1234567890" />);
    expect(await screen.findByRole("heading", { level: 2, name: "De ochtenden erna" })).toBeInTheDocument();
    const summary = screen.getByRole("region", { name: "Samenvatting" });
    expect(within(summary).getByText("gem. bpm")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Hoe zwaar het was" })).toBeInTheDocument();
    expect(screen.getByText("Tijd per zone")).toBeInTheDocument();
    expect(screen.getByText(/Vergeleken met je andere trainingen/)).toBeInTheDocument();
  });

  it("the route legend and label are Dutch", () => {
    setActiveLang("nl");
    render(<RouteLine route={route} distanceMeters={8400} direction />);
    expect(screen.getByRole("img", { name: "Route, 8,4 km" })).toBeInTheDocument();
    expect(screen.getByText("Richting")).toBeInTheDocument();
    expect(screen.getByRole("list", { name: "Hartslagzones op de lijn" })).toBeInTheDocument();
  });

  it("settings cards and tables speak Dutch, with enum codes translated", async () => {
    setActiveLang("nl");
    render(
      <>
        <SyncStatusCard
          onTriggered={() => {}}
          status={{ enabled: false, disabledReason: "Geen sleutel", running: false, streams: [], lastRun: { id: 1, trigger: "MANUAL", status: "PARTIAL", startedAt: "2026-11-18T07:30:00Z", finishedAt: null, error: null } }}
        />
        <StreamsTable
          remote={{ state: "ready", data: [{ stream: "DAILY_HEART_RATE", oldestSyncedDate: null, newestSyncedDate: null, backfillComplete: false, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] }}
        />
        <ActivitiesTable
          remote={{ state: "ready", data: [{ activityId: 2, name: null, typeKey: "strength_training", startTimeLocal: "2026-11-19T07:00:00", durationSeconds: null, averageHeartRate: null, maxHeartRate: null, trainingLoad: null, fileStatus: null, heartRateSampleCount: null }] }}
        />
      </>,
    );
    expect(screen.getByText("Synchronisatie: uit · wacht")).toBeInTheDocument();
    expect(screen.getByText("Nu synchroniseren")).toBeInTheDocument();
    expect(screen.getByText("Handmatig")).toBeInTheDocument();
    expect(screen.getByText("Deels gelukt")).toBeInTheDocument();
    expect(screen.getByText("Dagelijkse hartslag")).toBeInTheDocument();
    expect(screen.getByText("Krachttraining")).toBeInTheDocument();
    expect(screen.getByText("Bezig")).toBeInTheDocument();
  });

  it("the Garmin connection card speaks Dutch", async () => {
    setActiveLang("nl");
    stub(json({ state: "NOT_CONNECTED", source: null, managedByEnvironment: false, keySetAt: null, expiresOn: null, daysUntilExpiry: null, rejectedReason: null }));
    render(<GarminConnectionCard onChanged={() => {}} />);
    expect(await screen.findByText("Garmin: niet gekoppeld")).toBeInTheDocument();
    expect(screen.getByLabelText("Garmin Personal API-sleutel")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Sleutel opslaan" })).toBeInTheDocument();
  });
});

describe("Dutch formatting of workout numbers", () => {
  it("distance uses a decimal comma, pace keeps m:ss", () => {
    setActiveLang("nl");
    expect(formatDistanceKm(7500)).toBe("7,5 km");
    expect(formatRouteDistance(8400)).toBe("8,4 km");
    expect(formatRouteDistance(640)).toBe("640 m");
    expect(formatPace(7500, 7500 * 0.312)).toBe("5:12");
    expect(formatDistanceKm(null)).toBe("—");
  });

  it("English keeps the decimal point", () => {
    expect(formatDistanceKm(7500)).toBe("7.5 km");
    expect(formatPace(10000, 3120)).toBe("5:12");
  });

  it("dates, zone times and type names follow the language", () => {
    setActiveLang("nl");
    expect(formatWhen("2026-11-18T19:05:00")).toBe("wo 18 nov, 19:05");
    expect(formatZoneTime(3900)).toBe("1 u 05 min");
    expect(formatTypeKey("running")).toBe("Hardlopen");
    expect(formatTypeKey(null)).toBe("Overig");
    expect(formatTypeKey("some_new_type")).toBe("Some new type");
    expect(overlapSentence({ name: "Krachttraining", typeKey: null, startTimeLocal: "2026-11-18T21:30:00" })).toBe("Je deed ook Krachttraining op wo om 21:30");
  });
});
