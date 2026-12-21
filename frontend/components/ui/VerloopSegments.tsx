"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { GlobalActions } from "./GlobalActions";

export type VerloopSegment = "overview" | "workouts" | "journal";

const HREF: Record<VerloopSegment, string> = { overview: "/verloop", workouts: "/workouts", journal: "/journal" };

/**
 * ADR 0028 section 2 (the app's Verloop, ADR 0024 4.4): Overzicht · Trainingen · Dagboek at the top of the three
 * Verloop pages (and Lichaam, which lives in Dagboek). Links, not client state: the URLs stay, the current one carries
 * `aria-current`. Pages pushed from a segment (a workout, a day) are not segments and do not render this.
 *
 * Design review 2026-11-30: the bar is the page's header and sits in the same place on every segment (a switch never
 * jumps), with the shared global actions (`+` · Instellingen, ADR 0028 item 7) beside it. The control already names the page, so a segment page
 * shows no large title that repeats it: `title` becomes the page's h1 for assistive tech only. It is the ONE
 * segmented control on the page; anything below it (Dagboek | Lichaam, the day) uses a quieter form.
 */
export function VerloopSegments({ current, title }: { current: VerloopSegment; title?: string }) {
  const { common } = useT();
  const label: Record<VerloopSegment, string> = { overview: common.nav.overview, workouts: common.nav.workouts, journal: common.nav.journal };
  return (
    <header className="vs-bar">
      {title && <h1 className="ui-sr">{title}</h1>}
      <div className="ui-switch ui-switch-wide vs-segments" role="group" aria-label={common.nav.days}>
        {(Object.keys(HREF) as VerloopSegment[]).map((s) => (
          <Link key={s} href={HREF[s]} aria-current={s === current ? "page" : undefined}>
            {label[s]}
          </Link>
        ))}
      </div>
      <GlobalActions />
    </header>
  );
}
