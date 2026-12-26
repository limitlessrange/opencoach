package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.state.CodeAsk
import dev.opencoach.mobile.state.CodeProblem
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of [CodeAskField]. */
object CodeAskTags {
    const val FIELD = "code-ask-field"
    const val TOGGLE = "code-ask-toggle"
}

/**
 * The code under the password of every "password again" page (ADR 0049 section 3.6: "nobody has to know beforehand"): nothing until the server has
 * asked ([CodeAsk.asked]), then the one [CodeField] with the focus, its own line for an empty, wrong or unreadable code, and the ordinary text button that
 * swaps the phone's code for a recovery code and back. [onDone] is the keyboard's Done (the page's own submit). Put it directly under the password.
 */
@Composable
fun CodeAskField(ask: CodeAsk, enabled: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier, focusOnStart: Boolean = true) {
    val asked by ask.asked.collectAsState()
    if (!asked) return
    val sw = LocalLang.current.second
    val code by ask.code.collectAsState()
    val recovery by ask.recovery.collectAsState()
    val problem by ask.problem.collectAsState()
    val focus by ask.focus.collectAsState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        CodeField(
            code, ask::setCode, codeProblemText(problem, recovery),
            sw[if (recovery) "second.recoveryCode" else "second.code"],
            enabled = enabled, modifier = Modifier.testTag(CodeAskTags.FIELD), recovery = recovery, focusOnStart = focusOnStart, focusKey = focus,
            ime = ImeAction.Done, onDone = onDone,
        )
        GcButton(
            sw[if (recovery) "second.usePhone" else "second.useRecovery"], { if (enabled) ask.toggleRecovery() },
            Modifier.testTag(CodeAskTags.TOGGLE), kind = ActionKind.Plain, enabled = enabled,
        )
    }
}

/** The sentence under the code field for a [CodeProblem]; null when there is none. A recovery code has its own "wrong" sentence. */
@Composable
fun codeProblemText(problem: CodeProblem?, recovery: Boolean): String? {
    val sw = LocalLang.current.second
    return when (problem) {
        null -> null
        CodeProblem.EMPTY -> sw["second.empty"]
        CodeProblem.WRONG -> sw[if (recovery) "second.wrongRecovery" else "second.wrong"]
        CodeProblem.KEY_MISSING -> sw["second.serverKey"]
    }
}
