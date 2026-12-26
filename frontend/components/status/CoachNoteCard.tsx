"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { CoachIcon } from "@/components/ui/Icons";
import { nb } from "@/lib/food";
import { localTime } from "@/lib/status";
import { NoteFeel } from "./NoteFeel";
import type { ShownNote } from "./useCoachNote";
import "./coach-note.css";

/** Where "Reageer" goes: the Coach page with the composer focused (CoachPage reads `focus=composer`). */
export const NOTE_REPLY_HREF = "/coach?focus=composer";

/**
 * ADR 0028 section 3 / ADR 0027 section 6 (amendment N7): the coach's note, below Even checken on a phone and at the top of the
 * right column on a wide window; never above the verdict. Eyebrow, the text in full (no
 * truncation), a quiet link to the composer. The note and its eyebrow are one paragraph, so it reads
 * "Van je coach: text"; then the reply link, and before it the two answers when the note asks how a workout went (`feelAsk`, N8).
 */
export function CoachNoteCard({ text, writtenAt = null, feelAsk = null, answer = null, onAnswer = () => {} }: Pick<ShownNote, "text"> & Partial<ShownNote>) {
  const { common } = useT();
  const time = localTime(writtenAt); // V5-2 §15.6: "Van je coach · 06:40" when the server says when it was written
  return (
    <section className="cn-card" data-testid="coach-note">
      <p className="cn-body">
        <span className="cn-eyebrow">
          <CoachIcon className="cn-ic" />
          {common.note.title}
          {time !== null && nb(` · ${time}`)}
        </span>
        <span className="ui-sr">: </span>
        <span className="cn-text">{text}</span>
      </p>
      {feelAsk !== null && <NoteFeel key={feelAsk} activityId={feelAsk} answer={answer} onAnswer={onAnswer} />}
      <Link className="cn-reply" href={NOTE_REPLY_HREF}>
        {common.note.reply}
        <span aria-hidden="true">{" ›"}</span>
      </Link>
    </section>
  );
}
