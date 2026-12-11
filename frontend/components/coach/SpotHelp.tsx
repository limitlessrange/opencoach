"use client";

import Link from "next/link";
import { useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { useKeyedRead } from "@/components/useKeyedRead";
import { getPartSuggestions, type PartSuggestions, type SuggestedExercise } from "@/lib/api";
import { exercisePageHref, roleWord } from "@/lib/coach";
import { loadError } from "@/lib/errors";
import { formatKg, keyLabel, STRENGTH_HREF } from "@/lib/strength";
import { DoneToggle } from "./DoneToggle";
import { useExerciseDone, type DoneMark } from "./useExerciseDone";
import "./coach.css";

type Loaded = { ok: true; data: PartSuggestions };

/**
 * One exercise per row. Line 1 is the link (photo, English name, role word, ›); Gedaan sits on line 2 under the name,
 * so a button never sits next to a › (D7) and the row reads the same on a phone and at 1440.
 */
function Rows({
  label,
  part,
  exercises,
  marks,
  onSet,
  onRetry,
}: {
  label: string;
  part: string;
  exercises: SuggestedExercise[];
  marks: Record<string, DoneMark>;
  onSet: (id: string, want: boolean) => void;
  onRetry: (id: string) => void;
}) {
  const { coach: t } = useT();
  return (
    <ul className="wh-rows" aria-label={label}>
      {exercises.map((e) => (
        <li key={e.id}>
          <Link className="wh-link" href={exercisePageHref(e.id, part)}>
            {/* The name sits next to the picture, so the picture itself is decorative here. */}
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img className="wh-thumb" src={e.photo} width={72} height={48} loading="lazy" alt="" />
            <span className="wh-name">
              <b>{e.name}</b>
              <span>{roleWord(t, e.role)}</span>
            </span>
            <Chevron />
          </Link>
          <div className="wh-act">
            <DoneToggle name={e.name} mark={marks[e.id]} server={e.doneToday} onSet={(want) => onSet(e.id, want)} onRetry={() => onRetry(e.id)} />
          </div>
        </li>
      ))}
    </ul>
  );
}

/**
 * ADR 0016 section 7, the spot page's "Wat helpt": mode line, physio line (when `physio`), rows (STRETCH / MOBILITY),
 * "Sterker maken" (STRENGTH, recurring parts only), then ONE row to Kracht naming every held weight (also in REST, P6).
 * REST shows the two lines and no rows. Gedaan per row is a toggle, a tap = saved (D2/D3). A part with nothing open shows nothing; a failed read shows one
 * line with a retry (the rest of the spot page does not depend on it).
 */
export function SpotHelp({ part }: { part: string }) {
  const { coach: t, strength } = useT();
  const [fresh, setFresh] = useState<{ key: string; data: PartSuggestions } | null>(null);
  const { key, outcome, retry } = useKeyedRead<Loaded>(part, () => getPartSuggestions(part).then((data) => ({ ok: true, data })));
  const { marks, set, retry: retryDone } = useExerciseDone(part, (data) => setFresh({ key, data }));

  const head = (
    <div className="v3-sechead">
      <h2 id="wh-spot-h">{t.spot.title}</h2>
      <span>{t.spot.sub}</span>
    </div>
  );
  if (outcome === null) {
    return (
      <section aria-labelledby="wh-spot-h" data-state="loading" aria-busy="true">
        {head}
        <p className="ui-sr" role="status">
          {t.spot.loading}
        </p>
        <div className="ui-skel wh-skel" />
      </section>
    );
  }
  if (!outcome.ok) {
    return (
      <section aria-labelledby="wh-spot-h" data-state="error">
        {head}
        <div className="v3-panel v3-card wh-panel">
          <p className="v3-sub2" role="alert">
            {loadError(outcome.error, t.spot.loadError)}
          </p>
          <button type="button" className="v4-textbtn" onClick={retry}>
            {t.spot.retry}
          </button>
        </div>
      </section>
    );
  }
  const data = fresh?.key === key ? fresh.data : outcome.data;
  const spot = data.spot;
  if (!data.open || !spot) return null;
  const care = spot.exercises.filter((e) => e.role !== "STRENGTH");
  const stronger = spot.exercises.filter((e) => e.role === "STRENGTH");
  const failed = Object.values(marks).some((m) => m.failed);
  const rows = (label: string, list: SuggestedExercise[]) => (
    <Rows label={label} part={part} exercises={list} marks={marks} onSet={(id, want) => void set(id, want)} onRetry={retryDone} />
  );
  return (
    <section aria-labelledby="wh-spot-h" data-state="ready" data-mode={spot.mode}>
      {head}
      <p className="ui-sr" role="status">
        {failed ? t.row.notSavedSpoken : ""}
      </p>
      <div className="wh-lede">
        <p className="wh-mode">{t.spot.mode[spot.mode] ?? ""}</p>
        {spot.physio && <p className="wh-physio">{t.spot.physio}</p>}
      </div>
      {spot.mode !== "REST" && care.length > 0 && rows(t.spot.listLabel, care)}
      {spot.mode !== "REST" && stronger.length > 0 && (
        <>
          <h3 className="wh-sub">{t.spot.strongerTitle}</h3>
          {rows(t.spot.strongerLabel, stronger)}
        </>
      )}
      {data.held.length > 0 && (
        <Link className="wh-door" href={STRENGTH_HREF}>
          <span>
            <b>{t.spot.heldHead}</b>
            <small>{data.held.map((h) => t.spot.heldItem(keyLabel(strength, h.exerciseKey), formatKg(h.stayKg))).join(" · ")}</small>
          </span>
          <Chevron />
        </Link>
      )}
    </section>
  );
}
