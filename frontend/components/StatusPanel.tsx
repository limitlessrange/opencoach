"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import {
  ApiError,
  getActivities,
  getDays,
  getSyncStatus,
  type ActivitySummary,
  type DaySummary,
  type SyncStatus,
} from "@/lib/api";
import { useT } from "@/components/i18n/LangProvider";
import { T } from "@/lib/i18n";
import { Note } from "./Note";
import { ActivitiesTable, DaysTable, StreamsTable, type Remote } from "./Tables";
import { GarminConnectionCard } from "./GarminConnectionCard";
import { SyncStatusCard } from "./SyncStatusCard";
import { Disclosure } from "./ui/Disclosure";
import { Section } from "./ui/Section";

const POLL_MS = 5000;

function describe(e: unknown, failed: string): string {
  if (e instanceof ApiError && e.status === null) return T().settings.unreachableLong;
  return failed;
}

async function load<R>(fn: () => Promise<R>, failed: () => string): Promise<Remote<R>> {
  try {
    return { state: "ready", data: await fn() };
  } catch (e) {
    return { state: "error", message: describe(e, failed()) };
  }
}

const fetchStatus = () => load(getSyncStatus, () => T().settings.panel.loadStatus);
const fetchData = () =>
  Promise.all([
    load(() => getDays(14), () => T().settings.panel.loadDays),
    load(() => getActivities(20), () => T().settings.panel.loadActivities),
  ]);

export default function Dashboard() {
  const { settings: t } = useT();
  const [status, setStatus] = useState<Remote<SyncStatus>>({ state: "loading" });
  const [days, setDays] = useState<Remote<DaySummary[]>>({ state: "loading" });
  const [activities, setActivities] = useState<Remote<ActivitySummary[]>>({ state: "loading" });

  const refreshStatus = useCallback(async () => {
    setStatus(await fetchStatus());
  }, []);

  const refreshData = useCallback(async () => {
    const [d, a] = await fetchData();
    setDays(d);
    setActivities(a);
  }, []);

  // Initial load.
  useEffect(() => {
    let cancelled = false;
    void fetchStatus().then((r) => !cancelled && setStatus(r));
    void fetchData().then(([d, a]) => {
      if (cancelled) return;
      setDays(d);
      setActivities(a);
    });
    return () => {
      cancelled = true;
    };
  }, []);

  const running = status.state === "ready" && status.data.running;

  // Poll while a sync is running.
  useEffect(() => {
    if (!running) return;
    const id = setInterval(() => void refreshStatus(), POLL_MS);
    return () => clearInterval(id);
  }, [running, refreshStatus]);

  // When a run finishes, reload the data it produced.
  const wasRunning = useRef(false);
  useEffect(() => {
    if (wasRunning.current && !running) void refreshData();
    wasRunning.current = running;
  }, [running, refreshData]);

  const streams: Remote<SyncStatus["streams"]> =
    status.state === "ready" ? { state: "ready", data: status.data.streams } : status;

  return (
    <>
      {status.state === "loading" && (
        <Section title={t.panel.syncTitle} className="ui-s6">
          <p className="settingsEmpty">{t.loading}</p>
        </Section>
      )}
      {status.state === "error" && (
        <Section title={t.panel.syncTitle} className="ui-s6">
          <Note kind="error" role="alert">
            {status.message}
          </Note>
          <div className="settingsButtons">
            <button type="button" className="ui-btn2" onClick={() => void refreshStatus()}>
              {t.retry}
            </button>
          </div>
        </Section>
      )}
      {status.state === "ready" && (
        <SyncStatusCard status={status.data} onTriggered={() => void refreshStatus()} />
      )}
      {/* The tables are the arithmetic behind the two sections above: one disclosure, closed (system.md 4.8). */}
      <Section title={t.panel.dataTitle} className="settingsData">
        <Disclosure summary={t.panel.dataSummary}>
          <div className="settingsTables">
            <StreamsTable remote={streams} />
            <DaysTable remote={days} />
            <ActivitiesTable remote={activities} />
          </div>
        </Disclosure>
      </Section>
      {/* v4 D21 order: Taal → Gegevens (sync, data) → Garmin-sleutel → the destructive group last. */}
      <GarminConnectionCard onChanged={() => void refreshStatus()} />
    </>
  );
}
