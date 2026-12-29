package dev.opencoach.core.onboarding

import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.OnboardingRepository
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.Instant

/** What `GET /api/onboarding` shows (ADR 0033 section 9): [show] is true exactly while the flow is not completed. */
data class OnboardingView(val show: Boolean, val step: OnboardingStep, val completedAt: Instant?, val completedVia: CompletedVia?)

/**
 * The flow's server state (ADR 0033 section 2): the step the person is on and how it ended. Progress lives on the server only; every call
 * names the user. Moments that fix the functions (section 3.2): step FUNCTIONS and finish, both through [FunctionsService.fix].
 */
class OnboardingService(
    private val onboarding: OnboardingRepository,
    private val functions: FunctionsService,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    /** No row: not started, WELCOME. */
    fun view(userId: UserId): OnboardingView {
        val row = onboarding.find(userId) ?: return OnboardingView(show = true, OnboardingStep.WELCOME, null, null)
        return OnboardingView(show = !row.completed, row.step, row.completedAt, row.completedVia)
    }

    /** Writes the step the person is on (back navigation too). FUNCTIONS fixes the functions. After completion the step is ignored. */
    fun saveStep(userId: UserId, step: OnboardingStep): OnboardingView {
        if (onboarding.find(userId)?.completed != true) {
            transactions.run {
                if (step == OnboardingStep.FUNCTIONS) functions.fix(userId)
                onboarding.saveStep(userId, step, clock.instant())
            }
        }
        return view(userId)
    }

    /**
     * ADR 0033 section 2.1: a user `AuthBootstrap` creates never sees the flow: a completed EXISTING row and all functions on. Idempotent, and
     * called at every start: a user that has a row, also one halfway through the flow, keeps it as it is.
     */
    fun markExisting(userId: UserId) {
        transactions.run {
            if (onboarding.find(userId) != null) return@run
            functions.fixExisting(userId)
            onboarding.finish(userId, CompletedVia.EXISTING, clock.instant())
        }
    }

    /** Ends the flow: fixes the functions, step COACH for DONE and LATER (ruling E16). Idempotent: the first `completedAt` and `completedVia` stay. */
    fun finish(userId: UserId, via: CompletedVia): OnboardingView {
        require(via != CompletedVia.EXISTING) { "EXISTING is written by the migration and the bootstrap only" }
        transactions.run {
            functions.fix(userId)
            onboarding.finish(userId, via, clock.instant())
        }
        return view(userId)
    }
}
