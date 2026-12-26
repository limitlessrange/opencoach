package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.AdminUser
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.cost
import dev.opencoach.mobile.i18n.deviceCalendar
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.state.AdminNote
import dev.opencoach.mobile.state.FormError
import dev.opencoach.mobile.state.KeyNotice
import dev.opencoach.mobile.state.MIN_PASSWORD_LENGTH
import dev.opencoach.mobile.state.Msg

/** Words of the settings forms: an error code to the web's sentence (ADR 0021 R32, week-coach.md section 16.1). */
object FormText {
    /** The sentence for `secretsReady=false` (R24.8): a user can only ask the admin; the admin gets the reason's words. */
    fun secretsMissing(admin: Boolean, reason: String?, lang: Lang): String = when {
        !admin -> lang.plan["settings.secretsMissingUser"]
        reason == "INVALID_KEY_FILE" -> lang.plan["settings.secretsMissing.INVALID_KEY_FILE"]
        reason == "INVALID_ENV_KEY" -> lang.plan["settings.secretsMissing.INVALID_ENV_KEY"]
        else -> lang.plan["settings.secretsMissing"]
    }

    fun message(e: FormError, lang: Lang, admin: Boolean = false, secretsReason: String? = null): String {
        val p = lang.plan
        val f = lang.forms
        return when (e.msg) {
            Msg.NOT_SAVED -> p["action.notSaved"]
            Msg.NETWORK -> f["account.unreachable"]
            // ADR 0048 R31: one sentence for a server that does not answer, in words for anyone (no "backend", no "draait hij").
            Msg.BACKEND_UNREACHABLE -> f["account.unreachable"]
            Msg.SOMETHING_WRONG -> f["form.somethingWrong"]
            Msg.INVALID_URL_FEED -> p["error.INVALID_URL.feed"]
            Msg.INVALID_URL_MEALIE -> p["error.INVALID_URL.mealie"]
            Msg.INVALID_URL_MODEL -> p["error.INVALID_URL.model"]
            Msg.MEALIE_UNREACHABLE -> p["error.MEALIE_UNREACHABLE"]
            Msg.MEALIE_TOKEN_REJECTED -> p["error.MEALIE_TOKEN_REJECTED"]
            Msg.COACH_UNREACHABLE -> p["error.COACH_UNREACHABLE"]
            Msg.COACH_KEY_REJECTED -> p["error.COACH_KEY_REJECTED"]
            Msg.MODEL_URL_REQUIRED -> p["model.urlRequired"]
            Msg.MODEL_REQUIRED -> p["model.required"]
            Msg.PRICE_BOTH -> lang.cost["model.price.both"]
            Msg.PRICE_INVALID -> lang.cost["model.price.invalid"]
            Msg.KEY_REQUIRED -> p["model.keyRequired"]
            Msg.KEY_NEEDED -> p["model.keyNeeded"]
            Msg.COACH_UNREACHABLE_PERPLEXITY -> p["error.COACH_UNREACHABLE.perplexity"]
            Msg.SECRETS_MISSING -> secretsMissing(admin, secretsReason, lang)
            Msg.GARMIN_INVALID_FORMAT -> f["garmin.err.INVALID_FORMAT"]
            Msg.GARMIN_KEY_REJECTED -> f["garmin.err.KEY_REJECTED"]
            Msg.GARMIN_UNREACHABLE -> f["garmin.err.GARMIN_UNREACHABLE"]
            Msg.WRONG_CURRENT -> f["account.wrongCurrent"]
            Msg.WRONG_INITIAL -> f["password.wrongInitial"]
            Msg.TOO_SHORT -> f.w("account.tooShort", "min" to MIN_PASSWORD_LENGTH.toString())
            Msg.TOO_LONG -> f["account.tooLong"]
            Msg.MISMATCH -> f["account.mismatch"]
            Msg.UNCHANGED -> f["err.PASSWORD_UNCHANGED"]
            Msg.TOO_MANY -> if (e.minutes <= 0) f["account.tooManyNoTime"]
            else f.w("account.tooMany", "min" to e.minutes.toString(), "unit" to f[if (e.minutes == 1) "account.minute.one" else "account.minute.other"])
            Msg.REFUSED -> f["account.refused"]
            Msg.INVALID_USERNAME -> f["err.INVALID_USERNAME"]
            Msg.USERNAME_TAKEN -> f["err.USERNAME_TAKEN"]
            Msg.INVALID_USER -> f["err.INVALID_USER"]
            Msg.DEMO_READ_ONLY -> f["err.DEMO_READ_ONLY"]
            Msg.NONE_PICKED -> lang.deviceCalendar["calendar.device.none"]
            Msg.TOO_MANY_DEVICES -> lang.deviceCalendar["err.TOO_MANY_DEVICES"]
        }
    }

    /** The Account footnote after a "Overal uitloggen" that did not work: a demo server's refusal says so, otherwise `account.logoutFailed`. */
    fun logoutAllFailed(refused: Boolean, lang: Lang): String = lang.forms[if (refused) "err.DEMO_READ_ONLY" else "account.logoutFailed"]

    /** The Garmin group's footnote after a change in this visit; null = the default `v4.keyNote`. */
    fun keyNotice(n: KeyNotice?, lang: Lang): String? = when (n) {
        KeyNotice.SAVED -> lang.forms["garmin.keySaved"]
        KeyNotice.REMOVED -> lang.forms["garmin.keyRemoved"]
        KeyNotice.REMOVE_FAILED -> lang.forms["form.somethingWrong"]
        KeyNotice.DEMO_READ_ONLY -> lang.forms["err.DEMO_READ_ONLY"]
        null -> null
    }

    /** One users-page line: the add/reset result, or the `err.*` sentence of a refused action. */
    fun adminNote(n: AdminNote, lang: Lang): String {
        val f = lang.forms
        return when (n.kind) {
            AdminNote.Kind.ADDED -> f.w("users.add.done", "name" to n.name)
            AdminNote.Kind.RESET -> f.w("users.resetPasswordDone", "name" to n.name)
            AdminNote.Kind.ERROR -> n.code?.let { "err.$it" }?.takeIf { f.has(it) }?.let { f[it] }
                ?: if (n.code == "NETWORK") f["account.unreachable"] else f["form.somethingWrong"]
        }
    }

    /** The own lines under a user (ADR 0049 section 3.6, #47): `second.adminOn` when the second step is on, and the start-password flag. */
    fun userNotes(u: AdminUser, lang: Lang): List<String> =
        listOfNotNull(lang.second["second.adminOn"].takeIf { u.secondFactor }, lang.forms["users.mustChangeBadge"].takeIf { u.mustChangePassword })

    /**
     * The lines under ONE user's facts (their own page): only the start-password flag. The second step stands in the facts list as a row "Tweede stap" =
     * "Aan" ([secondFactorFact]), not as a grey line that reads as the title of the actions below it (ADR 0049 section 3.6).
     */
    fun userPageNotes(u: AdminUser, lang: Lang): List<String> = listOfNotNull(lang.forms["users.mustChangeBadge"].takeIf { u.mustChangePassword })

    /** The value of the facts row `second.title` on a person's page: `second.on` when it is on, null (no row) when it is off. */
    fun secondFactorFact(u: AdminUser, lang: Lang): String? = lang.second["second.on"].takeIf { u.secondFactor }

    /** An admin may turn another person's second step off, never their own, and only where it is on (nothing to turn off otherwise). */
    fun mayResetSecondFactor(u: AdminUser, own: Boolean): Boolean = u.secondFactor && !own

    /** "Beheerder · Actief · Garmin-sleutel gekoppeld" (the users list's second line); a start-password flag is its own line. */
    fun userLine(u: AdminUser, lang: Lang): String {
        val f = lang.forms
        val role = f["users.role.${if (u.role == dev.opencoach.mobile.api.UserRole.ADMIN) "ADMIN" else "USER"}"]
        val status = f[if (u.disabled) "users.status.disabled" else "users.status.active"]
        val garmin = if (u.hasGarminKey) "${f["users.col.garmin"]} ${f["users.garmin.linked"].lowercase()}" else f["users.garmin.none"]
        return listOf(role, status, garmin).joinToString(" · ")
    }
}
