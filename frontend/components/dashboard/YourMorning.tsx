"use client";

import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from "react";
import "./your-morning.css";
import { Disclosure } from "@/components/ui/Disclosure";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { Segmented } from "@/components/ui/Segmented";
import {
  ApiError,
  getDashboard,
  putCheckin,
  type CheckIn,
  type DashboardDay,
  type YouVsGarminDay,
} from "@/lib/api";
import { DASH, formatDayShort, formatTime } from "@/lib/format";
import type { Dict } from "@/lib/i18n";
import { useT } from "@/components/i18n/LangProvider";

const SCALE = [1, 2, 3, 4, 5] as const;

function saveErrorText(error: unknown, m: Dict["day"]["morning"]): string {
  const status = error instanceof ApiError ? error.status : null;
  if (status === null || status === 502) return m.saveUnreachable;
  if (status === 400) return m.saveRejected;
  return m.saveFailed;
}

/** "Your morning" (ADR 0008 section 6, design direction level 4 sections 3-4). Key it by date: state starts from `day`. */
export function YourMorning({ day, isToday }: { day: DashboardDay; isToday: boolean }) {
  const m = useT().day.morning;
  const [checkin, setCheckin] = useState<CheckIn | null>(day.checkin);
  const [strip, setStrip] = useState<YouVsGarminDay[]>(day.youVsGarmin);
  const [editing, setEditing] = useState(false);
  const [justSaved, setJustSaved] = useState(false);
  const editRef = useRef<HTMLButtonElement>(null);
  const focusEdit = useRef(false);
  const live = useRef(true);
  const reread = useRef(0); // only the latest re-read may write the strip

  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);

  useLayoutEffect(() => {
    if (focusEdit.current && !editing) {
      focusEdit.current = false;
      editRef.current?.focus();
    }
  });

  const checkins = strip.filter((d) => d.energy !== null).length;
  const showForm = isToday && (checkin === null || editing);
  if (!isToday && checkin === null && checkins < 2) return null;

  function saved(next: CheckIn) {
    setJustSaved(true);
    // Saved for another day (tab left open past midnight): it is stored, but not this view's check-in.
    if (next.date !== day.date) return;
    setCheckin(next);
    setEditing(false);
    // The status line announces the save; focus goes back to Edit (the Save button is gone), not to a second announcement.
    focusEdit.current = true;
    // The strip's last row is this date: show the energy now, then take agreement (the server's call) from a re-read.
    // Until it lands (or if it fails) the agreement clause is dropped when the energy changed: a stale "you feel
    // better than Garmin thinks" next to a new rating would be wrong.
    setStrip((s) =>
      s.map((d, i) =>
        i === s.length - 1 ? { ...d, energy: next.energy, agreement: d.energy === next.energy ? d.agreement : null } : d,
      ),
    );
    const mine = ++reread.current;
    getDashboard(day.date).then(
      (fresh) => {
        if (live.current && mine === reread.current) setStrip(fresh.youVsGarmin);
      },
      () => {
        // The saved check-in stands; the strip keeps what it has.
      },
    );
  }

  const last = strip[strip.length - 1];
  const sentence = checkin ? youVsGarmin(checkin.energy, last, m) : null;

  return (
    <Section title={m.title} className="ui-s4 yourMorning">
      {showForm ? (
        // Unanswered, the form is one 44 px row that opens (page budget, system.md section 5); editing opens it.
        <Disclosure summary={<><span>{m.question}</span>{checkin === null && <span className="ui-sub">{m.notAnswered}</span>}</>} defaultOpen={checkin !== null} className="ciOpen">
          <CheckinForm
            initial={checkin}
            focusOnMount={editing}
            onSaved={saved}
            onCancel={
              checkin
                ? () => {
                    focusEdit.current = true;
                    setEditing(false);
                  }
                : null
            }
          />
          {checkins < 2 && <Strip days={strip} isToday={isToday} checkins={checkins} />}
        </Disclosure>
      ) : (
        checkin && (
          <div className="ciResult">
            <p className="ciSentence">{sentence}</p>
            <p className="ui-sub">
              {[
                m.energy(checkin.energy),
                isToday && formatTime(checkin.updatedAt) !== DASH ? m.saved(formatTime(checkin.updatedAt)) : null,
              ]
                .filter((x) => x)
                .join(" · ")}
              {isToday && (
                <>
                  {" "}
                  <button
                    type="button"
                    className="ciText"
                    ref={editRef}
                    onClick={() => {
                      setJustSaved(false);
                      setEditing(true);
                    }}
                  >
                    {m.edit}
                  </button>
                </>
              )}
            </p>
          </div>
        )
      )}
      <p className="ui-sub ciStatus" role="status">
        {justSaved && !editing ? m.checkinSaved : ""}
      </p>
      {!(showForm && checkins < 2) && <Strip days={strip} isToday={isToday} checkins={checkins} />}
    </Section>
  );
}

function youVsGarmin(energy: number, last: YouVsGarminDay | undefined, m: Dict["day"]["morning"]): string {
  const score = last?.readinessScore ?? null;
  const you = m.you(energy);
  if (score === null) return m.noGarminCall(you);
  const agreement = last?.agreement ?? null;
  return agreement === null ? m.withScore(you, score) : m.withAgreement(you, score, m.agreement[agreement]);
}

function CheckinForm({
  initial,
  focusOnMount,
  onSaved,
  onCancel,
}: {
  initial: CheckIn | null;
  focusOnMount: boolean;
  onSaved: (c: CheckIn) => void;
  onCancel: (() => void) | null;
}) {
  const m = useT().day.morning;
  const [energy, setEnergy] = useState<number | null>(initial?.energy ?? null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [hint, setHint] = useState(false);
  const energyRef = useRef<HTMLDivElement>(null); // wraps the radios: focus goes to the first, so the group name is read
  const hintId = useId();
  const formRef = useRef<HTMLFormElement>(null);
  useLayoutEffect(() => {
    // Opened with Edit: the pressed button is gone, so start at the first answer.
    if (!focusOnMount) return;
    const form = formRef.current;
    (form?.querySelector<HTMLInputElement>('input[name="energy"]:checked') ??
      form?.querySelector<HTMLInputElement>('input[name="energy"]'))?.focus();
  }, [focusOnMount]);
  const editing = initial !== null;
  const complete = energy !== null;

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (saving) return;
    if (energy === null) {
      setHint(true);
      (energyRef.current?.querySelector<HTMLInputElement>("input[name=energy]:checked") ?? energyRef.current?.querySelector<HTMLInputElement>("input[name=energy]"))?.focus();
      return;
    }
    setSaving(true);
    setError(null);
    try {
      const saved = await putCheckin({ energy });
      onSaved(saved);
      setSaving(false);
    } catch (err) {
      setError(saveErrorText(err, m));
      setSaving(false);
    }
  }

  const buttonText = saving ? m.saving : error ? m.tryAgain : editing ? m.saveChanges : m.saveCheckin;

  return (
    <form className="ciForm" ref={formRef} onSubmit={submit} aria-busy={saving} noValidate>
      <div ref={energyRef} className="ciEnergy">
        <Segmented
          legend={m.legend}
          hideLegend
          name="energy"
          options={SCALE.map((n) => ({ value: String(n), label: String(n) }))}
          value={energy === null ? null : String(energy)}
          onChange={(v) => setEnergy(Number(v))}
        />
      </div>
      <div className="ciAnchors ui-sub" aria-hidden="true">
        <span>{m.drained}</span>
        <span>{m.fullOfEnergy}</span>
      </div>
      <div className="ciActions">
        <button
          type="submit"
          className="ui-btn ciSave"
          aria-disabled={!complete || saving}
          aria-describedby={hint && !complete ? hintId : undefined}
          onClick={(e) => {
            if (saving) e.preventDefault();
          }}
        >
          {buttonText}
        </button>
        {onCancel && (
          <button type="button" className="ui-btn2" onClick={onCancel}>
            {m.cancel}
          </button>
        )}
      </div>
      {hint && !complete && (
        <p className="ui-sub" id={hintId}>
          {m.pickFirst}
        </p>
      )}
      {error && (
        <p className="ciError" role="alert">
          {error}
        </p>
      )}
    </form>
  );
}

function Strip({ days, isToday, checkins }: { days: YouVsGarminDay[]; isToday: boolean; checkins: number }) {
  const { common, day } = useT();
  const m = day.morning;
  if (checkins < 2) {
    return <ProgressLine>{m.building(checkins, days.length)}</ProgressLine>;
  }
  const lastIndex = days.length - 1;
  return (
    <Disclosure summary={m.stripSummary}>
      <div className="ciStripWrap">
        <table className="ciStrip">
          <caption className="ciHidden">{m.stripCaption}</caption>
          <thead>
            <tr>
              <th scope="col" className="ciCorner">
                <span className="ciHidden">{m.series}</span>
              </th>
              {days.map((d, i) => {
                const showToday = i === lastIndex && isToday;
                const shown = i === 0 || i === lastIndex;
                return (
                  <th
                    key={d.date}
                    scope="col"
                    aria-current={showToday ? "date" : undefined}
                    className={shown ? "ciShown" : "ciHeadHidden"}
                  >
                    <span className="ciHeadLabel">
                      {showToday ? common.nav.today : formatDayShort(d.date)}
                      {showToday && <span className="ciHidden">{`, ${formatDayShort(d.date)}`}</span>}
                    </span>
                  </th>
                );
              })}
            </tr>
          </thead>
          <tbody>
            <StripRow label={m.you2} max={5} values={days.map((d) => d.energy)} gap={m.noCheckin} />
            <StripRow label={m.readinessRow} max={100} values={days.map((d) => d.readinessScore)} gap={m.noCall} />
          </tbody>
        </table>
        <p className="ui-sub">{m.gaps}</p>
      </div>
    </Disclosure>
  );
}

function StripRow({ label, max, values, gap }: { label: string; max: number; values: (number | null)[]; gap: string }) {
  return (
    <tr>
      <th scope="row">{label}</th>
      {values.map((v, i) => (
        <td key={i}>
          {v === null ? (
            <>
              <span className="ciBox" aria-hidden="true">
                <span className="ciTick" />
              </span>
              <span className="ciHidden">{gap}</span>
            </>
          ) : (
            <>
              <span className="ciBox" aria-hidden="true">
                <span className="ciBar" style={{ height: `${Math.max(4, Math.min(100, (v / max) * 100))}%` }} />
              </span>
              <span className="ciNum">{v}</span>
            </>
          )}
        </td>
      ))}
    </tr>
  );
}
