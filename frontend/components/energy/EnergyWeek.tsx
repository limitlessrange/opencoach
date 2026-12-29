"use client";

import { Fragment, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore, type CSSProperties } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageHeader } from "@/components/ui/PageHeader";
import { Disclosure } from "@/components/ui/Disclosure";
import type { BatteryPart, EnergyWeek, EnergyWeekDay, EnergyWeekSeries } from "@/lib/api";
import { categoryName, durationText, hhmm, type Words } from "@/lib/energy";
import {
  capital,
  dayHasOwn,
  dayHeading,
  dayIndex,
  dayMonthShort,
  daySentence,
  dayNumberOf,
  glueDay,
  glueKey,
  glueLimit,
  joinAnd,
  paperLines,
  paperPeriod,
  periodText,
  pictureAlt,
  placeOf,
  pushApart,
  TWELVE_DAYS,
  twelveFacts,
  weekFacts,
  weekPath,
  weekRuns,
  weekdayLongOf,
  weekdayShortOf,
  type NumBox,
  type TwelveFacts,
  type WeekFacts,
} from "@/lib/energyWeek";
import { readEnv } from "@/lib/notify";
import { fill } from "@/lib/planWords";
import { ConsentAgainSheet } from "./ConsentAgainSheet";
import { EnergyIcon } from "./EnergyIcons";
import { PRINT_CSS } from "./weekPrint";
import { PERIOD_ID, useEnergyWeek, useOnVisible, type StepKind } from "./useEnergyWeek";
import "./day.css";
import "./week.css";

type OkWeek = Extract<EnergyWeek, { state: "OK" }>;
const PARTS: readonly BatteryPart[] = ["BODY", "FEELING", "MIND"];
const none = () => () => undefined;

/** `/energie/terugkijken`: the last seven days as one chart and the last twelve weeks as small pictures (ADR 0034 section 23, design 2026-12-28-energy-week). A page to read: nothing on it is saved. */
export function EnergyWeekView() {
  const { energy } = useT();
  const e = energy.words as Words;
  const wk = useEnergyWeek((w) => periodText(e, w.from, w.to));
  const { data, status, loadFirst, returned, settle } = wk;
  const [agree, setAgree] = useState(false);
  useEffect(() => {
    loadFirst("open");
  }, [loadFirst]);
  useOnVisible(returned);
  // the focus and the live region follow an answer that has been drawn (design 9)
  useEffect(() => {
    settle();
  }, [data, status, settle]);

  return (
    <>
      <PageHeader title={e["energy.week.title"]} back={{ href: "/energie", label: e["energy.title"] }} backClass="ed-back" />
      {status === "ok" && data ? (
        data.state === "OK" ? (
          <Body week={data} wk={wk} />
        ) : (
          <main className="ui-main ed-narrow" data-state="consent-missing">
            <section className="ed-now">
              <p className="en-p">{e["energy.consentMissing"]}</p>
              <button type="button" className="en-primary" aria-haspopup="dialog" onClick={() => setAgree(true)}>
                {e["energy.consentMissing.read"]}
              </button>
              <p className="en-p2">{e["energy.consentMissing.kept"]}</p>
            </section>
            {agree && (
              <ConsentAgainSheet
                onAgreed={() => {
                  setAgree(false);
                  loadFirst("consent");
                }}
                onClose={() => setAgree(false)}
              />
            )}
          </main>
        )
      ) : status === "error" ? (
        <main className="ui-main ed-narrow" data-state="error">
          <div className="ed-error-box">
            <p className="en-p" role="alert" key={wk.errorId}>
              {e["energy.error"]}
            </p>
            <button
              type="button"
              className="en-secondary"
              data-step="retry"
              aria-disabled={wk.pending === "first" ? true : undefined}
              onClick={() => loadFirst("retry")}
            >
              {e["energy.retry"]}
            </button>
          </div>
        </main>
      ) : status === "old" ? (
        <main className="ui-main ed-narrow" data-state="old">
          <div className="ed-error-box">
            <p className="en-p" role="alert">
              {e["energy.week.old"]}
            </p>
          </div>
        </main>
      ) : (
        <main className="ui-main ed-main ew-main" aria-busy="true" data-state="loading">
          <div className="ed-skel" style={{ height: 88 }} />
          <div className="ed-skel" style={{ height: 560 }} />
          <div className="ed-skel" style={{ height: 520 }} />
        </main>
      )}
    </>
  );
}

function Body({ week, wk }: { week: OkWeek; wk: ReturnType<typeof useEnergyWeek> }) {
  const { energy, onboarding, batteries } = useT();
  const e = energy.words as Words;
  const b = batteries.words as Words;
  const and = onboarding.words["list.and"];
  const facts = useMemo(() => weekFacts(week.days), [week]);
  const twelve = useMemo(() => twelveFacts(week.weeks), [week]);
  // the app opened from the home screen has no print (design 4); the server has no navigator, so the first render says no
  const canPrint = useSyncExternalStore(none, () => !readEnv().standalone, () => false);
  const nothingAtAll = facts.nothing && !twelve.any;
  const lines = paperLines(e, facts, twelve);

  // paper has one size: "Grote letters" steps aside while the browser makes the sheet
  // (a layout effect: the listeners stand as soon as the page is drawn)
  useLayoutEffect(() => {
    const root = document.documentElement;
    let saved: string | null = null;
    const before = () => {
      // a second "beforeprint" with no "afterprint" between them finds the attribute already gone: keep what was saved
      const was = root.getAttribute("data-display");
      if (was !== null) saved = was;
      root.removeAttribute("data-display");
    };
    const after = () => {
      if (saved !== null) root.setAttribute("data-display", saved);
      saved = null;
    };
    window.addEventListener("beforeprint", before);
    window.addEventListener("afterprint", after);
    return () => {
      window.removeEventListener("beforeprint", before);
      window.removeEventListener("afterprint", after);
      after();
    };
  }, []);

  const explain = [
    [facts.worn, "energy.week.explain.energy"],
    [facts.lowest, "energy.week.explain.lowest"],
    [facts.part, "energy.week.explain.part"],
    [facts.worn, "energy.week.explain.limit"],
    [facts.scores, "energy.week.explain.scores"],
    [facts.over, "energy.week.explain.over"],
  ].filter(([on]) => on) as [boolean, string][];

  return (
    <main className="ui-main ed-main ew-main" data-state="OK">
      <style media="print">{PRINT_CSS}</style>
      <section className="ew-paper ew-only-paper">
        <div className="ew-paper-title">
          {e["energy.title"]} <span>{paperPeriod(e, week.from, week.to)}</span>
        </div>
        {lines.first && <p>{lines.first}</p>}
        {lines.second && <p>{lines.second}</p>}
      </section>
      <Period week={week} wk={wk} e={e} />
      <section className="ed-panel ew-part ew-days">
        <h2 className="ed-h2">{e["energy.week.days"]}</h2>
        {facts.nothing ? (
          <p className="en-p">{e["energy.week.nothing"]}</p>
        ) : (
          <>
            {facts.worn && <WeekChart week={week} facts={facts} e={e} and={and} />}
            {facts.own && <Filled week={week} facts={facts} e={e} b={b} />}
          </>
        )}
        {explain.length > 0 && (
          <Disclosure tone="explain" className="ed-explain" summary={e["energy.explain"]}>
            {explain.map(([, key]) => (
              <p key={key}>{e[key]}</p>
            ))}
          </Disclosure>
        )}
      </section>
      {twelve.any && week.weeks && <Twelve weeks={week.weeks} twelve={twelve} e={e} b={b} and={and} />}
      {canPrint && !nothingAtAll && (
        <div className="ew-print">
          <button type="button" className="en-secondary" onClick={() => window.print()}>
            {e["energy.week.print"]}
          </button>
          <p className="en-p2">{e["energy.week.print.note"]}</p>
        </div>
      )}
    </main>
  );
}

// ---------------------------------------------------------------- the period and the steps

function Period({ week, wk, e }: { week: OkWeek; wk: ReturnType<typeof useEnergyWeek>; e: Words }) {
  const press = (kind: StepKind) => wk.step(kind);
  const pending = wk.pending;
  const stepButton = (kind: "earlier" | "later") => (
    <button
      type="button"
      className={kind === "later" ? "ed-link ew-later" : "ed-link"}
      data-step={kind}
      aria-disabled={pending === kind ? true : undefined}
      onClick={() => press(kind)}
    >
      {kind === "earlier" && <EnergyIcon name="chevL" className="ed-ico" />}
      {e[`energy.week.${kind}`]}
      {kind === "later" && <EnergyIcon name="chevR" className="ed-ico" />}
    </button>
  );
  return (
    <div className="ew-period">
      <h2 className="ed-h2" id={PERIOD_ID} tabIndex={-1}>
        {periodText(e, week.from, week.to)}
      </h2>
      {(week.earlier !== null || week.later !== null) && (
        <div className="ew-steps">
          {week.earlier !== null && stepButton("earlier")}
          {week.later !== null && stepButton("later")}
        </div>
      )}
      {wk.stepFailed && (
        <div className="ew-fail">
          <p className="en-p" role="alert" key={wk.failId}>
            {e["energy.error"]}
          </p>
          <button type="button" className="en-textbtn" data-step="retry" aria-disabled={pending === "retry" ? true : undefined} onClick={() => press("retry")}>
            {e["energy.retry"]}
          </button>
        </div>
      )}
      <p className="ew-sr" role="status" aria-live="polite">
        {wk.said}
      </p>
    </div>
  );
}

// ---------------------------------------------------------------- the seven days: one chart

const dayNames = (date: string) => (
  <b>
    {weekdayShortOf(date)}
    <span> {dayNumberOf(date)}</span>
  </b>
);

function WeekChart({ week, facts, e, and }: { week: OkWeek; facts: WeekFacts; e: Words; and: string }) {
  const days = week.days;
  const runs = useMemo(() => weekRuns(days), [days]);
  const plot = useRef<HTMLDivElement>(null);
  const [fit, setFit] = useState<{ dx: Record<number, number>; hideZero: boolean }>({ dx: {}, hideZero: false });

  // numbers that would touch move apart sideways, none leaves the chart, and the 0 of the scale gives way to a number that stands on it (design 6b)
  useLayoutEffect(() => {
    const el = plot.current;
    if (!el) return;
    const measure = () => {
      const nums = [...el.querySelectorAll<HTMLElement>(".ew-num")];
      const boxes: NumBox[] = nums.map((n) => ({ l: n.offsetLeft - n.offsetWidth / 2, w: n.offsetWidth, t: n.offsetTop, b: n.offsetTop + n.offsetHeight }));
      const shifts = pushApart(boxes, el.clientWidth);
      const dx: Record<number, number> = {};
      nums.forEach((n, i) => {
        if (Math.abs(shifts[i]) > 0.01) dx[Number(n.dataset.n)] = Math.round(shifts[i] * 100) / 100;
      });
      const zero = el.querySelector<HTMLElement>("[data-foot]");
      const hideZero =
        !!zero &&
        boxes.some((n, i) => n.l + shifts[i] < zero.offsetLeft + zero.offsetWidth && zero.offsetLeft < n.l + shifts[i] + n.w && n.b > zero.offsetTop && n.t < zero.offsetTop + zero.offsetHeight);
      setFit((was) => (JSON.stringify(was.dx) === JSON.stringify(dx) && was.hideZero === hideZero ? was : { dx, hideZero }));
    };
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const watch = new ResizeObserver(measure);
    watch.observe(el);
    return () => watch.disconnect();
  }, [days]);

  const noneNames = days.filter((d) => d.measured === "NONE").map((d) => weekdayLongOf(d.date));
  const partNames = days.filter((d) => d.measured === "PART").map((d) => weekdayLongOf(d.date));
  const at = (d: EnergyWeekDay, k: number) => ((k + placeOf(d.lowest?.at ?? d.start, d.start, d.end)) / 7) * 100;
  const place = (d: EnergyWeekDay, k: number): CSSProperties => ({ left: `${at(d, k)}%`, top: `${100 - (d.lowest?.level ?? 0)}%` });
  const shift = (k: number): CSSProperties["transform"] => (fit.dx[k] ? `translateX(calc(-50% + ${fit.dx[k]}px))` : undefined);

  return (
    <>
      <h3 className="ew-src">{e["energy.week.measured"]}</h3>
      <p className="ew-key">
        {facts.lowest && (
          <span data-k="dot">
            <svg viewBox="0 0 34 14" aria-hidden="true">
              <circle cx="17" cy="7" r="5.5" fill="var(--bb)" />
            </svg>
            <span>{glueKey(e["energy.week.key"])}</span>
          </span>
        )}
        <span>
          <svg viewBox="0 0 34 14" aria-hidden="true">
            <path d="M2 7H32" stroke="var(--ink2)" strokeWidth="1.5" strokeDasharray="6 5" />
          </svg>
          <span>{glueLimit(fill(e["energy.week.limit"], { n: week.threshold }))}</span>
        </span>
      </p>
      <figure className="ew-chart" aria-hidden="true">
        <div className="ew-week" ref={plot}>
          <i className="ew-scale" data-top>
            100
          </i>
          <i className="ew-scale" data-foot style={fit.hideZero ? { visibility: "hidden" } : undefined}>
            0
          </i>
          <svg viewBox="0 0 700 100" preserveAspectRatio="none">
            <path className="ew-rule" d={`M0,0H700${[1, 2, 3, 4, 5, 6].map((k) => `M${k * 100},0V100`).join("")}`} />
            <path className="ew-base" d="M0,100H700" />
            <path className="ew-lim" d={`M0,${100 - week.threshold}H700`} />
          </svg>
          {days.map((d, k) =>
            d.lowest ? <b key={d.date} className="ew-plate" data-n={k} data-v={d.lowest.level} style={{ ...place(d, k), transform: shift(k), "--lv": d.lowest.level } as CSSProperties} /> : null,
          )}
          <svg viewBox="0 0 700 100" preserveAspectRatio="none">
            {runs.map((r, i) => (
              <path key={i} className="ew-line" d={weekPath(r)} />
            ))}
          </svg>
          {days.map((d, k) =>
            d.lowest ? (
              <span key={d.date}>
                <span className="ew-dot" style={place(d, k)} />
                <b className="ew-num" data-n={k} style={{ ...place(d, k), transform: shift(k) }}>
                  {d.lowest.level}
                </b>
              </span>
            ) : null,
          )}
        </div>
        <div className="ew-names">
          {days.map((d) => (
            <span key={d.date}>
              {dayNames(d.date)}
              <small>
                {d.lowest ? (
                  hhmm(d.lowest.at)
                ) : d.measured === "PART" ? (
                  <span className="ew-word">{e["energy.week.part"]}</span>
                ) : d.measured === "NONE" && !facts.noneQuiet ? (
                  <span className="ew-word">{e["energy.week.none"]}</span>
                ) : null}
              </small>
            </span>
          ))}
        </div>
      </figure>
      <ol className="ew-said">
        {days.map((d) => (
          <li key={d.date}>{glueDay(daySentence(e, d, capital(weekdayLongOf(d.date)), d.lowest ? hhmm(d.lowest.at) : null))}</li>
        ))}
      </ol>
      {facts.noneListed && (
        <p className="ew-gap" aria-hidden="true">
          {fill(e["energy.week.none.list"], { days: joinAnd(noneNames, and) })}
        </p>
      )}
      {partNames.length > 0 && (
        <p className="ew-gap" aria-hidden="true">
          {fill(e["energy.week.part.list"], { days: joinAnd(partNames, and) })}
        </p>
      )}
    </>
  );
}

// ---------------------------------------------------------------- what was filled in

function Filled({ week, facts, e, b }: { week: OkWeek; facts: WeekFacts; e: Words; b: Words }) {
  const filled = week.days.map((d, k) => [d, k] as const).filter(([d]) => dayHasOwn(d));
  return (
    <div className="ew-filled" data-alone={facts.worn ? undefined : ""}>
      <h3 className="ew-src">{e["energy.week.own"]}</h3>
      {!facts.worn && (
        <div className="ew-names ew-heads" aria-hidden="true">
          {week.days.map((d) => (
            <Fragment key={d.date}>{dayNames(d.date)}</Fragment>
          ))}
        </div>
      )}
      <div className="ew-list">
        {[1, 2, 3, 4, 5].map((r) => (
          <i key={r} style={{ gridRow: r }} />
        ))}
        <div className="ew-labs" aria-hidden="true">
          {[e["energy.week.did"], ...PARTS.map((p) => b[`battery.name.${p}`]), e["energy.week.over"]].map((t, i) => (
            <span key={i}>{t}</span>
          ))}
        </div>
        {filled.map(([d, k]) => (
          <div key={d.date} className="ew-day" style={{ "--d": k } as CSSProperties}>
            <h4>{dayHeading(d.date)}</h4>
            {d.moments.length > 0 && (
              <ul className="ew-did">
                {d.moments.map((m, i) => (
                  <li key={i}>
                    <span className="ew-t">{hhmm(m.at)}</span>
                    <EnergyIcon name={m.category ?? week.ownCategories.find((c) => c.id === m.ownCategory)?.icon ?? "STAR"} />
                    <span className="ew-nm">
                      <span>{categoryName(e, m, week.ownCategories)}</span>
                      {m.minutes !== null && <small>{durationText(e, m.minutes)}</small>}
                    </span>
                  </li>
                ))}
              </ul>
            )}
            {d.scores && (
              <p className="ew-scores">
                {PARTS.map((p, j) =>
                  d.scores?.[p] == null ? (
                    <span key={p} />
                  ) : (
                    <span key={p} style={{ "--r": j + 2 } as CSSProperties}>
                      <i className="ew-lb">{b[`battery.name.${p}`]}</i> <b>{d.scores[p]}</b>
                    </span>
                  ),
                )}
              </p>
            )}
            {d.overLimit !== null && (
              <p className="ew-over">
                <span className="ew-lb">{e["energy.week.over"]}: </span>
                {d.overLimit ? e["energy.week.yes"] : e["energy.week.no"]}
              </p>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- the twelve weeks

function Twelve({ weeks, twelve, e, b, and }: { weeks: NonNullable<OkWeek["weeks"]>; twelve: TwelveFacts; e: Words; b: Words; and: string }) {
  const name = (s: EnergyWeekSeries) => (s.key === "LOWEST" ? e["energy.measured.label.LOWEST"] : b[`battery.name.${s.key}`]);
  const few = twelve.few.map((s) => (s.key === "LOWEST" ? e["energy.measured.name.LOWEST"] : b[`battery.name.${s.key}`]));
  return (
    <section className="ed-panel ew-part ew-weeks">
      <h2 className="ed-h2">
        {e["energy.week.weeks"]}
        <span className="ew-paper-src"> · {periodText(e, weeks.from, weeks.to)}</span>
      </h2>
      <p className="en-p2 ew-weeks-date">{capital(periodText(e, weeks.from, weeks.to))}</p>
      {twelve.how && (
        <>
          <p className="en-p">
            {e["energy.week.how"]}
            {twelve.mean ? ` ${e["energy.week.how.mean"]}` : ""}
          </p>
          <div className="ew-pics">
            {twelve.own.length > 0 && (
              <div className="ew-group" style={{ "--n": twelve.own.length } as CSSProperties}>
                <div>
                  <h3 className="ew-src">{e["energy.week.own"]}</h3>
                  {twelve.small && <p className="en-p">{e["energy.week.small"]}</p>}
                </div>
                {twelve.own.map((s) => (
                  <Picture key={s.key} series={s} weeks={weeks} name={name(s)} e={e} />
                ))}
              </div>
            )}
            {twelve.measured && (
              <div className="ew-group" style={{ "--n": 1 } as CSSProperties}>
                <div className="ew-only">
                  <h3 className="ew-src">{e["energy.week.measured"]}</h3>
                </div>
                <Picture series={twelve.measured} weeks={weeks} name={name(twelve.measured)} e={e} />
              </div>
            )}
          </div>
        </>
      )}
      {few.length > 0 && <p className="en-p2">{fill(e["energy.week.few"], { names: joinAnd(few, and) })}</p>}
    </section>
  );
}

function Picture({ series, weeks, name, e }: { series: EnergyWeekSeries; weeks: NonNullable<OkWeek["weeks"]>; name: string; e: Words }) {
  const pct = (n: number) => `${n.toFixed(2)}%`;
  return (
    <figure className="ew-pic" data-measured={series.key === "LOWEST" ? "" : undefined}>
      <h4>{name}</h4>
      <p className="ew-sr">{pictureAlt(e, series, weeks.blocks)}</p>
      <div className="ew-frame" aria-hidden="true">
        <i>100</i>
        <i>0</i>
        <svg className="ew-plot">
          {[0, 100].map((y) => (
            <line key={y} x1="0%" y1={`${y}%`} x2="100%" y2={`${y}%`} />
          ))}
          {[100 / 3, 200 / 3].map((x) => (
            <line key={x} x1={pct(x)} y1="0%" x2={pct(x)} y2="100%" />
          ))}
          {series.days.flatMap((d) => {
            const i = dayIndex(weeks.from, d.date);
            return i === null ? [] : [<circle key={d.date} cx={pct(((i + 0.5) / TWELVE_DAYS) * 100)} cy={`${100 - d.value}%`} />];
          })}
          {series.averages.map((m, i) =>
            m === null ? null : <line key={i} className="ew-mean" x1={pct(((i * 28 + 1.5) / TWELVE_DAYS) * 100)} y1={`${100 - m}%`} x2={pct(((i * 28 + 26.5) / TWELVE_DAYS) * 100)} y2={`${100 - m}%`} />,
          )}
        </svg>
        <div className="ew-avg">
          {weeks.blocks.map((blk, i) => (
            <span key={blk}>
              <b>{series.averages[i] ?? ""}</b>
              <small>{dayMonthShort(blk)}</small>
            </span>
          ))}
        </div>
      </div>
    </figure>
  );
}
