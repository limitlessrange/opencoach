package dev.opencoach.core.coach

import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.InvalidBodyEntryException
import dev.opencoach.core.body.NoFollowUpException
import dev.opencoach.core.builder.FocusStatus
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.InvalidCheckinException
import dev.opencoach.core.builder.InvalidWorkoutException
import dev.opencoach.core.builder.WorkoutMissingException
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.food.EntryCommand
import dev.opencoach.core.food.FoodEntryNotFoundException
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.journal.InvalidJournalEntryException
import dev.opencoach.core.journal.JournalDayRef
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.notify.ActivityNotFoundException
import dev.opencoach.core.notify.FeelClosedException
import dev.opencoach.core.notify.InvalidFeelException
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.planner.OccurrenceService
import dev.opencoach.core.planner.PlanStatus
import dev.opencoach.core.planner.PlannerError
import dev.opencoach.core.planner.PlannerException
import dev.opencoach.core.planner.WeekPlannerService
import dev.opencoach.core.port.BackgroundWork
import dev.opencoach.core.port.WeekPlanRepository
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.InvalidFoodSourceException
import dev.opencoach.core.food.InvalidNutritionException
import dev.opencoach.core.food.NutritionCandidate
import dev.opencoach.core.food.NutritionOrigin
import dev.opencoach.core.food.NutritionValidator
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FixedMeal
import dev.opencoach.core.planner.FixedMeals
import dev.opencoach.core.planner.InvalidProfileException
import dev.opencoach.core.planner.ProfileFields
import dev.opencoach.core.port.CoachActionRepository
import dev.opencoach.core.port.CoachProfileRepository
import dev.opencoach.core.port.FocusRepository
import dev.opencoach.core.port.NestedTransaction
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/** The outcome of a tap (ADR 0025 section 5). The adapter maps it to 200, 404, 409 or 422. */
sealed interface ActionOutcome {
    /** 200: the card is DONE (accept) or DISMISSED (dismiss). */
    data class Decided(val card: ActionCard) : ActionOutcome

    /** 404 `ACTION_NOT_FOUND`: no such card, or another user's. */
    data object NotFound : ActionOutcome

    /** 409 `ACTION_CLOSED`: the card is not OPEN any more. */
    data object Closed : ActionOutcome

    /** 422 `ACTION_INVALID`: the app's own service rejects it now; the card is FAILED and nothing changed. */
    data class Invalid(val card: ActionCard) : ActionOutcome
}

/**
 * Runs and dismisses coach action cards (ADR 0025 sections 2 and 5). The caller wraps each call in ONE transaction (the row
 * lock of [CoachActionRepository.lock] lasts until it ends), so a second tap waits and then finds the card closed (409), and
 * the entries of a FOOD_LOG card are written all or none. A FAILED outcome is not an exception on purpose: the transaction
 * commits the FAILED status.
 *
 * FOOD_LOG goes through [FoodService.add] (source ESTIMATE, ADR 0022 section 7 POST semantics, S1); PROFILE through the
 * targeted profile patch (ADR 0021 R29.1: only the card's fields, never `enabled`).
 */
class CoachActionService(
    private val actions: CoachActionRepository,
    private val food: FoodService,
    private val profiles: CoachProfileRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    /** The execution runs in a savepoint rolled back on failure, before the card turns FAILED (ADR 0025 A6). */
    private val nested: NestedTransaction,
    /** ADR 0026: what the workout and focus cards execute; null = this server has no workout builder (such a card is FAILED). */
    private val builder: WorkoutService? = null,
    private val focuses: FocusRepository? = null,
    /** ADR 0025 A10: what the CHECKIN and BODY_SPOT cards save through (the same services as `PUT /api/checkin/today` and `PUT /api/body/today/{part}`); null = such a card is FAILED. */
    private val checkins: CheckinService? = null,
    private val body: BodyService? = null,
    /** ADR 0025 A11: what the JOURNAL, WORKOUT_STATUS and WEEK_DRAFT cards execute (the Dagboek's PUT, the Week's PATCH and `POST /api/week/draft`); null = such a card is FAILED. */
    private val journal: JournalService? = null,
    private val planner: WeekPlannerService? = null,
    private val plans: WeekPlanRepository? = null,
    /** Runs the draft's generation after the tap's transaction committed (the app's coach executor); a draft card is FAILED without it. */
    private val background: BackgroundWork? = null,
    /** ADR 0025 A15: what a WORKOUT_STATUS card for a session without a plan row and a WORKOUT_NEW card with a schedule execute; null = such a card is FAILED. */
    private val occurrences: OccurrenceService? = null,
    /** ADR 0025 A24: what a FEEL card saves through (`saveFeel`, the workout screen's rules); null = such a card is FAILED. */
    private val notifications: NotificationService? = null,
) {
    fun accept(userId: UserId, id: Long): ActionOutcome {
        val action = actions.lock(userId, id) ?: return ActionOutcome.NotFound
        if (action.status != ActionStatus.OPEN) return ActionOutcome.Closed
        val now = clock.instant()
        var nothingNew = false
        var draftPlanId: Long? = null
        val error = try {
            nested.run {
                when (val p = action.payload) {
                    is FoodLogPayload -> logFood(userId, p)
                    is ProfilePayload -> saveProfile(userId, p, now)
                    is FixedMealPayload -> saveFixedMeal(userId, p, now)
                    is FocusPayload -> builder().setFocus(userId, p.topic, p.conclusion, p.reviewOn, action.id)
                    is WorkoutNewPayload -> createWorkout(userId, action, p)
                    is WorkoutChangePayload -> builder().change(userId, p.workoutId, p.newName, p.minutes, p.steps)
                    is WorkoutSchedulePayload -> builder().schedule(userId, p.workoutId, p.weekdays, p.start, p.intensity)
                    is FocusClosePayload -> builder().closeFocus(userId, p.focusId, p.outcome)
                    is CheckinPayload -> nothingNew = !saveCheckin(userId, p)
                    is BodySpotPayload -> body().putRating(userId, p.part, p.spotKind, p.severity)
                    is JournalPayload -> nothingNew = !saveJournal(userId, p, now)
                    is WorkoutStatusPayload -> nothingNew = !setWorkoutStatus(userId, p, now)
                    is FoodEditPayload -> editFood(userId, p)
                    is FoodDeletePayload -> deleteFood(userId, p)
                    is WeekDraftPayload -> draftPlanId = startDraft(userId, p)
                    is FeelPayload -> nothingNew = !saveFeel(userId, p)
                }
            }
            null
        } catch (_: InvalidJournalEntryException) {
            INVALID
        } catch (_: PlannerException) {
            INVALID
        } catch (_: FoodEntryNotFoundException) {
            INVALID
        } catch (_: InvalidCheckinException) {
            INVALID
        } catch (_: InvalidBodyEntryException) {
            INVALID
        } catch (_: NoFollowUpException) {
            INVALID
        } catch (_: InvalidWorkoutException) {
            INVALID
        } catch (_: WorkoutMissingException) {
            INVALID
        } catch (_: InvalidNutritionException) {
            INVALID
        } catch (_: InvalidFoodSourceException) {
            INVALID
        } catch (_: InvalidProfileException) {
            INVALID
        } catch (_: FeelClosedException) {
            INVALID
        } catch (_: ActivityNotFoundException) {
            INVALID
        } catch (_: InvalidFeelException) {
            INVALID
        } catch (_: IllegalArgumentException) { // also NumberFormatException and a bad enum name
            INVALID
        } catch (_: ArithmeticException) {
            INVALID
        } catch (_: DateTimeException) {
            INVALID
        }
        val status = if (error == null) ActionStatus.DONE else ActionStatus.FAILED
        // A10.6: a CHECKIN tap that skipped every line is DONE with the marker NOTHING_NEW (the card then says so, also when it is read later).
        val code = error ?: if (nothingNew) ActionCards.NOTHING_NEW else null
        actions.decide(userId, id, status, code, now)
        // ADR 0025 A11: the draft is generated on the coach executor, queued only now that the plan row exists (the app runs it after the commit).
        draftPlanId?.let { plan -> background?.later(userId, "week draft") { planner?.generate(userId, plan) } }
        val card = card(action.copy(status = status, decidedAt = now, errorCode = code), userId)
        return if (error == null) ActionOutcome.Decided(card) else ActionOutcome.Invalid(card)
    }

    fun dismiss(userId: UserId, id: Long): ActionOutcome {
        val action = actions.lock(userId, id) ?: return ActionOutcome.NotFound
        if (action.status != ActionStatus.OPEN) return ActionOutcome.Closed
        val now = clock.instant()
        actions.decide(userId, id, ActionStatus.DISMISSED, null, now)
        return ActionOutcome.Decided(card(action.copy(status = ActionStatus.DISMISSED, decidedAt = now), userId))
    }

    /** Every item is checked by S1 first, so that nothing is written when one of them would be refused half way. */
    private fun logFood(userId: UserId, p: FoodLogPayload) {
        if (p.items.isEmpty()) throw InvalidFoodSourceException()
        for (i in p.items) {
            NutritionValidator.check(NutritionCandidate(i.name, i.amount, i.unit, i.kcal, i.proteinG, i.carbsG, i.fatG, i.alcoholG), NutritionOrigin.ENTERED).violation
                ?.let { throw InvalidNutritionException(it.field) }
        }
        for (i in p.items) {
            food.add(
                userId,
                EntryCommand(
                    date = p.date, slot = p.slot, source = FoodSource.ESTIMATE, name = i.name, amount = i.amount, unit = i.unit,
                    kcal = i.kcal, proteinG = i.proteinG, carbsG = i.carbsG, fatG = i.fatG, alcoholG = i.alcoholG,
                    portion = i.portion, count = i.count, // ADR 0030: the entry counts the portion and teaches its grams
                    micros = i.micros, // ADR 0041: the card's micros go on as the estimate's (the service bounds them again)
                    nova = i.nova, // ADR 0042 N9: the card's group goes on as the estimate's (the service cleans it again)
                ),
            )
        }
    }

    private fun saveProfile(userId: UserId, p: ProfilePayload, now: java.time.Instant) {
        val stored = profiles.find(userId)
        var updated: CoachProfile = stored ?: CoachProfile()
        for (c in p.changes) updated = ProfileFields.apply(updated, c.field, c.value)
        updated.validated()
        val fields = p.changes.map { it.field }.toSet()
        if (stored == null) profiles.save(userId, updated, now) else profiles.patch(userId, updated, fields, now)
    }

    /**
     * ADR 0025 A9: adds the meal to the person's fixed meals, replacing the one of the same slot with overlapping weekdays, as the
     * profile is NOW (a list edited meanwhile is not overwritten, only this meal is put in). Only `fixedMeals` is written.
     */
    private fun saveFixedMeal(userId: UserId, p: FixedMealPayload, now: Instant) {
        val stored = profiles.find(userId)
        val base = stored ?: CoachProfile()
        val today = now.atZone(zone).toLocalDate()
        val meals = FixedMeals.stampMadeFrom(
            FixedMeals.withIds(FixedMeals.with(base.fixedMeals, FixedMeal("", p.slot, p.name, p.weekdays, p.items))), base.fixedMeals, today,
        ) { food.holdsEntries(userId, today, it) }
        val updated = base.copy(fixedMeals = meals).validated()
        if (stored == null) profiles.save(userId, updated, now) else profiles.patch(userId, updated, setOf("fixedMeals"), now)
        p.fillDate?.let { food.fillMicros(userId, it, p.slot, p.items) } // ADR 0041 V18: what the card said it also does
    }

    /**
     * ADR 0025 A11: the Dagboek's PUT for the card's day, which must still be today or yesterday. False (nothing new) when the same item
     * with the same time and parts is already logged that day.
     */
    private fun saveJournal(userId: UserId, p: JournalPayload, now: Instant): Boolean {
        val service = journal ?: throw IllegalArgumentException("no journal service")
        val today = now.atZone(zone).toLocalDate() // the tap's one clock read resolves the day (ADR 0025 A13 e)
        val ref = when (p.date) {
            today -> JournalDayRef.TODAY
            today.minusDays(1) -> JournalDayRef.YESTERDAY
            else -> throw IllegalArgumentException("the day has moved on")
        }
        // A13 c: a card without a time or parts keeps what is logged for that item and day; a card that adds nothing is "nothing new".
        val logged = service.entriesOn(userId, p.date).firstOrNull { it.item == p.item }
        val time = p.time ?: logged?.time
        val parts = p.parts.ifEmpty { logged?.parts.orEmpty() }
        if (logged != null && logged.time == time && logged.parts == parts) return false
        service.put(userId, now, ref, p.item, time, parts)
        return true
    }

    /** WORKOUT_NEW; with a schedule (ADR 0025 A15) the same tap also puts the new workout in the week (one transaction: both or neither). */
    private fun createWorkout(userId: UserId, action: CoachAction, p: WorkoutNewPayload) {
        val created = builder().create(userId, p.name, p.workoutKind, p.minutes, p.steps, p.focusId ?: turnFocus(userId, action, p))
        val schedule = p.schedule ?: return
        (occurrences ?: throw IllegalArgumentException("no occurrences")).scheduleExtra(userId, schedule.date, schedule.time, created)
    }

    /** ADR 0025 A11: the Week's PATCH; false (nothing new) when the workout already has that status. FAILED when its date or title changed since the card (A13 d). */
    private fun setWorkoutStatus(userId: UserId, p: WorkoutStatusPayload, now: Instant): Boolean {
        if (p.occurrenceId != null) {
            // ADR 0025 A15: a session that is not a plan row (the Week's PATCH on /week/occurrences/{id}); the same re-checks as below.
            val service = occurrences ?: throw IllegalArgumentException("no occurrences")
            val current = service.find(userId, p.occurrenceId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
            if (current.date > now.atZone(zone).toLocalDate()) throw IllegalArgumentException("not yet")
            if (current.date != p.date || current.title != p.title) throw IllegalArgumentException("the session has changed")
            if (current.status == p.status) return false
            service.setStatus(userId, p.occurrenceId, p.status)
            return true
        }
        val workoutId = p.workoutId ?: throw IllegalArgumentException("no workout")
        val stored = (plans ?: throw IllegalArgumentException("no plans")).workout(userId, workoutId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        if (stored.planStatus != PlanStatus.ACCEPTED) throw PlannerException(PlannerError.NOT_ACCEPTED)
        if (stored.workout.date > now.atZone(zone).toLocalDate()) throw IllegalArgumentException("not yet")
        if (stored.workout.date != p.date || stored.workout.title != p.title) throw IllegalArgumentException("the workout has changed")
        if (stored.workout.status == p.status) return false
        (planner ?: throw IllegalArgumentException("no planner")).setWorkoutStatus(userId, workoutId, p.status)
        return true
    }

    /**
     * ADR 0025 A24.2: the label through [NotificationService.saveFeel] with `noteSent = false`: a note the person wrote on the workout screen
     * is kept and none is ever written (ADR 0021 R42.3). Order (A24.2): first the activity and its window (gone, or closed at tap time, throws:
     * the card is FAILED, also when the same label is stored), then False (nothing new) when that label is already stored; another label is replaced.
     */
    private fun saveFeel(userId: UserId, p: FeelPayload): Boolean {
        val service = notifications ?: run {
            log.warn("A FEEL card was tapped but this service has no notification service; the card is FAILED")
            throw IllegalArgumentException("no notification service")
        }
        service.requireOpenFeelWindow(userId, p.activityId)
        if (service.feel(userId, p.activityId)?.feel == p.feel) return false
        service.saveFeel(userId, p.activityId, p.feel, note = null, noteSent = false)
        return true
    }

    /** The entry as the card saw it, or [IllegalArgumentException] (FAILED) when it is gone or has changed since. */
    private fun unchangedEntry(userId: UserId, id: Long, before: FoodSnapshot) {
        // The row is locked for the rest of the tap's transaction (A13 b): a concurrent edit waits and is never lost.
        val entry = food.entry(userId, id, forUpdate = true) ?: throw FoodEntryNotFoundException()
        if (FoodSnapshot.of(entry) != before) throw IllegalArgumentException("the entry has changed")
    }

    /**
     * ADR 0025 A11: the food entry PATCH (S1 in the service), only on the entry the card showed. A13 a: what is stored must be the card's
     * "Wordt" (a recipe or product whose nutrition changed meanwhile is FAILED; the savepoint rolls the update back).
     */
    private fun editFood(userId: UserId, p: FoodEditPayload) {
        unchangedEntry(userId, p.entryId, p.before)
        val patch = p.patch
        val stored = food.update(
            userId, p.entryId,
            EntryCommand(slot = patch.slot, amount = patch.amount, unit = patch.unit, kcal = patch.kcal, proteinG = patch.proteinG, carbsG = patch.carbsG, fatG = patch.fatG, alcoholG = patch.alcoholG),
        )
        if (FoodSnapshot.of(stored) != p.after) throw IllegalArgumentException("the result is not what the card showed")
    }

    /** ADR 0025 A11: the food entry DELETE, only of the entry the card showed. */
    private fun deleteFood(userId: UserId, p: FoodDeletePayload) {
        unchangedEntry(userId, p.entryId, p.before)
        food.delete(userId, p.entryId)
    }

    /** ADR 0025 A11: `POST /api/week/draft` semantics (the language is not touched); returns the GENERATING plan to generate. */
    private fun startDraft(userId: UserId, p: WeekDraftPayload): Long {
        if (background == null) throw IllegalArgumentException("no background work")
        return (planner ?: throw IllegalArgumentException("no planner")).startDraft(userId, p.weekStart, null)
    }

    private fun builder(): WorkoutService = builder ?: throw IllegalArgumentException("no workout builder")

    private fun body(): BodyService = body ?: throw IllegalArgumentException("no body service")

    /**
     * ADR 0025 A10.3: the energy through the check-in service (when no check-in exists meanwhile), each answer through the body
     * follow-up service (when that part's follow-up is still due, i.e. not answered meanwhile in the app); a line that is not due any
     * more is skipped and the rest saved. Both services validate as their own endpoints do; the check-in's save also triggers the
     * advice update (`onSaved`), and the answers change what the status and Today read.
     */
    private fun saveCheckin(userId: UserId, p: CheckinPayload): Boolean {
        val checkins = checkins ?: throw IllegalArgumentException("no check-in service")
        var saved = false
        p.energy?.let {
            if (checkins.find(userId, checkins.today()) == null) {
                checkins.saveToday(userId, it)
                saved = true
            }
        }
        if (p.spots.isEmpty()) return saved
        val due = body().body(userId).followUps.map { it.part }.toSet()
        for (spot in p.spots) {
            if (spot.part in due) {
                body().putAnswer(userId, spot.part, spot.answer)
                saved = true
            }
        }
        return saved
    }

    /**
     * A workout card made in the same turn as a FOCUS card (the focus had no id yet): the focus that card made, when it was tapped
     * before this one. Null otherwise (the workout is then saved without a focus).
     */
    private fun turnFocus(userId: UserId, action: CoachAction, p: WorkoutNewPayload): Long? {
        if (!p.withTurnFocus) return null
        val repository = focuses ?: return null
        val sibling = actions.forMessages(userId, listOf(action.messageId))[action.messageId].orEmpty()
            .firstOrNull { it.kind == ActionKind.FOCUS && it.status == ActionStatus.DONE } ?: return null
        return repository.byAction(userId, sibling.id)?.takeIf { it.status == FocusStatus.ACTIVE }?.id // not a focus closed between the two taps
    }

    private fun card(action: CoachAction, userId: UserId): ActionCard {
        val language = profiles.find(userId)?.language ?: "nl"
        return ActionCards.render(action, language, clock.instant().atZone(zone).toLocalDate())
    }

    private companion object {
        const val INVALID = "INVALID"
        val log: org.slf4j.Logger = org.slf4j.LoggerFactory.getLogger(CoachActionService::class.java)
    }
}
