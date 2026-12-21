package dev.opencoach.mobile.text

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.feedback
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.state.FeedbackError

/** The line under the feedback form for a failed send (ADR 0032 section 8.1; a demo server's refusal is ADR 0044 D12). */
object FeedbackText {
    fun error(error: FeedbackError, limit: Int, lang: Lang): String =
        if (error == FeedbackError.DEMO_READ_ONLY) lang.forms["err.DEMO_READ_ONLY"]
        else lang.feedback.w("feedback.error.${error.name}", "limit" to limit.toString())
}
