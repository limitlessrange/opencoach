"use client";

import { useState } from "react";
import { ApiError, triggerSync, type SyncStatus } from "@/lib/api";
import { formatDateTime, formatText } from "@/lib/format";
import { codeLabel } from "@/lib/workouts";
import { useT } from "@/components/i18n/LangProvider";
import { Note, type NoteKind } from "./Note";
import { Section } from "./ui/Section";

type Notice = { kind: NoteKind; text: string };

function SyncButton({
  running,
  onTriggered,
}: {
  running: boolean;
  onTriggered: () => void;
}) {
  const { settings: t } = useT();
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);

  async function handleClick() {
    setBusy(true);
    setNotice(null);
    try {
      const outcome = await triggerSync();
      switch (outcome.result) {
        case "STARTED":
          setNotice({ kind: "ok", text: t.connection.syncStarted });
          break;
        case "ALREADY_RUNNING":
          setNotice({ kind: "warn", text: t.connection.alreadyRunning });
          break;
        case "DISABLED":
          setNotice({ kind: "error", text: t.connection.syncDisabled(outcome.reason) });
          break;
      }
      onTriggered();
    } catch (e) {
      setNotice({
        kind: "error",
        text:
          e instanceof ApiError && e.status === null
            ? t.unreachable
            : t.sync.couldNotStart,
      });
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="settingsAction">
      {/* v4 §5: Nu ophalen is an ink 600 text row, not a filled button (Settings has no ink button). */}
      <button type="button" className="st-row st-act" onClick={handleClick} disabled={busy || running}>
        <span>{busy ? t.sync.starting : running ? t.sync.runningButton : t.sync.syncNow}</span>
      </button>
      {notice && (
        <Note kind={notice.kind} role="status">
          {notice.text}
        </Note>
      )}
    </div>
  );
}

export function SyncStatusCard({
  status,
  onTriggered,
}: {
  status: SyncStatus;
  onTriggered: () => void;
}) {
  const { settings: t } = useT();
  const { lastRun } = status;
  return (
    <Section title={t.sync.title} className="ui-s6">
      <p className="settingsStatusLine">
        {t.sync.statusLine(status.enabled, status.running)}
      </p>

      {!status.enabled && (
        <div className="settingsNote settingsNote-error" role="alert">
          <p>
            <strong>{t.note.error}</strong> {formatText(status.disabledReason)}
          </p>
          <p>{t.sync.disabledHint}</p>
        </div>
      )}

      <h3>{t.sync.lastRun}</h3>
      {lastRun ? (
        <dl className="settingsFacts">
          <dt>{t.sync.trigger}</dt>
          <dd>{codeLabel(t.codes.trigger, lastRun.trigger)}</dd>
          <dt>{t.sync.status}</dt>
          <dd>{codeLabel(t.codes.runStatus, lastRun.status)}</dd>
          <dt>{t.sync.started}</dt>
          <dd>{formatDateTime(lastRun.startedAt)}</dd>
          <dt>{t.sync.finished}</dt>
          <dd>{formatDateTime(lastRun.finishedAt)}</dd>
          <dt>{t.sync.error}</dt>
          <dd className={lastRun.error ? "settingsErrorText" : undefined}>{formatText(lastRun.error)}</dd>
        </dl>
      ) : (
        <p className="settingsEmpty">{t.sync.noRun}</p>
      )}

      <SyncButton running={status.running} onTriggered={onTriggered} />
    </Section>
  );
}
