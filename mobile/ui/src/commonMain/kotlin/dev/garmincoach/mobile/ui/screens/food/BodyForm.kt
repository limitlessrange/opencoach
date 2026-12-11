package dev.garmincoach.mobile.ui.screens.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.BodyActivity
import dev.garmincoach.mobile.api.BodySex
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.ManualStore
import dev.garmincoach.mobile.text.NoGarminText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.NoGarminEnv
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.GcTextField
import dev.garmincoach.mobile.ui.components.SegmentStyle
import dev.garmincoach.mobile.ui.components.SetApartAction
import dev.garmincoach.mobile.ui.screens.settings.ConfirmCard
import dev.garmincoach.mobile.ui.screens.settings.FormPage
import dev.garmincoach.mobile.ui.screens.settings.rememberConfirmer
import dev.garmincoach.mobile.ui.theme.Gc

/** Test tags of the startdoel form. */
internal object BodyFormTags {
    const val HEIGHT = "body.height"
    const val YEAR = "body.birthYear"
    const val KG = "body.kg"
    const val REMOVE = "body.remove"
    const val PRIVATE = "body.private"
}

private val SEX_ORDER = listOf(BodySex.MALE, BodySex.FEMALE, BodySex.UNSAID)
private val ACTIVITY_ORDER = listOf(BodyActivity.SITTING, BodyActivity.STANDING, BodyActivity.HEAVY)

/**
 * Je startdoel (ADR 0033 section 5.4, D92): the body data the starting target is estimated from, as a form page (Annuleren | title | Opslaan):
 * the lede, Lengte, Geboortejaar, the sex track (nothing chosen, "Zeg ik liever niet" saves UNSAID), its help line, the activity track, the kg
 * field only when there is no weigh-in in the last 30 days, the privacy sentence, and "Gegevens verwijderen" (confirmed) once a row exists.
 */
@Composable
internal fun BodyFormPage(env: NoGarminEnv, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.noGarmin
    val c = Gc.colors
    val manual = env.manual
    LaunchedEffect(env) { manual.body.reload(); manual.weight.reloadIfStale(); env.functions.view.reloadIfStale() }
    val state by manual.body.state.collectAsState()
    val weightState by manual.weight.state.collectAsState()
    val functionsState by env.functions.view.state.collectAsState()
    val result by manual.bodyResult.collectAsState()
    val data = state as? LoadState.Data
    val weightAnswered = weightState is LoadState.Data || weightState is LoadState.Error
    // A13: the mode is read once it answered (loading reads as CONNECTED, which would hide the kg field of a person without a Garmin).
    val modeAnswered = functionsState !is LoadState.Loading
    // The form is made once the row, the weight window and the mode have answered, so its opening values and the kg field are right.
    if (data == null || !weightAnswered || !modeAnswered) {
        Text(t["nog.body.title"], style = Gc.type.title3, color = c.ink, modifier = Modifier.padding(16.dp).semantics { heading() })
        return
    }
    val existing = data.value.body
    val askWeight = manual.askWeight()
    val form = remember(existing, askWeight) { manual.bodyForm(existing, askWeight) }
    val draft by form.draft.collectAsState()
    val errors by form.fieldErrors.collectAsState()
    val confirmer = rememberConfirmer()
    fun word(field: String): String? = errors[field]?.let { t[it] }
    FormPage(t["nog.body.title"], form, onBack, confirm = t["nog.body.save"]) {
        // o3-fixes-2 A3: the form's own 20 pt inset (no extra 16 dp); A8: the questions and their lines on the field-label inset (16 dp).
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(t["nog.body.lede"], style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(start = 16.dp))
            GcTextField(
                t["nog.body.height"], draft.heightCm, { form.set(draft.copy(heightCm = it.filter { ch -> ch.isDigit() }.take(3))) },
                Modifier.testTag(BodyFormTags.HEIGHT), error = word("heightCm"), keyboard = KeyboardType.Number,
            )
            GcTextField(
                t["nog.body.birthYear"], draft.birthYear, { form.set(draft.copy(birthYear = it.filter { ch -> ch.isDigit() }.take(4))) },
                Modifier.testTag(BodyFormTags.YEAR), error = word("birthYear"), keyboard = KeyboardType.Number,
            )
            Column {
                Text(t["nog.body.sex"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() })
                GcSegmented(
                    SEX_ORDER.map { t["nog.body.sex.$it"] }, SEX_ORDER.indexOf(draft.sex).takeIf { it >= 0 },
                    { i -> form.set(draft.copy(sex = SEX_ORDER[i])) }, a11yLabel = t["nog.body.sex"], style = SegmentStyle.Answer,
                )
                Text(t["nog.body.sexHelp"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
            }
            Column {
                Text(t["nog.body.activity"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() })
                GcSegmented(
                    ACTIVITY_ORDER.map { t["nog.body.activity.$it"] }, ACTIVITY_ORDER.indexOf(draft.activity).takeIf { it >= 0 },
                    { i -> form.set(draft.copy(activity = ACTIVITY_ORDER[i])) }, a11yLabel = t["nog.body.activity"], style = SegmentStyle.Answer,
                )
                word("activity")?.let { Text(it, style = Gc.type.footnote, color = c.ink, modifier = Modifier.padding(start = 16.dp, top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            }
            if (askWeight) {
                GcTextField(
                    t["nog.weight.kg"], draft.kg, { form.set(draft.copy(kg = it)) }, Modifier.testTag(BodyFormTags.KG),
                    error = word("kg"), keyboard = KeyboardType.Decimal,
                )
            }
            Text(t["nog.body.private"], style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(start = 16.dp).testTag(BodyFormTags.PRIVATE))
            if (form.hasRow) {
                SetApartAction(
                    t["nog.body.remove"], null,
                    { confirmer.ask(t["nog.body.remove"], t["nog.body.remove"]) { manual.removeBody(onDone = onBack) } },
                    Modifier.testTag(BodyFormTags.REMOVE),
                )
                ConfirmCard(confirmer)
                // A13: a failed removal says "Niet opgeslagen." here, where it was asked.
                if (result == ManualStore.NOT_SAVED) ResultLine(NoGarminText.resultWord(ManualStore.NOT_SAVED, lang), rule = false)
            }
        }
    }
}
