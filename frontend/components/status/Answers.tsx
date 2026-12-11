"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { MetricMark, SeverityMark } from "@/components/v2/Marks";
import type { Spot, Status } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { formatNumber } from "@/lib/format";
import { showJargon } from "@/lib/jargon";
import { weekSentence } from "@/lib/week";
import {
  healingWord,
  performingLine,
  performingWide,
  performingWord,
  plain,
  recoveryLine,
  recoveryWord,
  sleepLine,
  sleepWide,
  sleepWord,
  spokenSpot,
  SPOTS_ON_TODAY,
  type DomainWord,
  type Rich,
} from "@/lib/status";
import type { MetricId } from "@/lib/v2";
import { BbDay, RichText, SleepBars } from "./Glyphs";
import { BandLineMini, Measured, MiniCaption, SleepNeedMini, WeekBarsMini } from "./Minis";

/** The body editor over Vandaag: ?from=today opens at the region picker, and a saved rating returns to Vandaag. */
export const NEW_SPOT_HREF = "/body?from=today";

export const DOMAIN_HREF = {PERFORMING: "/presteren", RECOVERY: "/herstel", SLEEP_STRESS: "/slaap" } as const;

/** Phone mini frame (§6 rule 1): 120 × 36; wide: the column × 72. */
const PHONE = { w: 120, h: 36 };
const WIDE_H = 72;

/**
 * v4 AnswerRow, one group per domain. Phone: a row in the answers panel (label · word · mini right · line · ›), the
 * whole row one target. Wide (≥ 900): a ledger column with subgrid rows label · word · line · mini · extra, the whole
 * column one target with › in the label row. Spot rows (phone) sit OUTSIDE the link (no nested targets).
 */
function AnswerGroup({
  metric,
  domain,
  word,
  line,
  phone,
  wide,
  caption,
  extra,
  spoken,
  after,
}: {
  metric: MetricId;
  domain: keyof typeof DOMAIN_HREF;
  word: DomainWord;
  line: Rich;
  phone: ReactNode;
  wide: (w: number) => ReactNode;
  caption: { span: string; normal?: string; need?: string };
  extra?: ReactNode;
  spoken: string;
  after?: ReactNode;
}) {
  const { status: t } = useT();
  return (
    <div className={`v3-answer v4-group m-${metric}`} data-domain={domain} data-mode={word.mode}>
      <Link className="v3-answer-link v4-ans" href={DOMAIN_HREF[domain]} aria-label={spoken}>
        <span className="v3-dom">
          <MetricMark metric={metric} />
          {t.domain[domain]}
        </span>
        <span className={`v3-word${word.mode === "pending" || word.mode === "missing" ? " v3-wait" : ""}`}>{word.word}</span>
        <span className="v3-line">
          <RichText rich={line} />
        </span>
        <span className="v3-trend" aria-hidden="true">
          <span className="v3-t-s">{phone}</span>
          <span className="v3-t-w">
            <Measured>{wide}</Measured>
          </span>
          <MiniCaption span={caption.span} normal={caption.normal} need={caption.need} />
        </span>
        <span className="v4-extra">{extra}</span>
        <Chevron />
      </Link>
      {after}
    </div>
  );
}

/**
 * Each spot its own row (36 visual, 44 hit) with its own › to the spot page, after a dashed rule (D7). With [withNew]
 * (the default, Vandaag) the LAST row is "Er doet iets pijn" (D81 section 3, B17): the one entry for a new spot, a list row to the body editor at the region
 * picker, dated today. With no spot it is the only row. It replaces the old "Ergens pijn of stijf?" hint.
 */
export function SpotRows({ spots, withNew = true }: { spots: Spot[]; withNew?: boolean }) {
  const { status: t } = useT();
  const shown = spots.slice(0, SPOTS_ON_TODAY);
  const rest = spots.slice(SPOTS_ON_TODAY);
  return (
    <div className="v3-heal" aria-label={t.strip.label}>
      {shown.map((spot) => (
        <Link key={spot.part} className="v3-spot" href={`/body/${spot.part}`} aria-label={spokenSpot(t, spot)}>
          <SeverityMark severity={spot.severity} />
          <span className="v3-spot-t">
            <b>{t.cap(partPhrase(spot.part))}</b>
            <span className="v4-spot-d">{t.spot.line(spot.day).trimEnd()}</span> <span className="v3-hw">{healingWord(t, spot)}</span>
          </span>
          <Chevron />
        </Link>
      ))}
      {rest.length > 0 && (
        <Link className="v3-more" href={`/body/${rest[0].part}`}>
          <span>{t.spot.more(rest.length, rest.map((x) => partPhrase(x.part)).join(", "))}</span>
          <Chevron />
        </Link>
      )}
      {withNew && (
        <Link className="v3-newspot" href={NEW_SPOT_HREF} aria-label={`${t.spot.new}. ${t.spot.newSub}`}>
          <span className="v3-newspot-t">
            <b>{t.spot.new}</b>
            <small>{t.spot.newSub}</small>
          </span>
          <Chevron />
        </Link>
      )}
    </div>
  );
}

/**
 * ADR 0020 D27: the week sentence is its own row under the Presteren answer (dashed hair rule, own ›, like the spot
 * rows under Herstel). One line: the EFFECTIVE verdict (early wins, never stacked). A SIBLING of the Presteren link
 * (no nested targets). Hidden while Today itself is learning: the learning rows already say we are still measuring.
 */
function WeekRow({ s }: { s: Status }) {
  const { status: t } = useT();
  if (s.learning.active) return null;
  const sentence = weekSentence(t.week, s.performing.week);
  if (sentence === "") return null; // W16: an unknown verdict code hides the row
  return (
    <div className="v4-wkrow">
      <Link className="v4-wk" href="/presteren/week" aria-label={t.week.a11yToday(sentence)}>
        <span>{sentence}</span>
        <Chevron />
      </Link>
    </div>
  );
}

/** Wide Herstel extra: the other two recovery numbers (D78 section 2: the "N plekken, hieronder" pointer is gone, the spots sit under Past). */
function RecoveryExtra({ s, keyMetric }: { s: Status; keyMetric: string | undefined }) {
  const { status: t } = useT();
  const others = s.recovery.metrics.filter((m) => m.metric !== keyMetric && m.value != null);
  return (
    <>
      {others.map((m, i) => (
        <span key={m.metric}>
          {i > 0 && " · "}
          {t.rec.metric[m.metric]} <b className="num">{formatNumber(m.value)}</b>
        </span>
      ))}
    </>
  );
}

/**
 * Section 2 of Today, always Presteren · Herstel · Slaap & stress. Phone: one panel (box 1 of 2), spots as their own
 * rows under Herstel. Wide: the boxless ledger (1.5 pt ink top rule, hair column rules, subgrid rows, equal heights);
 * the spots move to row 3 with their question (CheckInPanel).
 */
export function Answers({ s }: { s: Status }) {
  const { status: t } = useT();
  const learning = s.learning.active;
  const jargonHrv = showJargon("hrv", s.date, learning);
  const jargonLoad = showJargon("load", s.date, learning);

  const perfWord = performingWord(t, s);
  const p = s.performing;
  const weeks = p.weeks.map((w) => w.load);
  const perfLine = performingLine(t, s, jargonLoad, false);
  const perfWide = performingWide(t, s);
  const low = p.normalWeek?.low ?? null;
  const high = p.normalWeek?.high ?? null;

  const recWord = recoveryWord(t, s);
  const key = s.recovery.metrics.find((m) => m.metric === (s.recovery.keyMetric ?? "HRV")) ?? s.recovery.metrics[0];
  const recPending = s.recovery.availability.status === "NOT_IN_YET";
  const band = key && key.range.low != null && key.range.high != null && key.range.status !== "WARMING_UP" ? key.range : null;
  const recValues = key ? key.last7.map((d) => d.value) : [];
  const shape = key?.metric === "RESTING_HR" ? "di" : key?.metric === "BODY_BATTERY_AT_WAKE" ? "tr" : "ci";
  const recMetric: MetricId = key?.metric === "RESTING_HR" ? "rhr" : key?.metric === "BODY_BATTERY_AT_WAKE" ? "bb" : "hrv";
  const recLine = recoveryLine(t, s, jargonHrv);
  const firstSpot = s.recovery.spots[0];

  const slWord = sleepWord(t, s);
  const sl = s.sleepStress;
  const slPending = sl.availability.status === "NOT_IN_YET";
  const evening = s.phase === "EVENING" && s.night.status === "IN" && sl.bodyBattery !== null && sl.bodyBattery.today.length > 1;
  const nights = sl.last7.map((d) => ({ sleep: d.sleepMinutes, need: d.needMinutes }));
  const hasNeed = nights.some((d) => d.need != null && d.sleep != null);
  const need = sl.last7[sl.last7.length - 1]?.needMinutes ?? sl.night?.needMinutes ?? null;
  const blocks = p.todaySessions.map((x) => ({ start: x.start, end: x.end }));
  const slLine = sleepLine(t, s);
  const slWide = sleepWide(t, s);

  const spoken = (d: keyof typeof t.domainSpoken, w: DomainWord, line: Rich, tail = "") => t.answerSpoken(t.domainSpoken[d], w.word, plain(line) + tail);
  const sleepTrend = (w: number, h: number, wide: boolean) =>
    evening && sl.bodyBattery ? (
      <BbDay points={sl.bodyBattery.today} blocks={blocks} w={w} h={h} />
    ) : hasNeed ? (
      <SleepNeedMini nights={nights} w={w} h={h} pending={slPending} wide={wide} />
    ) : (
      <SleepBars values={nights.map((d) => d.sleep)} need={need} w={w} h={h} pending={slPending} />
    );

  return (
    <section aria-labelledby="v3-ans-h" className="v3-answers-sec">
      <h2 id="v3-ans-h" className="v3-ans-h">
        {t.answersTitle}
      </h2>
      <div className="v3-answers v4-ledger">
        <AnswerGroup
          metric="load"
          domain="PERFORMING"
          word={perfWord}
          line={perfLine}
          phone={<WeekBarsMini values={weeks.slice(-6)} low={low} high={high} {...PHONE} />}
          wide={(w) => <WeekBarsMini values={weeks} low={low} high={high} w={w} h={WIDE_H} wide />}
          caption={{ span: t.ledger.weeks(weeks.length), normal: low != null && high != null ? t.ledger.keyNormal : undefined }}
          extra={perfWide && <RichText rich={perfWide} />}
          spoken={spoken("PERFORMING", perfWord, perfLine)}
          after={<WeekRow s={s} />}
        />
        <AnswerGroup
          metric={recMetric}
          domain="RECOVERY"
          word={recWord}
          line={recLine}
          phone={<BandLineMini values={recValues} low={band?.low ?? null} high={band?.high ?? null} shape={shape} pending={recPending} {...PHONE} />}
          wide={(w) => <BandLineMini values={recValues} low={band?.low ?? null} high={band?.high ?? null} shape={shape} pending={recPending} w={w} h={WIDE_H} wide />}
          caption={{ span: recPending ? t.rec.captionPending : t.ledger.nights(recValues.length), normal: band ? t.ledger.keyNormal : undefined }}
          extra={<RecoveryExtra s={s} keyMetric={key?.metric} />}
          spoken={spoken("RECOVERY", recWord, recLine, firstSpot ? ` ${spokenSpot(t, firstSpot)}` : "")}
        />
        <AnswerGroup
          metric="sleep"
          domain="SLEEP_STRESS"
          word={slWord}
          line={slLine}
          phone={sleepTrend(PHONE.w, PHONE.h, false)}
          wide={(w) => sleepTrend(w, WIDE_H, true)}
          caption={
            evening
              ? { span: t.sl.captionEvening }
              : { span: slPending ? t.sl.captionPending : t.ledger.nights(nights.length), need: hasNeed || need != null ? t.ledger.keyNeed : undefined }
          }
          extra={slWide && !evening && <RichText rich={slWide} />}
          spoken={spoken("SLEEP_STRESS", slWord, slLine)}
        />
      </div>
    </section>
  );
}
