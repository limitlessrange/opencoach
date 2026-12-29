"use client";

import Link from "next/link";
import { useState } from "react";
import { getStrength, type Strength, type StrengthExerciseSummary } from "@/lib/api";
import { loadError, plainError, UNREACHABLE } from "@/lib/errors";
import { shortDate } from "@/lib/status";
import { exerciseHref, exerciseLabel, formatKg, heavierAdvice, recentLine, recentSpoken, splitPinned, workoutsToEdit } from "@/lib/strength";
import { useT } from "@/components/i18n/LangProvider";
import { PageHeader } from "@/components/ui/PageHeader";
import { Chevron } from "@/components/ui/Chevron";
import { useKeyedRead } from "@/components/useKeyedRead";
import { BodySection } from "@/components/coach/BodySection";
import { AdviceList } from "./AdviceList";
import "./strength.css";

type Loaded = { ok: true; data: Strength };

function ExerciseRow({ e }: { e: StrengthExerciseSummary }) {
  const { strength: t } = useT();
  return (
    <li>
      <Link href={exerciseHref(e.exerciseKey)}>
        <span className="kr-row-name">
          <b>{exerciseLabel(t, e.category, e.exerciseName)}</b>
          <span className="kr-row-meta">
            <span>{t.list.sessions(e.sessions)}</span> · <span>{t.list.last(shortDate(e.lastDate))}</span>
            {e.trend !== "NOT_ENOUGH" && (
              <>
                {" · "}
                <span>{t.list.trend[e.trend]}</span>
              </>
            )}
          </span>
          {e.openAdvice && <b className="kr-open">{t.list.adviceOpen}</b>}
        </span>
        <span className="kr-row-top">
          {e.topKg === null ? (
            <span className="kr-bw">{t.list.bodyweight}</span>
          ) : (
            <span className="ui-n">
              {t.kg(formatKg(e.topKg))}
              <span className="ui-sr"> {t.list.topSpoken}</span>
            </span>
          )}
        </span>
        <Chevron />
      </Link>
    </li>
  );
}

/**
 * ADR 0015 K17 (B19): a pinned lift = name, "geschat max 92 kg", the best set of its last five sessions (oldest to newest,
 * each part one unbreakable run with its dot kept to the part before it), ›. The link is ONE spoken sentence.
 */
function PinnedRow({ e }: { e: StrengthExerciseSummary }) {
  const { strength: t } = useT();
  const name = exerciseLabel(t, e.category, e.exerciseName);
  const max = e.e1rmKg == null ? null : t.e1rm.value(formatKg(e.e1rmKg));
  const recent = recentLine(t, e.recent);
  const spoken = [[name, max].filter(Boolean).join(", ") + ".", recentSpoken(t, e.recent)].filter((p) => p !== "." && p !== "").join(" ");
  return (
    <li>
      <Link href={exerciseHref(e.exerciseKey)} aria-label={spoken}>
        <span className="kr-pin-text" aria-hidden="true">
          <b>{name}</b>
          {max && <span className="kr-pin-max">{max}</span>}
          {recent && <span className="kr-pin-recent">{recent}</span>}
        </span>
        <Chevron />
      </Link>
    </li>
  );
}

/** /workouts/strength: the answer as the deck, open advice (Gedaan / Negeren), then the exercises (ADR 0015 section 6). */
export function StrengthView() {
  const { strength: t } = useT();
  const back = { href: "/workouts", label: t.back };
  // Writes answer with the whole overview; `fresh` keeps the newest one on top of what the read delivered.
  const [fresh, setFresh] = useState<{ key: string; data: Strength } | null>(null);
  const { key, outcome, retry } = useKeyedRead<Loaded>("overview", () => getStrength().then((data) => ({ ok: true, data })));

  const header = <PageHeader title={t.pageTitle} deck={t.deck} back={back} />;
  // The so-what (v4 lede): with data the deck answers "can I go heavier, and what do I edit?" instead of describing the page.
  const answered = (s: Strength) =>
    heavierAdvice(s.advice).length > 0 ? (
      <>
        <b className="kr-lede-head">{t.ledeHead(heavierAdvice(s.advice).length)}</b>
        {t.ledeTail(workoutsToEdit(s.advice))}
      </>
    ) : s.advice.length > 0 ? (
      t.ledeHold
    ) : s.exercises.length > 0 ? (
      t.ledeNone
    ) : (
      t.deck
    );
  if (outcome === null) {
    return (
      <>
        {header}
        <main className="ui-main kr-main" data-state="loading" aria-busy="true">
          <p className="ui-sr" role="status">
            {t.loading}
          </p>
          <div className="ui-skel kr-skel-a" />
          <div className="ui-skel kr-skel-b" />
        </main>
      </>
    );
  }
  if (!outcome.ok) {
    const unreachable = plainError(outcome.error, t.loadError) === UNREACHABLE;
    return (
      <>
        {header}
        <main className="ui-main kr-main" data-state="error">
          <section className="ui-sec kr-status">
            <p className="answerError" role="alert">
              {loadError(outcome.error, t.loadError)}
            </p>
            <div className="kr-actions">
              <button type="button" className="ui-btn2" onClick={retry}>
                {t.retry}
              </button>
              {unreachable && (
                <Link className="ui-btn2" href="/settings">
                  {t.changeServer}
                </Link>
              )}
            </div>
          </section>
        </main>
      </>
    );
  }
  const data = fresh?.key === key ? fresh.data : outcome.data;
  if (data.advice.length === 0 && data.exercises.length === 0) {
    return (
      <>
        {header}
        <main className="ui-main kr-main" data-state="empty">
          <p className="kr-status">{t.empty}</p>
        </main>
      </>
    );
  }
  const { pinned, rest } = splitPinned(data.exercises);
  return (
    <>
      <PageHeader title={t.pageTitle} deck={answered(data)} back={back} />
      <main className="ui-main kr-main" data-state="ready">
        <section className="ui-sec" aria-labelledby="kr-advice-h">
          <div className="ui-sec-h">
            <h2 id="kr-advice-h">{t.advice.sectionTitle}</h2>
          </div>
          <AdviceList advice={data.advice} decided={data.decided} onSaved={(d) => setFresh({ key, data: d })} />
        </section>
        {pinned.length > 0 && (
          <section className="ui-sec" aria-labelledby="kr-pin-h">
            <div className="ui-sec-h">
              <h2 id="kr-pin-h">{t.pinned.title}</h2>
            </div>
            <ul className="kr-list kr-pins" aria-label={t.pinned.title}>
              {pinned.map((e) => (
                <PinnedRow key={e.exerciseKey} e={e} />
              ))}
            </ul>
          </section>
        )}
        <BodySection />
        {rest.length > 0 && (
          <section className="ui-sec" aria-labelledby="kr-ex-h">
            <div className="ui-sec-h">
              <h2 id="kr-ex-h">{t.list.title}</h2>
            </div>
            <ul className="kr-list" aria-label={t.list.label}>
              {rest.map((e) => (
                <ExerciseRow key={e.exerciseKey} e={e} />
              ))}
            </ul>
          </section>
        )}
      </main>
    </>
  );
}
