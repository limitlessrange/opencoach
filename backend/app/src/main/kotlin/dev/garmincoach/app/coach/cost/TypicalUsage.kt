package dev.garmincoach.app.coach.cost

import dev.garmincoach.core.coach.port.ModelPurpose

/** One purpose's typical month (ADR 0043 section 4, C7): [calls] a month, tokens per call. */
data class TypicalCall(val calls: Int, val inputTokens: Long, val outputTokens: Long)

/**
 * The typical use of one active person with the coach on, per month (ADR 0043 C7; tokens about chars / 4 of the prompts; output includes
 * low-effort thinking). Also the tokens a recorded call without counts costs. DRAFT_WEEK and REPAIR_WEEK share one row (6 calls together).
 */
object TypicalUsage {
    private val WEEK = TypicalCall(6, 10_000, 4_000)

    val PER_PURPOSE: Map<ModelPurpose, TypicalCall> = mapOf(
        ModelPurpose.CHAT to TypicalCall(150, 12_000, 400),
        ModelPurpose.DAILY_NOTE to TypicalCall(100, 5_000, 400),
        ModelPurpose.ESTIMATE_FOOD to TypicalCall(90, 3_000, 1_000),
        ModelPurpose.ADJUST to TypicalCall(8, 9_000, 2_000),
        ModelPurpose.DRAFT_WEEK to WEEK,
        ModelPurpose.REPAIR_WEEK to WEEK,
    )

    /** The month's rows, the week row once. */
    val MONTH: List<TypicalCall> = listOf(
        PER_PURPOSE.getValue(ModelPurpose.CHAT), PER_PURPOSE.getValue(ModelPurpose.DAILY_NOTE), PER_PURPOSE.getValue(ModelPurpose.ESTIMATE_FOOD),
        WEEK, PER_PURPOSE.getValue(ModelPurpose.ADJUST),
    )
}
