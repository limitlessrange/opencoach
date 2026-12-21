"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { useKeyedRead } from "@/components/useKeyedRead";
import { getBodySuggestions, type BodySuggestions } from "@/lib/api";
import { partLabel } from "@/lib/bodyParts";
import { spotHref } from "@/lib/coach";
import "./coach.css";

type Loaded = { ok: true; data: BodySuggestions };

/**
 * Kracht, "Voor je lichaam" above Oefeningen (ADR 0016 section 7): one row per open spot, the part on line 1 and
 * "mode · N oefeningen" on line 2 (a long Dutch part name never squeezes the mode), › to the spot page. It is extra: while loading, on a failed read and with no open spot it renders nothing, so
 * Kracht itself never depends on it.
 */
export function BodySection() {
  const { coach: t } = useT();
  const { outcome } = useKeyedRead<Loaded>("suggestions", () => getBodySuggestions().then((data) => ({ ok: true, data })));
  if (outcome === null || !outcome.ok || !Array.isArray(outcome.data.spots) || outcome.data.spots.length === 0) return null;
  return (
    <section className="ui-sec" aria-labelledby="wh-body-h">
      <div className="ui-sec-h">
        <h2 id="wh-body-h">{t.body.title}</h2>
        <span className="ui-sub">{t.body.sub}</span>
      </div>
      <ul className="wh-body" aria-label={t.body.label}>
        {outcome.data.spots.map((s) => (
          <li key={s.part}>
            <Link href={spotHref(s.part)}>
              <span>
                <b>{partLabel(s.part)}</b>
                <small>{[t.body.mode[s.mode] ?? "", s.exercises.length > 0 ? t.body.count(s.exercises.length) : ""].filter(Boolean).join(" · ")}</small>
              </span>
              <Chevron />
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
