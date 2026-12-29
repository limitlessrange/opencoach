package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.connection.ConnectionErrorCode
import dev.opencoach.app.connection.ConnectionException
import dev.opencoach.app.integrations.IntegrationError
import dev.opencoach.app.integrations.IntegrationException
import dev.opencoach.core.builder.InvalidWorkoutException
import dev.opencoach.core.builder.WorkoutMissingException
import dev.opencoach.core.body.InvalidBodyEntryException
import dev.opencoach.core.calendar.InvalidIntervalsException
import dev.opencoach.core.body.NoBodyEntryException
import dev.opencoach.core.body.NoFollowUpException
import dev.opencoach.core.checkin.InvalidCheckinException
import dev.opencoach.core.feedback.FeedbackError
import dev.opencoach.core.feedback.FeedbackException
import dev.opencoach.core.food.BarcodeTakenException
import dev.opencoach.core.food.CopyStaleException
import dev.opencoach.core.food.InvalidSavedMealRequestException
import dev.opencoach.core.food.SavedMealLimitException
import dev.opencoach.core.food.SavedMealNameTakenException
import dev.opencoach.core.food.SavedMealNotFoundException
import dev.opencoach.core.food.SavedMealStaleException
import dev.opencoach.core.food.OwnProductLimitException
import dev.opencoach.core.food.OwnProductNotFoundException
import dev.opencoach.core.food.EstimateError
import dev.opencoach.core.food.EstimateException
import dev.opencoach.core.food.FoodEntryNotFoundException
import dev.opencoach.core.food.MealNotFoundException
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.InvalidCopyDateException
import dev.opencoach.core.food.InvalidFoodQueryException
import dev.opencoach.core.food.InvalidFoodSourceException
import dev.opencoach.core.food.InvalidNutritionException
import dev.opencoach.core.food.MacroEstimateError
import dev.opencoach.core.food.MacroEstimateException
import dev.opencoach.core.journal.InvalidJournalEntryException
import dev.opencoach.core.chat.ChatError
import dev.opencoach.core.chat.ChatException
import dev.opencoach.core.profile.InvalidProfileException
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.journal.NoJournalEntryException
import dev.opencoach.core.journal.NoMomentException
import dev.opencoach.core.status.InvalidPartException
import dev.opencoach.core.strength.InvalidSettingsException
import dev.opencoach.core.strength.NoAdviceException
import dev.opencoach.core.strength.PinLimitException
import dev.opencoach.core.strength.UnknownExerciseException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

/**
 * Renders Spring MVC errors (bad parameter types, [org.springframework.web.server.ResponseStatusException], ...)
 * as RFC 9457 `application/problem+json`, and any other exception as a generic 500 problem without details.
 */
@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {

    /** Error codes of ADR 0002 section 5. The detail is fixed text, never request data. */
    @ExceptionHandler(ConnectionException::class)
    fun handleConnection(e: ConnectionException): ProblemDetail {
        val status = when (e.code) {
            ConnectionErrorCode.INVALID_FORMAT -> HttpStatus.BAD_REQUEST
            ConnectionErrorCode.MANAGED_BY_ENVIRONMENT -> HttpStatus.CONFLICT
            ConnectionErrorCode.KEY_REJECTED -> HttpStatus.UNPROCESSABLE_CONTENT
            ConnectionErrorCode.GARMIN_UNREACHABLE -> HttpStatus.BAD_GATEWAY
        }
        return problem(status, e.message.orEmpty(), e.code.name)
    }

    /** ADR 0021 section 9: fixed texts, never a link or a token. */
    @ExceptionHandler(IntegrationException::class)
    fun handleIntegration(e: IntegrationException): ProblemDetail {
        val status = when (e.error) {
            IntegrationError.SECRETS_KEY_MISSING -> HttpStatus.SERVICE_UNAVAILABLE
            IntegrationError.INVALID_URL, IntegrationError.INVALID_FORMAT -> HttpStatus.BAD_REQUEST
            IntegrationError.TOO_MANY_FEEDS, IntegrationError.TOO_MANY_DEVICES, IntegrationError.ENV_MANAGED -> HttpStatus.CONFLICT
            IntegrationError.MEALIE_TOKEN_REJECTED, IntegrationError.COACH_KEY_REJECTED -> HttpStatus.UNPROCESSABLE_CONTENT
            IntegrationError.MEALIE_UNREACHABLE, IntegrationError.COACH_UNREACHABLE -> HttpStatus.BAD_GATEWAY
            IntegrationError.FEED_NOT_FOUND -> HttpStatus.NOT_FOUND
            IntegrationError.DEVICE_REMOVED -> HttpStatus.GONE
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    /** ADR 0033 sections 5 and 9: a key is stored, so the answer (and manual entry) is closed. Fixed text. */
    @ExceptionHandler(dev.opencoach.core.garmin.GarminConnectedException::class)
    fun handleGarminConnected(): ProblemDetail = problem(HttpStatus.CONFLICT, "A Garmin is connected", "GARMIN_CONNECTED")

    /** ADR 0034 sections 1.1, 2.1, 9: no current consent stored. Fixed text. */
    @ExceptionHandler(dev.opencoach.core.energy.EnergyConsentRequiredException::class)
    fun handleEnergyConsentRequired(): ProblemDetail = problem(HttpStatus.CONFLICT, "Energie needs your consent first", "ENERGY_CONSENT_REQUIRED")

    /** ADR 0034 section 2.1: a stale client. Fixed text, the sent version is not echoed. */
    @ExceptionHandler(dev.opencoach.core.energy.ConsentVersionMismatchException::class)
    fun handleConsentVersionMismatch(): ProblemDetail = problem(HttpStatus.BAD_REQUEST, "This is not the current consent version", "CONSENT_VERSION_MISMATCH")

    /** ADR 0034 section 9: `field` is heartRateMedication | threshold; fixed text, never the value. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidEnergySettingsException::class)
    fun handleInvalidEnergySettings(e: dev.opencoach.core.energy.InvalidEnergySettingsException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The Energie settings have a value that is out of range", "ENERGY_SETTINGS_INVALID").also { it.setProperty("field", e.field) }

    /** ADR 0034 section 9: `field` is largeText | startScreen | colourMode | accent; fixed text, never the value. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidDisplayException::class)
    fun handleInvalidDisplay(e: dev.opencoach.core.energy.InvalidDisplayException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The display settings have a value that is out of range", "DISPLAY_INVALID").also { it.setProperty("field", e.field) }

    /** ADR 0034 section 9: the start screen Energie while Energie is off. */
    @ExceptionHandler(dev.opencoach.core.energy.EnergyOffException::class)
    fun handleEnergyOff(): ProblemDetail = problem(HttpStatus.CONFLICT, "Energie is off", "ENERGY_OFF")

    /** ADR 0034 section 9: `field` is name | icon; fixed text, never the value or the name. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidCategoryException::class)
    fun handleInvalidCategory(e: dev.opencoach.core.energy.InvalidCategoryException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The category has a value that is out of range", "CATEGORY_INVALID").also { it.setProperty("field", e.field) }

    @ExceptionHandler(dev.opencoach.core.energy.CategoryLimitException::class)
    fun handleCategoryLimit(): ProblemDetail = problem(HttpStatus.CONFLICT, "There are already five own categories", "CATEGORY_LIMIT")

    @ExceptionHandler(dev.opencoach.core.energy.CategoryExistsException::class)
    fun handleCategoryExists(): ProblemDetail = problem(HttpStatus.CONFLICT, "An own category with this name exists", "CATEGORY_EXISTS")

    /** ADR 0034 section 9 and ADR 0019 U10: no such category, also another person's. */
    @ExceptionHandler(dev.opencoach.core.energy.CategoryNotFoundException::class)
    fun handleCategoryNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such category", "CATEGORY_NOT_FOUND")

    /** ADR 0034 section 9: `field` is category | ownCategory | at | minutes; fixed text, never the value. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidMomentException::class)
    fun handleInvalidMoment(e: dev.opencoach.core.energy.InvalidMomentException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The moment has a value that is out of range", "MOMENT_INVALID").also { it.setProperty("field", e.field) }

    /** ADR 0035 section 5.3: `field` is date | item | answer | overLimit; fixed text, never the value. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidBatteryException::class)
    fun handleInvalidBattery(e: dev.opencoach.core.energy.InvalidBatteryException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The batteries have a value that is out of range", "BATTERY_INVALID").also { it.setProperty("field", e.field) }

    /** ADR 0035 section 12.6: `field` is date | state | part | number; fixed text, never the value. */
    @ExceptionHandler(dev.opencoach.core.energy.InvalidExerciseException::class)
    fun handleInvalidExercise(e: dev.opencoach.core.energy.InvalidExerciseException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The exercise has a value that is out of range", "EXERCISE_INVALID").also { it.setProperty("field", e.field) }

    /** ADR 0035 section 12.6: nothing is served now, or its part is another; no `field`. */
    @ExceptionHandler(dev.opencoach.core.energy.ExerciseGoneException::class)
    fun handleExerciseGone(): ProblemDetail = problem(HttpStatus.CONFLICT, "That is no longer offered", "EXERCISE_GONE")

    /** ADR 0035 section 5.4: the old check endpoints are retired; no `field`. */
    @ExceptionHandler(CheckRetiredException::class)
    fun handleCheckRetired(): ProblemDetail = problem(HttpStatus.GONE, "The daily check has been replaced", "CHECK_RETIRED")

    /** ADR 0033 section 9: `field` is date | kind | minutes | intensity | distanceKm | title | planItem; fixed text, never the value or the title. */
    @ExceptionHandler(dev.opencoach.core.workout.InvalidManualWorkoutException::class)
    fun handleInvalidManualWorkout(e: dev.opencoach.core.workout.InvalidManualWorkoutException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The workout has a value that is out of range", "WORKOUT_INVALID").also { it.setProperty("field", e.field.wire) }

    /** ADR 0033 section 9 and ADR 0019 U10: no such workout, also another user's. */
    @ExceptionHandler(dev.opencoach.core.workout.ManualWorkoutNotFoundException::class)
    fun handleManualWorkoutNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such workout", "MANUAL_WORKOUT_NOT_FOUND")

    /** ADR 0023 section 5: `field` is window | count | interval | label; fixed text, never a value of the push. */
    @ExceptionHandler(InvalidIntervalsException::class)
    fun handleInvalidIntervals(e: InvalidIntervalsException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The calendar push has a value that is out of range", "INVALID_INTERVALS").also { it.setProperty("field", e.field.wire) }

    /** ADR 0021 section 9: fixed texts, the code is the enum name. Another user's ids answer exactly like unknown ids (404). */
    @ExceptionHandler(PlannerException::class)
    fun handlePlanner(e: PlannerException): ProblemDetail {
        val status = when (e.error) {
            PlannerError.DRAFT_EXISTS, PlannerError.NOT_A_DRAFT, PlannerError.NOT_ACCEPTED, PlannerError.PROPOSAL_CLOSED, PlannerError.PROPOSAL_OPEN,
            PlannerError.UNDO_OVER, PlannerError.PLAN_IN_USE -> HttpStatus.CONFLICT
            PlannerError.MOVE_NOT_VALID -> HttpStatus.UNPROCESSABLE_CONTENT
            PlannerError.PAST_WEEK, PlannerError.INVALID_STATUS, PlannerError.INVALID_ANSWER, PlannerError.INVALID_WEEK, PlannerError.INVALID_LANGUAGE ->
                HttpStatus.BAD_REQUEST
            PlannerError.PLAN_NOT_FOUND, PlannerError.PLANNED_WORKOUT_NOT_FOUND, PlannerError.PROPOSAL_NOT_FOUND -> HttpStatus.NOT_FOUND
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    /** ADR 0025 section 5: 404 ACTION_NOT_FOUND, 409 ACTION_CLOSED, 422 ACTION_INVALID (with the FAILED card as `action`). */
    @ExceptionHandler(CoachActionProblem::class)
    fun handleCoachAction(e: CoachActionProblem): ProblemDetail =
        problem(e.status, e.message.orEmpty(), e.code).also { p -> e.card?.let { p.setProperty("action", it) } }

    /** ADR 0021 section 9, R8: the chat's fixed texts; the code is the enum name. A failed turn stored nothing. */
    @ExceptionHandler(ChatException::class)
    fun handleChat(e: ChatException): ProblemDetail {
        val status = when (e.error) {
            ChatError.COACH_DISABLED -> HttpStatus.CONFLICT
            ChatError.COACH_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
            ChatError.COACH_DAILY_LIMIT -> HttpStatus.TOO_MANY_REQUESTS
            ChatError.COACH_FAILED -> HttpStatus.BAD_GATEWAY
            ChatError.MODEL_BUSY -> HttpStatus.SERVICE_UNAVAILABLE
            ChatError.INVALID_MESSAGE, ChatError.INVALID_INTENT -> HttpStatus.BAD_REQUEST
            ChatError.PHOTO_UNSUPPORTED -> HttpStatus.UNPROCESSABLE_CONTENT
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    /** ADR 0026 section 5: 400 INVALID_WORKOUT with the `field` that is wrong (never its value). */
    @ExceptionHandler(InvalidWorkoutException::class)
    fun handleInvalidWorkout(e: InvalidWorkoutException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The workout has a value that is out of range", "INVALID_WORKOUT").also { it.setProperty("field", e.issue.field) }

    /** ADR 0026 section 5: 404 for a workout or focus that does not exist or is another user's. */
    @ExceptionHandler(WorkoutMissingException::class)
    fun handleWorkoutMissing(e: WorkoutMissingException): ProblemDetail =
        if (e.focus) problem(HttpStatus.NOT_FOUND, "No such focus", "FOCUS_NOT_FOUND") else problem(HttpStatus.NOT_FOUND, "No such workout", "WORKOUT_NOT_FOUND")

    /** ADR 0021 section 9: a fixed text, never the profile's content. */
    @ExceptionHandler(InvalidProfileException::class)
    fun handleInvalidProfile(e: InvalidProfileException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The profile has a value that is out of range", "INVALID_PROFILE").also { p -> e.field?.let { p.setProperty("field", it) } }

    /** ADR 0022 sections 2 and 7 (S1, ruling F1.3): fixed text, `field` is one of kcal, protein, carbs, fat, macros, amount, name; never the value. */
    @ExceptionHandler(InvalidNutritionException::class)
    fun handleInvalidNutrition(e: InvalidNutritionException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, "The entry has a value that does not add up", "INVALID_NUTRITION").also { it.setProperty("field", e.field.wire) }

    /** ADR 0022 section 7: the estimate's fixed texts; the code is the enum name. Nothing was stored. */
    @ExceptionHandler(EstimateException::class)
    fun handleEstimate(e: EstimateException): ProblemDetail {
        val status = when (e.error) {
            EstimateError.INVALID_PARAMETER -> HttpStatus.BAD_REQUEST
            EstimateError.COACH_DISABLED -> HttpStatus.CONFLICT
            EstimateError.COACH_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
            EstimateError.ESTIMATE_DAILY_LIMIT -> HttpStatus.TOO_MANY_REQUESTS
            EstimateError.ESTIMATE_FAILED -> HttpStatus.BAD_GATEWAY
            EstimateError.MODEL_BUSY -> HttpStatus.SERVICE_UNAVAILABLE
            EstimateError.PHOTO_UNSUPPORTED -> HttpStatus.UNPROCESSABLE_CONTENT
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    /** ADR 0022 F32.2: 409 MACROS_KNOWN (not eligible), 422 MACROS_NOT_ESTIMATED (the fill was refused). Nothing was stored. */
    @ExceptionHandler(MacroEstimateException::class)
    fun handleMacroEstimate(e: MacroEstimateException): ProblemDetail {
        val status = when (e.error) {
            MacroEstimateError.MACROS_KNOWN -> HttpStatus.CONFLICT
            MacroEstimateError.MACROS_NOT_ESTIMATED -> HttpStatus.UNPROCESSABLE_CONTENT
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    /** ADR 0032 section 6: fixed texts, never the feedback's text, username or ids. Nothing was kept on a failure. */
    @ExceptionHandler(FeedbackException::class)
    fun handleFeedback(e: FeedbackException): ProblemDetail {
        val status = when (e.error) {
            FeedbackError.INVALID_PARAMETER -> HttpStatus.BAD_REQUEST
            FeedbackError.FEEDBACK_DAILY_LIMIT -> HttpStatus.TOO_MANY_REQUESTS
            FeedbackError.FEEDBACK_FAILED -> HttpStatus.BAD_GATEWAY
            FeedbackError.FEEDBACK_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
        }
        return problem(status, e.message.orEmpty(), e.error.name)
    }

    @ExceptionHandler(FeedbackScreenshotNotFoundException::class)
    fun handleFeedbackScreenshotNotFound(e: FeedbackScreenshotNotFoundException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "FEEDBACK_SCREENSHOT_NOT_FOUND")

    /** ADR 0029 section 5: fixed text, never a detail of the photo. */
    @ExceptionHandler(PhotoInvalidException::class)
    fun handlePhotoInvalid(e: PhotoInvalidException): ProblemDetail = problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "PHOTO_INVALID")

    @ExceptionHandler(InvalidFoodSourceException::class)
    fun handleInvalidFoodSource(): ProblemDetail = problem(HttpStatus.BAD_REQUEST, "This cannot be added as that source", "INVALID_SOURCE")

    /** ADR 0022 F20.1: fixed texts, no request data. */
    @ExceptionHandler(CopyStaleException::class)
    fun handleCopyStale(): ProblemDetail = problem(HttpStatus.CONFLICT, "The meal changed in the meantime", "COPY_STALE")

    @ExceptionHandler(InvalidCopyDateException::class)
    fun handleInvalidCopyDate(e: InvalidCopyDateException): ProblemDetail = problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_DATE")

    /** ADR 0022 F28.3: fixed texts, never the barcode or a name. */
    @ExceptionHandler(BarcodeTakenException::class)
    fun handleBarcodeTaken(): ProblemDetail = problem(HttpStatus.CONFLICT, "You already have a product with this barcode", "BARCODE_TAKEN")

    @ExceptionHandler(OwnProductLimitException::class)
    fun handleOwnProductLimit(): ProblemDetail = problem(HttpStatus.CONFLICT, "The limit of own products is reached", "OWN_PRODUCT_LIMIT")

    @ExceptionHandler(OwnProductNotFoundException::class)
    fun handleOwnProductNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such product", "OWN_PRODUCT_NOT_FOUND")

    /** ADR 0022 F36.5: fixed texts, never the name of a meal or an id. */
    @ExceptionHandler(SavedMealStaleException::class)
    fun handleSavedMealStale(): ProblemDetail = problem(HttpStatus.CONFLICT, "An entry cannot be saved as it is", "MEAL_STALE")

    @ExceptionHandler(SavedMealNameTakenException::class)
    fun handleSavedMealNameTaken(): ProblemDetail = problem(HttpStatus.CONFLICT, "A saved meal already has this name", "SAVED_MEAL_NAME_TAKEN")

    @ExceptionHandler(SavedMealLimitException::class)
    fun handleSavedMealLimit(): ProblemDetail = problem(HttpStatus.CONFLICT, "The limit of saved meals is reached", "SAVED_MEAL_LIMIT")

    @ExceptionHandler(SavedMealNotFoundException::class)
    fun handleSavedMealNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such saved meal", "SAVED_MEAL_NOT_FOUND")

    @ExceptionHandler(InvalidSavedMealRequestException::class)
    fun handleInvalidSavedMealRequest(e: InvalidSavedMealRequestException): ProblemDetail = problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_PARAMETER")

    @ExceptionHandler(FoodEntryNotFoundException::class)
    fun handleFoodEntryNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such entry", "ENTRY_NOT_FOUND")

    @ExceptionHandler(MealNotFoundException::class)
    fun handleMealNotFound(): ProblemDetail = problem(HttpStatus.NOT_FOUND, "No such planned meal on that day", "MEAL_NOT_FOUND")

    @ExceptionHandler(InvalidFoodQueryException::class)
    fun handleInvalidFoodQuery(e: InvalidFoodQueryException): ProblemDetail =
        if (e.tooShort) problem(HttpStatus.BAD_REQUEST, "The search text must be at least 3 characters", "QUERY_TOO_SHORT")
        else problem(HttpStatus.BAD_REQUEST, "The search text must be at most 80 characters", "INVALID_PARAMETER")

    /** ADR 0022 section 7: fixed texts; no barcode, query or URL of Open Food Facts. */
    @ExceptionHandler(FoodSourceException::class)
    fun handleFoodSource(e: FoodSourceException): ProblemDetail = when (e.kind) {
        FoodSourceException.Kind.NOT_FOUND -> problem(HttpStatus.NOT_FOUND, "No such product", "PRODUCT_NOT_FOUND")
        FoodSourceException.Kind.RATE_LIMITED -> problem(HttpStatus.TOO_MANY_REQUESTS, "Too many product requests, try again in a minute", "FOOD_RATE_LIMIT")
        FoodSourceException.Kind.UNAVAILABLE -> problem(HttpStatus.BAD_GATEWAY, "The product source cannot be reached", "FOOD_SOURCE_UNAVAILABLE")
    }

    /** ADR 0018 section 3: no detail, only the status and the code; `Retry-After` (seconds) when throttled. */
    @ExceptionHandler(AuthException::class)
    fun handleAuth(e: AuthException): ResponseEntity<ProblemDetail> {
        val problem = ProblemDetail.forStatus(e.status).also { it.setProperty("code", e.code) }
        val response = ResponseEntity.status(e.status)
        e.retryAfterSeconds?.let { response.header(HttpHeaders.RETRY_AFTER, it.toString()) }
        return response.body(problem)
    }

    /** ADR 0050 P5: the login ended while a device was being stored for it: the same 401 as the filter's. */
    @ExceptionHandler(dev.opencoach.core.notify.SessionEndedException::class)
    fun handleSessionEnded(e: dev.opencoach.core.notify.SessionEndedException): ResponseEntity<ProblemDetail> =
        handleAuth(AuthException.unauthenticated())

    @ExceptionHandler(InvalidDateException::class)
    fun handleInvalidDate(e: InvalidDateException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_DATE")

    @ExceptionHandler(InvalidParameterException::class)
    fun handleInvalidParameter(e: InvalidParameterException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_PARAMETER")

    /** ADR 0008 section 4: the message is fixed text from core or the controller, never request data. */
    @ExceptionHandler(InvalidCheckinException::class)
    fun handleInvalidCheckin(e: InvalidCheckinException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_CHECKIN")

    /** ADR 0009 section 7: fixed texts from core or the controller, never request data. */
    @ExceptionHandler(InvalidBodyEntryException::class)
    fun handleInvalidBodyEntry(e: InvalidBodyEntryException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_BODY_ENTRY")

    @ExceptionHandler(NoBodyEntryException::class)
    fun handleNoBodyEntry(e: NoBodyEntryException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "NO_BODY_ENTRY")

    @ExceptionHandler(NoFollowUpException::class)
    fun handleNoFollowUp(e: NoFollowUpException): ProblemDetail =
        problem(HttpStatus.CONFLICT, e.message.orEmpty(), "NO_FOLLOW_UP")

    /** ADR 0010 section 7: fixed texts from core or the controller, never request data. */
    @ExceptionHandler(InvalidJournalEntryException::class)
    fun handleInvalidJournalEntry(e: InvalidJournalEntryException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_JOURNAL_ENTRY")

    @ExceptionHandler(NoJournalEntryException::class)
    fun handleNoJournalEntry(e: NoJournalEntryException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "NO_JOURNAL_ENTRY")

    @ExceptionHandler(NoMomentException::class)
    fun handleNoMoment(): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, "No open moment with that id", "NO_MOMENT")

    /** ADR 0014 section 1: fixed text, the part id is never echoed. */
    @ExceptionHandler(InvalidPartException::class)
    fun handleInvalidPart(e: InvalidPartException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_PART")

    /** ADR 0015 section 5: fixed texts from core or the controller, never request data. */
    @ExceptionHandler(InvalidSettingsException::class)
    fun handleInvalidSettings(e: InvalidSettingsException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_SETTINGS")

    @ExceptionHandler(UnknownExerciseException::class)
    fun handleUnknownExercise(e: UnknownExerciseException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "UNKNOWN_EXERCISE")

    /** ADR 0015 K15: the sixth pin; fixed text, no key. */
    @ExceptionHandler(PinLimitException::class)
    fun handlePinLimit(e: PinLimitException): ProblemDetail = problem(HttpStatus.CONFLICT, e.message.orEmpty(), "PIN_LIMIT")

    @ExceptionHandler(NoAdviceException::class)
    fun handleNoAdvice(e: NoAdviceException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "NO_ADVICE")

    @ExceptionHandler(WorkoutNotFoundException::class)
    fun handleWorkoutNotFound(e: WorkoutNotFoundException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "WORKOUT_NOT_FOUND")

    // ADR 0031 section 6: fixed texts; a field name, never a value (an endpoint or a key is never echoed).
    @ExceptionHandler(dev.opencoach.core.notify.InvalidNotificationSettingsException::class)
    fun handleInvalidNotificationSettings(e: dev.opencoach.core.notify.InvalidNotificationSettingsException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_NOTIFICATION_SETTINGS").also { it.setProperty("field", e.field) }

    @ExceptionHandler(dev.opencoach.core.notify.InvalidSubscriptionException::class)
    fun handleInvalidSubscription(e: dev.opencoach.core.notify.InvalidSubscriptionException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_SUBSCRIPTION").also { it.setProperty("field", e.field) }

    @ExceptionHandler(dev.opencoach.core.notify.DeviceNotFoundException::class)
    fun handleDeviceNotFound(e: dev.opencoach.core.notify.DeviceNotFoundException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "DEVICE_NOT_FOUND")

    @ExceptionHandler(dev.opencoach.core.notify.ActivityNotFoundException::class)
    fun handleActivityNotFound(e: dev.opencoach.core.notify.ActivityNotFoundException): ProblemDetail =
        problem(HttpStatus.NOT_FOUND, e.message.orEmpty(), "WORKOUT_NOT_FOUND")

    @ExceptionHandler(dev.opencoach.core.notify.InvalidFeelException::class)
    fun handleInvalidFeel(e: dev.opencoach.core.notify.InvalidFeelException): ProblemDetail =
        problem(HttpStatus.BAD_REQUEST, e.message.orEmpty(), "INVALID_FEEL").also { it.setProperty("field", e.field) }

    @ExceptionHandler(dev.opencoach.core.notify.FeelClosedException::class)
    fun handleFeelClosed(e: dev.opencoach.core.notify.FeelClosedException): ProblemDetail =
        problem(HttpStatus.CONFLICT, e.message.orEmpty(), "FEEL_CLOSED")

    @ExceptionHandler(PushUnavailableException::class)
    fun handlePushUnavailable(e: PushUnavailableException): ProblemDetail =
        problem(HttpStatus.SERVICE_UNAVAILABLE, e.message.orEmpty(), "PUSH_UNAVAILABLE")

    /** Unreadable JSON: a fixed message, the parser's message could quote the (secret) input. */
    override fun handleHttpMessageNotReadable(
        ex: HttpMessageNotReadableException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? =
        ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "Request body is missing or not valid JSON", "INVALID_FORMAT"))

    override fun handleHttpMediaTypeNotSupported(
        ex: HttpMediaTypeNotSupportedException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? = ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
        .body(problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Request body must be application/json", "UNSUPPORTED_MEDIA_TYPE"))

    private fun problem(status: HttpStatus, detail: String, code: String): ProblemDetail =
        ProblemDetail.forStatusAndDetail(status, detail).also { it.setProperty("code", code) }

    /** Spring's own handler methods win for the exceptions it knows; this catches the rest. */
    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ProblemDetail {
        log.error("Unhandled exception in the API", e)
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error")
    }

    private companion object {
        val log = LoggerFactory.getLogger(ApiExceptionHandler::class.java)
    }
}
