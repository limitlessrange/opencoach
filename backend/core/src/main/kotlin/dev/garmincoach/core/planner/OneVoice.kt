package dev.garmincoach.core.planner

import dev.garmincoach.core.call.CallLevel

/** ADR 0021 R43.1: how an open card stands to today's call. [AGREE] also covers a change that is not about effort. */
enum class OneVoiceKind { AGREE, ABOVE_CALL, EASIER_THAN_CALL }

/** ADR 0021 R43 (backlog B12): the pure judgement behind the one-voice count. */
object OneVoice {
    /**
     * Whether [proposal] (open, on [item] of today that is still PLANNED; choosing those is the caller's job) says something else
     * than the call [level] (the same `CallAssembler` call Vandaag shows). Null only when there is no call. The levels compare in
     * [CallLevel] order (HARD is GO).
     * - [OneVoiceKind.ABOVE_CALL]: the card asks more than the call allows.
     * - [OneVoiceKind.EASIER_THAN_CALL]: the card makes easier a session the call already allows ("train hard" next to "make it easier").
     * - else [OneVoiceKind.AGREE]: a change of time, kind or minutes only is not about effort.
     */
    fun judge(level: CallLevel?, item: PlanWorkout, proposal: Proposal): OneVoiceKind? {
        if (level == null) return null
        val after = if (proposal.change.rest) Intensity.REST else proposal.change.intensity ?: item.intensity
        return when {
            after.toCallLevel() > level -> OneVoiceKind.ABOVE_CALL
            after < item.intensity && item.intensity.toCallLevel() <= level -> OneVoiceKind.EASIER_THAN_CALL
            else -> OneVoiceKind.AGREE
        }
    }
}
