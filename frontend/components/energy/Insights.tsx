"use client";

import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import type { EnergyMomentEffect, EnergyOutlook } from "@/lib/api";
import { effectLines, type Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { Sheet } from "./EnergySheet";
import "./day.css";

/** "Vanochtend: minder dan je gewoon hebt." with the lead word in 640 (the word's own text, split at its first colon). */
function Lead({ text }: { text: string }) {
  const i = text.indexOf(":");
  if (i < 0) return <>{text}</>;
  return (
    <>
      <b>{text.slice(0, i + 1)}</b>
      {text.slice(i + 1)}
    </>
  );
}

/**
 * The sentence that looks ahead (ADR 0034 section 22): "rond 16:30" or "binnen een uur" never breaks over two lines (`la-time`).
 * Ordinary text: not a live region, no label.
 */
export function AheadSentence({ at }: { at: string | null }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const text = at === null ? e["energy.ahead.soon"] : fill(e["energy.ahead.at"], { time: at });
  // the phrase that holds the time, in both languages of the words (the sentence itself stays one word-table row)
  const m = /(?:rond|around) \d{2}:\d{2}|binnen een uur|within an hour/.exec(text);
  return (
    <p className="en-p la-ahead">
      {m ? (
        <>
          {text.slice(0, m.index)}
          <span className="la-time">{m[0]}</span>
          {text.slice(m.index + m[0].length)}
        </>
      ) : (
        text
      )}
    </p>
  );
}

/**
 * The outlook line in block 1 (design 9.1): READY is a 56 px row that opens the detail; WAITING and LEARNING are the same row in
 * ink2, no chevron, not a button. No number, no ring, no colour: the words carry it.
 */
export function OutlookLine({ outlook, onOpen }: { outlook: EnergyOutlook; onOpen: () => void }) {
  const { energy } = useT();
  const e = energy.words as Words;
  if (outlook.state === "READY" && outlook.level) {
    return (
      <button type="button" className="ed-outlook" aria-haspopup="dialog" onClick={onOpen}>
        <span>
          <Lead text={e[`energy.outlook.${outlook.level}`]} />
        </span>
        <Chevron />
      </button>
    );
  }
  if (outlook.state === "LEARNING") return <p className="ed-outlook ed-quiet">{fill(e["energy.outlook.learning"], { n: outlook.learningDays ?? 0 })}</p>;
  if (outlook.state === "WAITING") return <p className="ed-outlook ed-quiet">{e["energy.outlook.waiting"]}</p>;
  return null;
}

/** The outlook detail (design 9.1): the level sentence, the four signals in words, the medication note, the days like today, the basis. */
export function OutlookSheet({ outlook, ahead = false, onClose }: { outlook: EnergyOutlook; ahead?: boolean; onClose: () => void }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const like = outlook.likeToday;
  return (
    <Sheet
      title={e["energy.outlook.title"]}
      labelId="ed-outlook-title"
      onEscape={onClose}
      bar={
        <button type="button" className="en-textbtn" onClick={onClose}>
          {e["energy.close"]}
        </button>
      }
    >
      {outlook.state === "READY" && outlook.level && (
        <p className="en-p ed-strong">
          <Lead text={e[`energy.outlook.${outlook.level}`]} />
        </p>
      )}
      <div className="ed-sigs">
        {outlook.signals.map((s) => (
          <div key={s.key} className={`ed-sig${s.excluded ? " ed-ex" : ""}`} data-signal={s.key}>
            <span>{e[`energy.outlook.sig.${s.key}`]}</span>
            <b>{e[s.excluded ? "energy.outlook.cmp.excluded" : s.cmp ? `energy.outlook.cmp.${s.cmp}` : "energy.outlook.cmp.none"]}</b>
          </div>
        ))}
      </div>
      {outlook.signals.some((s) => s.excluded) && <p className="ed-note">{e["energy.outlook.excluded"]}</p>}
      {!ahead && <p className="en-p">{like ? fill(e["energy.outlook.likeToday"], { level: like.lowestMedian, time: like.lowestAtMedian }) : e["energy.outlook.likeToday.none"]}</p>}
      <p className="en-p2">{e["energy.outlook.basis"]}</p>
    </Sheet>
  );
}

/**
 * A moment's effect on the curve (design 9.2), at the top of its sheet: two numbers in a sentence, or the too-few-readings line.
 * `effect` undefined (a moment whose effect is not known: just logged, just saved) draws nothing.
 */
export function EffectSection({ effect }: { effect: EnergyMomentEffect | null | undefined }) {
  const { energy } = useT();
  const e = energy.words as Words;
  if (effect === undefined) return null;
  const lines = effect ? effectLines(e, effect) : null;
  return (
    <section className="ed-fx" aria-labelledby="ed-fx-h">
      <h2 id="ed-fx-h" className="ed-h2">
        {e["energy.effect.title"]}
      </h2>
      {lines ? (
        <>
          <p className="en-p">{lines.moment}</p>
          {lines.extra && <p className="en-p ed-strong">{lines.extra}</p>}
        </>
      ) : (
        <p className="en-p">{e["energy.effect.none"]}</p>
      )}
    </section>
  );
}
