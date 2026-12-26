"use client";

import { useId, useLayoutEffect, useRef, type FormEvent } from "react";
import { useMorning, type MorningControl } from "./useMorning";
import "./your-morning.css";
import { Disclosure } from "@/components/ui/Disclosure";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { Segmented } from "@/components/ui/Segmented";
import { nb } from "@/lib/food";
import { DASH, formatDayShort, formatTime } from "@/lib/format";
import type { DashboardDay, YouVsGarminDay } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { useT } from "@/components/i18n/LangProvider";

const SCALE = [1, 2, 3, 4, 5] as const;

/**
 * "Your morning" (ADR 0008 section 6, design direction level 4 sections 3-4). Its state (check-in, draft, save, edit) is `useMorning`'s:
 * Dagen passes its own control, which lives above the one- or two-column layout and is keyed by the day, so crossing 1100 px (a remount of
 * this block) loses nothing; alone, the block keeps its own (key it by date then).
 */
export function YourMorning({ day, isToday, control }: { day: DashboardDay; isToday: boolean; control?: MorningControl }) {
  const m = useT().day.morning;
  const own = useMorning(control ? null : day);
  const c = control ?? own;
  const { checkin, strip, editing, justSaved, takeFocusEdit } = c;
  const editRef = useRef<HTMLButtonElement>(null);

  useLayoutEffect(() => {
    if (!editing && takeFocusEdit()) editRef.current?.focus();
  });

  const checkins = strip.filter((d) => d.energy !== null).length;
  const showForm = isToday && (checkin === null || editing);
  if (!isToday && checkin === null && checkins < 2) return null;

  const last = strip[strip.length - 1];
  const sentence = checkin ? youVsGarmin(checkin.energy, last, m) : null;

  return (
    <Section title={m.title} className="ui-s4 yourMorning">
      {showForm ? (
        // Unanswered, the form is one 44 px row that opens (page budget, system.md section 5); editing opens it.
        <Disclosure summary={<><span>{m.question}</span>{checkin === null && <span className="ui-sub">{m.notAnswered}</span>}</>} defaultOpen={checkin !== null} className="ciOpen">
          <CheckinForm c={c} onCancel={checkin ? c.cancel : null} />
          {checkins < 2 && <Strip days={strip} isToday={isToday} checkins={checkins} />}
        </Disclosure>
      ) : (
        checkin && (
          <div className="ciResult">
            <p className="ciSentence">{sentence}</p>
            <p className="ui-sub">
              {nb(
                [m.energy(checkin.energy), isToday && formatTime(checkin.updatedAt) !== DASH ? m.saved(formatTime(checkin.updatedAt)) : null]
                  .filter((x) => x)
                  .join(" · "),
              )}
              {isToday && (
                <>
                  {" "}
                  <button
                    type="button"
                    className="ciText"
                    ref={editRef}
                    onClick={c.edit}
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

function CheckinForm({ c, onCancel }: { c: MorningControl; onCancel: (() => void) | null }) {
  const m = useT().day.morning;
  const { energy, saving, error, hint, checkin, takeFocusForm } = c;
  const energyRef = useRef<HTMLDivElement>(null); // wraps the radios: focus goes to the first, so the group name is read
  const hintId = useId();
  const formRef = useRef<HTMLFormElement>(null);
  useLayoutEffect(() => {
    // Opened with Edit: the pressed button is gone, so start at the first answer. (A remount from a width change is not an Edit.)
    if (!takeFocusForm()) return;
    const form = formRef.current;
    (form?.querySelector<HTMLInputElement>('input[name="energy"]:checked') ??
      form?.querySelector<HTMLInputElement>('input[name="energy"]'))?.focus();
  }, [takeFocusForm]);
  const editing = checkin !== null;
  const complete = energy !== null;

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (saving) return;
    if (energy === null) {
      c.setHint();
      (energyRef.current?.querySelector<HTMLInputElement>("input[name=energy]:checked") ?? energyRef.current?.querySelector<HTMLInputElement>("input[name=energy]"))?.focus();
      return;
    }
    await c.save(energy);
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
          onChange={(v) => c.setEnergy(Number(v))}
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
