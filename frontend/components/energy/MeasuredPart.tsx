import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import type { EnergyMeasured } from "@/lib/api";
import { joinList } from "@/lib/consent";
import type { Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import "./day.css";

/** The squares of the count: always 30, the first `days` filled (ADR 0034 section 21.8). */
const SQUARES = 30;

/**
 * "Je horloge en wat jij invulde" (ADR 0034 section 21.8, #353): what the watch measured against the scores of Lichaam, Gevoel and Hoofd.
 * Four states drawn, one table (zero, count, no link, links; "not there" is `measured` null and the caller draws nothing). Nothing here can be tapped.
 */
export function MeasuredPart({ measured: m }: { measured: EnergyMeasured }) {
  const { energy, batteries, onboarding } = useT();
  const e = energy.words as Words;
  const b = batteries.words as Words;
  const and = (onboarding.words as Words)["list.and"];
  const stress = m.excluded.includes("STRESS");
  const names = joinList(m.unclear.map((v) => e[`energy.measured.name.${v}`]), and);
  const none = names !== "" ? <p className="en-p">{fill(e["energy.measured.none"], { names })}</p> : null;
  const excluded = stress ? <p className="en-p2">{e["energy.measured.excluded"]}</p> : null;
  const intro = <p className="en-p">{e[stress ? "energy.measured.intro.noStress" : "energy.measured.intro"]}</p>;

  let body: ReactNode;
  if (m.days <= 0) {
    body = (
      <>
        {intro}
        <p className="en-p2">{e["energy.measured.zero"]}</p>
      </>
    );
  } else if (m.days < m.neededDays) {
    const days = Math.min(SQUARES, m.days);
    body = (
      <>
        {intro}
        <div className="ms-learn">
          <p className="ms-row" aria-hidden="true">
            <span>{e["energy.measured.days"]}</span>
            <b>{fill(e["energy.measured.days.count"], { n: m.days })}</b>
          </p>
          <span className="ms-strip" aria-hidden="true">
            {Array.from({ length: SQUARES }, (_, k) => (
              <i key={k} data-on={k < days ? "" : undefined} />
            ))}
          </span>
          <span className="ed-sr">{fill(e["energy.measured.days.spoken"], { n: m.days })}</span>
        </div>
        <p className="en-p2">{e["energy.measured.wait"]}</p>
      </>
    );
  } else if (m.cards.length === 0) {
    body = (
      <>
        {none}
        {/* directly under `none`: its "Dat" must not read as if it is about the medicine */}
        <p className="en-p2">{e["energy.measured.none.long"]}</p>
        {excluded}
      </>
    );
  } else {
    body = (
      <>
        <ul className="ed-finds">
          {m.cards.map((c) => {
            const label = e[`energy.measured.label.${c.value}`];
            const say = fill(e[`energy.measured.${c.value}.${c.direction}`], { part: b[`battery.name.${c.part}`] });
            const count = fill(e[`energy.measured.count.${c.value}`], { low: c.lowDays, high: c.highDays });
            return (
              <li key={c.value} className="ed-find">
                <span className="ed-lab" aria-hidden="true">
                  {label}
                </span>
                <p aria-hidden="true">{say}</p>
                <span className="ed-n" aria-hidden="true">
                  {count}
                </span>
                <span className="ed-sr">{`${label}. ${say} ${count}`}</span>
              </li>
            );
          })}
        </ul>
        <div className="ms-under">
          {none}
          {excluded}
          <p className="en-p2">{e["energy.measured.usual"]}</p>
        </div>
      </>
    );
  }
  return (
    <section className="ed-sec ms-part" aria-labelledby="ms-h">
      <h2 id="ms-h" className="ed-h2">
        {e["energy.measured.title"]}
      </h2>
      {body}
    </section>
  );
}
