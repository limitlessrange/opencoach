"use client";

import Link from "next/link";
import { Fragment, useCallback, useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { OptIn } from "@/components/chat/OptIn";
import { withoutFixedMeals } from "@/lib/fixedMeals";
import { chatIntroKey, emptyChatKey } from "@/lib/emptyChat";
import { rereadFunctions, useFunctions } from "@/lib/functions";
import { ActionCardView, CoachLinks } from "@/components/chat/ActionCards";
import { Chevron } from "@/components/ui/Chevron";
import { PhotoAttach } from "@/components/ui/PhotoAttach";
import type { PhotoBody } from "@/lib/photo";
import { ProposalCard, useDecisions } from "@/components/week/ProposalCard";
import { useW } from "@/components/week/useW";
import {
  ApiError,
  COACH_DAILY_LIMIT,
  COACH_DISABLED,
  COACH_UNAVAILABLE,
  getCoachMessages,
  getCoachProfile,
  getWeek,
  openCoachChat,
  PHOTO_INVALID,
  PHOTO_UNSUPPORTED,
  postCoachMessage,
  putCoachProfile,
  type ActionCard,
  type CoachLink,
  type CoachMessage,
  type CoachProfile,
  type CoachProposal,
  type WeekResponse,
} from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { loadError } from "@/lib/errors";
import { shortDay, todayOf } from "@/lib/planWeek";
import { onRefresh } from "@/lib/refresh";
import "@/components/week/week.css";
import "./chat.css";

const MAX = 2000;
/** R24.7: tolerance between the client clock at send start and the server's `createdAt` when matching a stored turn. */
const CLOCK_SKEW_MS = 2000;
const COUNT_FROM = 1800;

/** D41 text rendering: paragraphs on blank lines, "- " lines as a list; nothing else, no raw emphasis characters. */
export function ChatText({ text }: { text: string }) {
  const parts: ReactNode[] = [];
  for (const [i, block] of text.replace(/\*\*/g, "").split(/\n{2,}/).entries()) {
    let para: string[] = [];
    let list: string[] = [];
    const flush = (key: string) => {
      if (para.length > 0)
        parts.push(
          <p key={`p${key}`}>
            {para.map((l, j) => (
              <Fragment key={j}>
                {j > 0 && <br />}
                {l}
              </Fragment>
            ))}
          </p>,
        );
      if (list.length > 0)
        parts.push(
          <ul key={`u${key}`}>
            {list.map((l, j) => (
              <li key={j}>{l}</li>
            ))}
          </ul>,
        );
      para = [];
      list = [];
    };
    for (const [j, line] of block.split("\n").filter((l) => l.trim() !== "").entries()) {
      if (line.startsWith("- ")) {
        if (para.length > 0) flush(`${i}-${j}`);
        list.push(line.slice(2));
      } else {
        if (list.length > 0) flush(`${i}-${j}`);
        para.push(line);
      }
    }
    flush(`${i}-end`);
  }
  return <>{parts}</>;
}

interface Shown {
  /** A temporary key for a message that is not stored yet (negative), the server id otherwise. */
  id: number;
  role: "USER" | "COACH";
  text: string;
  createdAt: string;
  proposalIds: number[];
  toolLimit: boolean;
  actions: ActionCard[];
  links: CoachLink[];
  failedSend?: boolean;
  /** R39.4: the failure was the model being busy (503 MODEL_BUSY). */
  failedBusy?: boolean;
  /** ADR 0029: a photo went with this message; only the marker is shown, never the image. */
  photo: boolean;
  /** The photo of a message that failed to send, kept in memory for the retry only (never shown, never stored). */
  retryPhoto?: PhotoBody;
}

/** ADR 0029 section 5: the server stores `[foto] <text>` / `[photo] <text>`; the marker is shown as its own word instead. */
const PHOTO_PREFIX = /^\[(?:foto|photo)\]\s?/;
const toShown = (m: CoachMessage): Shown => ({
  id: m.id,
  role: m.role,
  text: m.photo ? m.text.replace(PHOTO_PREFIX, "") : m.text,
  createdAt: m.createdAt,
  proposalIds: m.proposalIds,
  toolLimit: m.kind === "TOOL_LIMIT",
  actions: m.actions ?? [],
  links: m.links ?? [],
  photo: m.photo === true,
});

type Load = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready" };
type Mode = "on" | "off" | "notConfigured" | "limit";

/** Below 480 px the Stuur slot leaves the field too narrow for the long placeholder (R24.8: `chat.placeholderShort`). */
const NARROW = "(max-width: 479px)";
function useNarrow(): boolean {
  const [narrow, setNarrow] = useState(() => typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia(NARROW).matches);
  useEffect(() => {
    if (typeof window.matchMedia !== "function") return;
    const query = window.matchMedia(NARROW);
    const on = () => setNarrow(query.matches);
    query.addEventListener?.("change", on);
    return () => query.removeEventListener?.("change", on);
  }, []);
  return narrow;
}

const pointerFine = () => typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia("(pointer: fine)").matches;

/**
 * The coach chat (week-coach.md 8): a transcript, not an "AI chat". Coach text is flat on the page, yours sits in a
 * quiet panel; the composer is one box at the foot, replaced by one sentence when the coach is off, not linked or out
 * of questions. `embedded` is the docked column beside Week (>= 1560): the same chat, reading the week the page shows
 * (`planWeek`), so a proposal decided in either place shows in both; `onWeek` hands an accepted week to the page.
 */
export function CoachChat({
  embedded = false,
  planWeek,
  onWeekChanged,
  onWeek,
  initialText = "",
  intent,
  onIntentSpent,
  focusComposer = false,
  onFocusSpent,
}: {
  /** ADR 0028 section 3: "Reageer" on the Vandaag coach note arrives with `?focus=composer`; focus the field once it exists. */
  focusComposer?: boolean;
  onFocusSpent?: () => void;
  /** Called once the check-in open call settled (reply, null or failure): the page drops `?intent=` so a reload does not open again. */
  onIntentSpent?: () => void;
  /** ADR 0024 4.3 / ADR 0025 A10: "CHECKIN" = ask the server to open a check-in turn once on arrival. */
  intent?: "CHECKIN";
  /** ADR 0026 section 4: a prefilled composer ("Vraag de coach om dit aan te passen"); never sent by itself. */
  initialText?: string;
  embedded?: boolean;
  planWeek?: WeekResponse;
  onWeekChanged?: () => void;
  onWeek?: (week: WeekResponse) => void;
}) {
  const { w, x, t, lang } = useW();
  const { flags } = useFunctions(); // E50: Weekplan off changes the sentences that promise a plan
  const introKey = chatIntroKey(flags);
  const emptyKey = emptyChatKey(flags);
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [messages, setMessages] = useState<Shown[]>([]);
  const [hasMore, setHasMore] = useState(false);
  const [profile, setProfile] = useState<CoachProfile | null>(null);
  const [week, setWeek] = useState<WeekResponse | null>(null);
  const [mode, setMode] = useState<Mode>("on");
  const [replyProposals, setReplyProposals] = useState<CoachProposal[]>([]);
  const [text, setText] = useState(initialText);
  const [photo, setPhoto] = useState<PhotoBody | null>(null);
  const [photoError, setPhotoError] = useState<"invalid" | "unsupported" | null>(null);
  const [photoPreparing, setPhotoPreparing] = useState(false); // nothing is sent until the picked photo is in
  const [typing, setTyping] = useState(false);
  const [opening, setOpening] = useState(false);
  /** R37.5: one `open` call per mount of the chat (strict-mode double effects, retries and re-renders included). */
  const openStarted = useRef(false);
  const [optIn, setOptIn] = useState(false);
  const [now] = useState(() => new Date());
  const bottom = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLTextAreaElement>(null);
  const tempId = useRef(0);
  const { decide, merge } = useDecisions();
  const narrow = useNarrow();

  useEffect(() => {
    let live = true;
    Promise.all([getCoachMessages(), getCoachProfile().catch(() => null), getWeek().catch(() => null)]).then(
      ([m, p, wk]) => {
        if (!live) return;
        setMessages(m.messages.map(toShown));
        setHasMore(m.hasMore);
        setProfile(p);
        setWeek(wk);
        if (wk) setMode(!wk.coach.available ? "notConfigured" : !wk.coach.enabled ? "off" : "on");
        setLoad({ kind: "ready" });
        // R37.5: the coach takes the lead when it does not know the person yet. Failure is quiet.
        const intake = m.messages.length === 0 && p && !p.intakeDone;
        if (!openStarted.current && (intent === "CHECKIN" || intake) && wk?.coach.enabled && wk.coach.available) {
          openStarted.current = true;
          setOpening(true);
          openCoachChat(lang, intent)
            .then((r) => {
              // the reply was stored first: it goes before anything typed meanwhile; null = nothing to add
              if (!r.reply) return;
              const shown = toShown(r.reply);
              // a check-in turn is the newest message of a running conversation; the intake opening starts one
              setMessages((cur) => (intent === "CHECKIN" ? [...cur.filter((x) => x.id > 0), shown, ...cur.filter((x) => x.id <= 0)] : [shown, ...cur]));
            })
            .catch(() => undefined)
            .finally(() => {
              setOpening(false);
              if (intent === "CHECKIN") onIntentSpent?.();
            });
        }
      },
      (error: unknown) => live && setLoad({ kind: "error", error }),
    );
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- reload on retry only; `lang` is read at call time
  }, [attempt]);

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: "end" });
  }, [messages.length, typing, load.kind]);

  // The composer exists only once the chat loaded and the coach is on; focus it once, then the page drops the flag.
  const focusSpent = useRef(false);
  useEffect(() => {
    if (!focusComposer || focusSpent.current || load.kind !== "ready" || mode !== "on" || !field.current) return;
    focusSpent.current = true;
    field.current.focus();
    onFocusSpent?.();
  }, [focusComposer, load.kind, mode, onFocusSpent]);

  // ADR 0025: `profile` changed (a PROFILE card was accepted): read the coach profile again
  useEffect(() => onRefresh("profile", () => void getCoachProfile().then(setProfile, () => undefined)), []);

  /** A card was closed elsewhere (409): its own stored message knows its state, however old that message is. */
  async function rereadCard(messageId: number, id: number): Promise<ActionCard | null> {
    const m = await getCoachMessages(messageId + 1, 1);
    return m.messages.flatMap((x) => x.actions ?? []).find((c) => c.id === id) ?? null;
  }

  const retryLoad = () => {
    setLoad({ kind: "loading" });
    setAttempt((n) => n + 1);
  };

  async function older() {
    const first = messages.find((m) => m.id > 0);
    if (!first) return;
    try {
      const m = await getCoachMessages(first.id);
      const added = m.messages.map(toShown);
      setMessages((cur) => [...added, ...cur]);
      setHasMore(m.hasMore);
      // "Eerdere berichten" keeps focus on the first newly loaded message (8.3), once it is in the DOM
      if (added[0]) setTimeout(() => document.getElementById(`ch-msg-${added[0].id}`)?.focus(), 0);
    } catch {
      // the button stays; the next tap tries again
    }
  }

  const send = useCallback(
    async (body: string, existing?: number, attached?: PhotoBody | null) => {
      const id = existing ?? -++tempId.current;
      const startedAt = Date.now();
      if (existing === undefined) {
        setMessages((cur) => [...cur, { id, role: "USER", text: body, createdAt: new Date().toISOString(), proposalIds: [], toolLimit: false, actions: [], links: [], photo: !!attached }]);
        setText("");
        setPhoto(null); // the composer clears the photo after sending (ADR 0029)
      } else {
        setMessages((cur) => cur.map((m) => (m.id === id ? { ...m, failedSend: false, failedBusy: false } : m)));
      }
      setTyping(true);
      field.current?.focus(); // focus stays in the field after send (8.3)
      try {
        const r = await postCoachMessage(body, lang, attached ?? undefined);
        setMessages((cur) => [...cur, toShown(r.reply)]);
        setReplyProposals((cur) => [...cur, ...r.proposals.filter((p) => !cur.some((c) => c.id === p.id))]);
        setMode("on");
      } catch (e) {
        const status = e instanceof ApiError ? e.status : null;
        const code = e instanceof ApiError ? e.code : null;
        if (code === COACH_DAILY_LIMIT) {
          setMode("limit");
        } else if (code === COACH_DISABLED || code === COACH_UNAVAILABLE) {
          // nothing was stored (R8): the message goes, the composer becomes the state
          setMessages((cur) => cur.filter((m) => m.id !== id));
          setText(body);
          if (attached) setPhoto(attached);
          setMode(code === COACH_DISABLED ? "off" : "notConfigured");
        } else if (status === null || (status >= 500 && code === null)) {
          // R20.2/R24.7: a timeout, a lost connection or a 5xx without a ProblemDetail code (a 504 from the proxy) says
          // nothing about the server; it may have stored the turn. Look first.
          let stored = false;
          try {
            const m = await getCoachMessages();
            stored = m.messages.some((x) => x.role === "USER" && (x.photo ? x.text.replace(PHOTO_PREFIX, "") : x.text) === body && !!x.photo === !!attached && Date.parse(x.createdAt) >= startedAt - CLOCK_SKEW_MS);
            if (stored) {
              setMessages(m.messages.map(toShown));
              setHasMore(m.hasMore);
            }
          } catch {
            // cannot look: offer the retry
          }
          if (!stored) setMessages((cur) => cur.map((m) => (m.id === id ? { ...m, failedSend: true, retryPhoto: attached ?? undefined } : m)));
        } else {
          // R39.4: 503 MODEL_BUSY says "busy" in the place of the generic failure, same retry
          const busy = code === "MODEL_BUSY";
          const photoProblem = code === PHOTO_INVALID ? "invalid" : code === PHOTO_UNSUPPORTED ? "unsupported" : null;
          if (photoProblem) {
            // the photo is the problem, not the text: the message goes back to the composer without it
            setMessages((cur) => cur.filter((m) => m.id !== id));
            setText(body);
            setPhotoError(photoProblem);
          } else {
            setMessages((cur) => cur.map((m) => (m.id === id ? { ...m, failedSend: true, failedBusy: busy, retryPhoto: attached ?? undefined } : m)));
          }
        }
      } finally {
        setTyping(false);
        field.current?.focus();
      }
    },
    [lang],
  );

  async function turnOn() {
    const current = profile ?? (await getCoachProfile());
    const saved = await putCoachProfile({ ...withoutFixedMeals(current), enabled: true });
    setProfile(saved);
    void rereadFunctions(); // the consent changes the shared read
    setMode("on");
    setOptIn(false);
  }

  function onKey(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key !== "Enter" || e.shiftKey || !pointerFine()) return;
    if ((e.nativeEvent as { isComposing?: boolean }).isComposing) return;
    e.preventDefault();
    const body = text.trim();
    if ((body || photo) && !typing) void send(body, undefined, photo);
  }

  const title = w("chat.title");
  if (load.kind === "loading") {
    return (
      <section className="ch-root" data-state="loading" aria-busy="true" aria-label={title}>
        <p role="status" className="ui-sr">
          {t.status.loading}
        </p>
        <div className="ui-skel ch-skel ch-skel-l" />
        <div className="ui-skel ch-skel ch-skel-r" />
        <div className="ui-skel ch-skel ch-skel-l" />
      </section>
    );
  }
  if (load.kind === "error") {
    return (
      <section className="ch-root" data-state="error" aria-label={title}>
        <p className="ch-problem" role="alert">
          {loadError(load.error, w("chat.loadError"))}
        </p>
        <button type="button" className="wk-primary" onClick={retryLoad}>
          {w("chat.retry")}
        </button>
      </section>
    );
  }

  const shownWeek = planWeek ?? week;
  const today = todayOf(shownWeek, localToday(now));
  // The page's own list wins while docked; replies of this visit are added (one entry per id).
  const openProposals = [...(planWeek ? planWeek.proposals : (week?.proposals ?? [])), ...replyProposals].filter((p, i, all) => p.status === "OPEN" && all.findIndex((q) => q.id === p.id) === i);
  const entries = merge(openProposals);
  // D49: one card per proposal on screen. Docked, when the Week column shows the proposal's workout, the chat points at it.
  const inPlan = (p: CoachProposal) => embedded && !!planWeek && planWeek.view === "ACCEPTED" && planWeek.days.some((d) => d.date === p.workout.date);
  const dayLabel = (iso: string) => {
    const d = localToday(new Date(iso));
    return d === today ? w("day.today") : d === addDays(today, -1) ? w("chat.yesterday") : shortDay(d);
  };
  let lastDay = "";
  const rows: ReactNode[] = [];
  for (const m of messages) {
    const day = localToday(new Date(m.createdAt));
    if (day !== lastDay) {
      lastDay = day;
      rows.push(
        <h2 key={`d${day}${m.id}`} className="ch-day">
          {dayLabel(m.createdAt)}
        </h2>,
      );
    }
    const mine = m.role === "USER";
    rows.push(
      <div key={m.id} className={`ch-msg ${mine ? "ch-me" : "ch-coach"}`} data-role={m.role}>
        <div className="ch-bubble" id={`ch-msg-${m.id}`} tabIndex={-1}>
          <p className="ui-sr">{mine ? w("chat.you") : title}:</p>
          {mine && m.photo && <p className="ch-photo">{t.photo.words["photo.marker"]}</p>}
          <div className="ch-text">{m.toolLimit ? <p>{w("chat.toolLimit")}</p> : <ChatText text={m.text} />}</div>
        </div>
        {m.failedSend && (
          <p className="ch-fail" role="alert">
            {m.failedBusy ? w("error.MODEL_BUSY") : w("chat.failed")}{" "}
            <button type="button" className="wk-textbtn wk-flushr" disabled={typing} onClick={() => void send(m.text, m.id, m.retryPhoto)}>
              {w("chat.retry")}
            </button>
          </p>
        )}
      </div>,
    );
    if (!mine) {
      if (m.links.length > 0) rows.push(<CoachLinks key={`l${m.id}`} links={m.links} />);
      for (const card of m.actions) rows.push(<ActionCardView key={`a${card.id}`} card={card} reread={(c) => rereadCard(m.id, c.id)} />);
      for (const e of entries.filter((en) => m.proposalIds.includes(en.proposal.id))) {
        rows.push(
          <div key={`p${e.proposal.id}`} className="ch-prop">
            {e.result === null && inPlan(e.proposal) ? (
              <p className="ch-inplan">{w("chat.proposalInPlan")}</p>
            ) : (
              <ProposalCard
                entry={e}
                today={today}
                showDay
                talk={false}
                fallback={shownWeek?.accepted?.source === "FALLBACK"}
                fixed={shownWeek?.days.flatMap((d) => d.workouts).find((x2) => x2.id === e.proposal.workoutId)?.fixed}
                onDecide={decide}
                onWeek={(wk) => {
                  if (wk) {
                    setWeek(wk);
                    onWeek?.(wk);
                  }
                  onWeekChanged?.();
                }}
              />
            )}
          </div>,
        );
      }
    }
  }

  const providerName = shownWeek?.coach.providerName ?? null;
  const empty = messages.length === 0;
  const canType = mode === "on";
  const showSend = canType && (text.trim() !== "" || photo !== null) && !typing && !photoPreparing;

  return (
    <section className="ch-root" data-state="ready" data-embedded={embedded || undefined} aria-label={title}>
      <div className="ch-scroll">
        {embedded && <h2 className="ch-title">{title}</h2>}
        {hasMore && (
          <button type="button" className="wk-textbtn wk-flush ch-earlier" onClick={() => void older()}>
            {w("chat.earlier")}
          </button>
        )}
        {empty && (
          <div className="ch-empty">
            {profile && !profile.intakeDone ? (
              <>
                <h2 className="ch-intro-h">{w("chat.intro.title")}</h2>
                <p>{introKey ? t.onboarding.words[introKey] : w("chat.intro.body")}</p>
              </>
            ) : (
              <p>{emptyKey ? t.onboarding.words[emptyKey] : w("chat.empty")}</p>
            )}
          </div>
        )}
        <div className="ch-log" role="log" aria-live="polite" aria-label={w("chat.openLabel")}>
          {rows}
        </div>
        {(typing || opening) && (
          <p className="ch-typing" role="status">
            <span className="wk-spin" aria-hidden="true" />
            {w("chat.typing")}
          </p>
        )}
        <div ref={bottom} />
      </div>
      <div className="ch-foot">
        {mode === "off" && !optIn && (
          <div className="ch-state">
            <p className="ch-state-h">{w("chat.off")}</p>
            {/* V5-2 §15.6: what the coach does, three plain rows (the plan row only with Weekplan on, ADR 0033 E50) */}
            <p>{w("chat.off.lead")}</p>
            <ul className="ch-off-list">
              <li>{w("chat.off.note")}</li>
              <li>{w("chat.off.answers")}</li>
              {flags.week && <li>{w("chat.off.week")}</li>}
            </ul>
            <button type="button" className="wk-primary" onClick={() => setOptIn(true)}>
              {w("optin.title")}
            </button>
          </div>
        )}
        {mode === "off" && optIn && <OptIn providerName={providerName} onCancel={() => setOptIn(false)} onConfirm={turnOn} />}
        {mode === "notConfigured" && (
          <div className="ch-state">
            <p className="ch-state-h">{w("chat.notConfigured")}</p>
            <Link className="wk-link" href="/settings/coach">
              {w("chat.connect")}
              <Chevron />
            </Link>
          </div>
        )}
        {mode === "limit" && (
          <div className="ch-state">
            <p className="ch-state-h">{w("chat.limit")}</p>
          </div>
        )}
        {canType && (
          <form
            className="ch-composer"
            onSubmit={(e) => {
              e.preventDefault();
              const body = text.trim();
              if ((body || photo) && !typing) void send(body, undefined, photo);
            }}
          >
            <label className="ui-sr" htmlFor={embedded ? "ch-field-dock" : "ch-field"}>
              {x.messageField}
            </label>
            <textarea
              ref={field}
              id={embedded ? "ch-field-dock" : "ch-field"}
              rows={1}
              maxLength={MAX}
              value={text}
              placeholder={narrow ? w("chat.placeholderShort") : w("chat.placeholder")}
              onChange={(e) => setText(e.target.value)}
              onKeyDown={onKey}
            />
            <PhotoAttach
              photo={photo}
              onPhoto={(p) => {
                setPhoto(p);
                setPhotoError(null);
              }}
              onInvalid={() => setPhotoError("invalid")}
              disabled={typing}
              onPreparing={setPhotoPreparing}
            />
            <button type="submit" className="wk-primary ch-send" style={{ visibility: showSend ? "visible" : "hidden" }} disabled={!showSend} aria-hidden={!showSend || undefined} tabIndex={showSend ? 0 : -1}>
              {w("chat.send")}
            </button>
            {photoError && (
              <p className="ch-photo-err" role="alert">
                {t.photo.words[photoError === "invalid" ? "photo.invalid" : "photo.unsupported"]}
              </p>
            )}
            {text.length >= COUNT_FROM && <p className="ch-count">{w("chat.count", { n: text.length })}</p>}
          </form>
        )}
      </div>
    </section>
  );
}
