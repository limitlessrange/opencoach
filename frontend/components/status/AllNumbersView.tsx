"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError, PageLoading } from "@/components/home/PageState";
import { MetricMark, SeverityMark } from "@/components/v2/Marks";
import type { FactorRange, Status } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { nb } from "@/lib/food";
import { formatNumber } from "@/lib/format";
import { wholeRange } from "@/lib/rangeText";
import { callWord, hm, kindWord, healingWord, longDate, recoveryMetricId, recoveryWord, sleepWord, performingWord } from "@/lib/status";
import { place, type MetricId } from "@/lib/v2";
import { BandStrip, LoadTwoLines, Vo2Trend } from "./Charts";
import { useStatusOnly } from "./useToday";
import "./status.css";

export function Lede({ back, eyebrow, title, soft, sub }: { back?: string; eyebrow?: ReactNode; title: ReactNode; soft?: ReactNode; sub?: ReactNode }) {
  const { status: t } = useT();
  return (
    <>
      {back !== undefined && (
        <Link className="v3-back" href={back}>
          <span aria-hidden="true">‹&nbsp;</span>
          {t.domainPage.back}
        </Link>
      )}
      <header className="v3-lede">
        {eyebrow && <p className="v3-eyebrow2">{eyebrow}</p>}
        <h1>
          {title}
          {soft && <span className="v3-soft">{soft}</span>}
        </h1>
        {sub && <p className="v3-sub">{sub}</p>}
      </header>
    </>
  );
}

function Row({ metric, label, value, unit, strip, note, src }: { metric?: MetricId; label: ReactNode; value: string; unit?: string; strip?: ReactNode; note: ReactNode; src: string }) {
  return (
    <div className="v3-row">
      <p className="v3-row-lab">
        {metric && <MetricMark metric={metric} />}
        {label}
      </p>
      <p className="v3-row-val num">
        {value}
        {unit && <small>{unit}</small>}
      </p>
      {strip && <div className="v3-row-strip">{strip}</div>}
      <p className="v3-row-nt">
        <span>{typeof note === "string" ? nb(note) : note}</span>
        <span className="v3-src">{src}</span>
      </p>
    </div>
  );
}

const rangeNote = (value: number | null, range: FactorRange | null | undefined) => {
  const p = place(value, range);
  if (!p || !range || range.low == null || range.high == null) return p?.word ?? "";
  return `${p.word} · ${formatNumber(range.low)}–${formatNumber(range.high)}`;
};

/** §7 ReadinessReceipt: "66 van 100", the threshold strip with call words (no band words), the cap sentence. */
function Receipt({ s }: { s: Status }) {
  const { status: t } = useT();
  const score = s.verdict.readiness.status === "OK" ? s.verdict.readiness.score : null;
  if (score === null) {
    return (
      <div className="v3-panel v3-sum">
        <p className="v3-cap">{t.cijfers.noScore}</p>
      </div>
    );
  }
  const seg = score < 50 ? 0 : score < 75 ? 1 : 2;
  const within = seg === 0 ? score / 50 : seg === 1 ? (score - 50) / 25 : Math.min(1, (score - 75) / 25);
  const base = callWord(t, s.verdict.baseLevel);
  const call = callWord(t, s.verdict.call.level);
  // W17 (S32: the words say "signalen", no longer "buiten je normaal"): only the LIMITS reasons that bind the final level count; a weekly verdict is not
  // a reading. With none left and WEEK_CAREFUL binding, the receipt says the weekly verdict did it (capWeek).
  const binds = (r: { effect: string; cap: string | null }) => r.effect === "LIMITS" && r.cap === s.verdict.call.level;
  const n = s.verdict.call.reasons.filter((r) => binds(r) && r.code !== "READINESS" && r.code !== "WEEK_CAREFUL").length;
  const weekBinds = s.verdict.call.reasons.some((r) => r.code === "WEEK_CAREFUL" && binds(r));
  const sc = formatNumber(score);
  let cap: ReactNode = null;
  if (base && call && s.verdict.baseLevel === s.verdict.call.level) {
    const [a, b, c] = t.cijfers.capSame(sc, base);
    cap = (
      <>
        {a}
        <b>{b}</b>
        {c}
      </>
    );
  } else if (base && call) {
    const [a, b, c, d, e] = n === 0 && weekBinds ? t.cijfers.capWeek(sc, base, call) : t.cijfers.capLowered(sc, base, Math.max(1, n), call);
    cap = (
      <>
        {a}
        <b>{b}</b>
        {c}
        <b>{d}</b>
        {e}
      </>
    );
  }
  return (
    <div className="v3-panel v3-sum">
      <div className="v3-big">
        <b className="num">{sc}</b>
        <span>{t.cijfers.of100}</span>
      </div>
      <div className="v3-thr" role="img" aria-label={t.cijfers.thresholdA11y(sc, t.cijfers.thresholds[seg])}>
        {/* the three bars first, then their words: with a big text the words stand under each other below the bar (#318) */}
        {t.cijfers.thresholds.map((label, i) => (
          <i key={label} className={i === seg ? "v3-on" : undefined}>
            {i === seg && <span className="v3-thr-dot" style={{ left: `${Math.round(within * 100)}%` }} />}
          </i>
        ))}
        {t.cijfers.thresholds.map((label, i) => (
          <span key={label} className={i === seg ? "v3-on" : undefined}>
            {nb(label)}
          </span>
        ))}
      </div>
      {cap && <p className="v3-cap">{cap}</p>}
      <p className="v3-cap">
        <Link className="v3-inline-link" href={`/day?date=${s.date}`}>
          {t.cijfers.howBuilt}
        </Link>
      </p>
    </div>
  );
}

export function PresterenCard({ s, days }: { s: Status; days?: number }) {
  const { status: t, v2 } = useT();
  const p = s.performing;
  return (
    <div className="v3-panel v3-card">
      <p className="v3-take">{p.state ? t.cijfers.take[p.state] : t.cijfers.take.none}</p>
      <LoadTwoLines p={p} days={days} />
      <dl className="v3-kv">
        <dt>
          <MetricMark metric="load" />
          {t.cijfers.load7}
        </dt>
        <dd className="num">{formatNumber(p.load7d)}</dd>
        <dt>{t.cijfers.loadAvg}</dt>
        <dd className="num">{formatNumber(p.loadWeekAvg28d)}</dd>
        {p.normalWeek && (
          <>
            <dt>{t.cijfers.normalWeek(p.normalWeek.weeks)}</dt>
            <dd className="num">
              {wholeRange(`${formatNumber(p.normalWeek.low)}–${formatNumber(p.normalWeek.high)}`)}
            </dd>
          </>
        )}
        <dt>{t.cijfers.noLoad}</dt>
        <dd className="num">{formatNumber(p.sessionsWithoutLoad7d)}</dd>
        {p.intensityMinutes7d.total != null && (
          <>
            <dt>{t.cijfers.intensity}</dt>
            <dd className="num">
              {p.intensityMinutes7d.goal != null ? t.cijfers.intensityOf(formatNumber(p.intensityMinutes7d.total), formatNumber(p.intensityMinutes7d.goal)) : formatNumber(p.intensityMinutes7d.total)}
            </dd>
          </>
        )}
      </dl>
      <div className="v3-see">
        <b>{v2.watZieJe}</b>
        {t.cijfers.loadSee}
      </div>
    </div>
  );
}

export function Vo2Card({ s }: { s: Status }) {
  const { status: t } = useT();
  const { vo2max, fitnessAge } = s.performing.fitness;
  if (!vo2max) {
    return (
      <div className="v3-panel v3-card">
        <p className="v3-sub2">{t.cijfers.noVo2}</p>
      </div>
    );
  }
  const v = formatNumber(vo2max.value);
  return (
    <div className="v3-panel v3-card">
      <p className="v3-take">{t.cijfers.vo2Take(v, vo2max.direction ? t.cijfers.vo2Dir[vo2max.direction] : t.cijfers.vo2Dir.none)}</p>
      <p className="v3-sub2">{t.cijfers.vo2Sub}</p>
      <Vo2Trend series={vo2max.series} label={t.cijfers.vo2A11y(v)} />
      {fitnessAge && fitnessAge.value != null && (
        <dl className="v3-kv">
          <dt>{t.cijfers.fitnessAge}</dt>
          <dd className="num">
            {formatNumber(fitnessAge.value)}
            {fitnessAge.chronologicalAge != null && <span>{t.cijfers.youAre(formatNumber(fitnessAge.chronologicalAge))}</span>}
          </dd>
        </dl>
      )}
      {s.performing.mix28d.labels.length > 0 && (
        <>
          <p className="v3-sub2">{t.cijfers.mix}</p>
          <p className="v3-mix">
            {s.performing.mix28d.labels.map((l) => (
              <span key={l.label}>
                {/* Garmin's open label set: shown as words, unknown ones as their text */}
                <b className="num">{l.sessions}</b> {l.label.toLowerCase().replace(/_/g, " ")}
              </span>
            ))}
            {s.performing.mix28d.unlabeled > 0 && <span>{t.cijfers.unlabeled(s.performing.mix28d.unlabeled)}</span>}
          </p>
        </>
      )}
    </div>
  );
}

export function RecoveryRows({ s }: { s: Status }) {
  const { status: t } = useT();
  return (
    <div className="v3-panel">
      {s.recovery.metrics.map((m) => {
        const range = m.range.status === "WARMING_UP" || m.range.status === "NO_DATA" ? null : m.range;
        return (
          <Row
            key={m.metric}
            metric={recoveryMetricId(m.metric)}
            label={t.rec.metric[m.metric]}
            value={formatNumber(m.value)}
            unit={m.metric === "HRV" ? "ms" : m.metric === "RESTING_HR" ? "bpm" : undefined}
            strip={<BandStrip value={m.value} low={range?.low ?? null} high={range?.high ?? null} metric={recoveryMetricId(m.metric)} />}
            note={rangeNote(m.value, m.range)}
            src={t.cijfers.src.garmin}
          />
        );
      })}
      {s.recovery.spots.map((spot) => (
        <Row
          key={spot.part}
          label={
            <>
              <SeverityMark severity={spot.severity} />
              <Link href={`/body/${spot.part}`}>
                {t.cap(partPhrase(spot.part))}, {kindWord(t, spot.kind)}, {t.severity[spot.severity]}
              </Link>
            </>
          }
          value={t.spot.line(spot.day).replace(/·/g, "").trim()}
          note={t.cijfers.spotNote(healingWord(t, spot), spot.usual ? t.cijfers.spotUsual(spot.usual.low, spot.usual.high, spot.usual.episodes) : null)}
          src={t.cijfers.src.log}
        />
      ))}
    </div>
  );
}

export function SleepRows({ s }: { s: Status }) {
  const { status: t } = useT();
  const sl = s.sleepStress;
  const n = sl.night;
  const range = n?.scoreRange && n.scoreRange.status !== "WARMING_UP" && n.scoreRange.status !== "NO_DATA" ? n.scoreRange : null;
  return (
    <div className="v3-panel">
      <Row
        metric="sleep"
        label={t.cijfers.sleep}
        value={n?.sleepMinutes != null ? hm(t, n.sleepMinutes) : "—"}
        strip={n?.sleepMinutes != null && n.needMinutes != null ? <BandStrip value={n.sleepMinutes} low={n.needMinutes} high={n.needMinutes} metric="sleep" /> : undefined}
        note={
          <>
            {n?.needMinutes != null && nb(t.cijfers.sleepNeed(hm(t, n.needMinutes), `${formatNumber(n.percentOfNeed)} %`))}
            {sl.debt7dMinutes != null && sl.debt7dMinutes > 0 && nb(t.cijfers.debt(hm(t, sl.debt7dMinutes)))}
          </>
        }
        src={t.cijfers.src.garmin}
      />
      <Row
        metric="sleep"
        label={t.cijfers.sleepScore}
        value={formatNumber(n?.score ?? null)}
        strip={<BandStrip value={n?.score ?? null} low={range?.low ?? null} high={range?.high ?? null} metric="sleep" />}
        note={rangeNote(n?.score ?? null, n?.scoreRange)}
        src={t.cijfers.src.garmin}
      />
      <Row
        label={t.cijfers.stressSoFar}
        value={formatNumber(sl.stress?.avgSoFar ?? null)}
        unit={sl.stress ? t.stressLevel[sl.stress.level] : undefined}
        note={sl.stress ? t.cijfers.stressNote(sl.stress.n) : ""}
        src={t.cijfers.src.garmin}
      />
    </div>
  );
}

export function Method() {
  const { status: t } = useT();
  return (
    <section className="v3-grp" aria-labelledby="v3-method-h">
      <div className="v3-sechead">
        <h2 id="v3-method-h">{t.cijfers.method}</h2>
      </div>
      <ol className="v3-panel v3-method">
        {t.cijfers.methodItems.map(([b, rest]) => (
          <li key={rest}>
            {b && <b>{b}</b>}
            {rest}
          </li>
        ))}
      </ol>
    </section>
  );
}

/**
 * Alle cijfers (system.md §3, mock `cijfers`): receipt → Herstel rows → Slaap & stress rows → Presteren (load 7 d vs
 * 28 d, VO2 max) → Methode. Section heads carry the domain word; every number has its source pill.
 */
export function AllNumbersView() {
  const { status: t } = useT();
  const { state, retry } = useStatusOnly();
  if (state.kind === "loading") return <PageLoading title={t.cijfers.title} back={{ href: "/", label: t.domainPage.back }} text={t.loading} />;
  if (state.kind === "error") return <PageError title={t.cijfers.title} back={{ href: "/", label: t.domainPage.back }} error={state.error} onRetry={retry} fallback={t.loadError} />;
  const s = state.status;
  return (
    <main className="v3-page" data-state="ready">
      <Lede back="/" title={t.cijfers.title} soft={t.cijfers.titleSoft} sub={t.cijfers.sub(longDate(s.date))} />
      <div className="v3-cols">
        <div className="v3-col">
          <section className="v3-grp" aria-labelledby="v3-r-h">
            <div className="v3-sechead">
              <h2 id="v3-r-h">{t.cijfers.readiness}</h2>
              <span>{t.cijfers.readinessNote}</span>
            </div>
            <Receipt s={s} />
          </section>
          <section className="v3-grp" aria-labelledby="v3-rec-h">
            <div className="v3-sechead">
              <h2 id="v3-rec-h">
                <MetricMark metric="hrv" />
                {nb(`${t.domain.RECOVERY} · ${recoveryWord(t, s).word}`)}
              </h2>
              <span>{t.cijfers.against}</span>
            </div>
            <RecoveryRows s={s} />
          </section>
          <section className="v3-grp" aria-labelledby="v3-sl-h">
            <div className="v3-sechead">
              <h2 id="v3-sl-h">
                <MetricMark metric="sleep" />
                {nb(`${t.domain.SLEEP_STRESS} · ${sleepWord(t, s).word}`)}
              </h2>
            </div>
            <SleepRows s={s} />
          </section>
        </div>
        <div className="v3-col">
          <section className="v3-grp" aria-labelledby="v3-p-h">
            <div className="v3-sechead">
              <h2 id="v3-p-h">
                <MetricMark metric="load" />
                {nb(`${t.domain.PERFORMING} · ${performingWord(t, s).word}`)}
              </h2>
            </div>
            <PresterenCard s={s} />
            <div style={{ marginTop: 16 }}>
              <Vo2Card s={s} />
            </div>
          </section>
          <Method />
        </div>
      </div>
    </main>
  );
}
