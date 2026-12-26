package dev.opencoach.app.coach

import dev.opencoach.app.coach.model.FakeLanguageModel
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.DailyNoteService
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0027 section 9: the stub model answers the daily note with a fixed synthetic note per part of day that the service accepts. */
class FakeDailyNoteTest {
    private val model = FakeLanguageModel()

    private fun ask(part: PartOfDay, language: String, context: String = "{}"): String {
        val system = "Answer in ${if (language == "en") "English" else "Dutch"}.\n${DailyNotePrompts.PART_MARK}${part.name}. Their local time is 09:00.\n" +
            "${DailyNotePrompts.FEEL_ASK_RULE}\nThe context follows as JSON.\n$context"
        val reply = model.complete(ModelRequest(ModelPurpose.DAILY_NOTE, system, listOf(ModelMessage.User(DailyNotePrompts.ASK))))
        assertThat(reply.stop).isEqualTo(ModelStop.END)
        assertThat(reply.toolCalls).isEmpty()
        return checkNotNull(reply.text)
    }

    @Test
    fun `each part of the day has its own fixed note that is short, claims nothing, and is Dutch or English by the prompt`() {
        val notes = listOf("nl", "en").flatMap { lang -> listOf(PartOfDay.MORNING, PartOfDay.AFTERNOON, PartOfDay.EVENING).map { ask(it, lang) } }

        assertThat(notes).doesNotHaveDuplicates()
        notes.forEach {
            assertThat(it.length).isLessThanOrEqualTo(DailyNoteService.MAX_CHARS)
            assertThat(ChatPrompts.claimsChange(it)).describedAs(it).isFalse()
        }
        assertThat(ask(PartOfDay.MORNING, "nl")).isEqualTo(ask(PartOfDay.MORNING, "nl"))
        assertThat(ask(PartOfDay.EVENING, "en")).contains("Tomorrow")
        assertThat(ask(PartOfDay.EVENING, "nl")).contains("Morgen")
    }

    @Test
    fun `the note ends with the question only when the context has askFeel`() {
        val asks = "{\"askFeel\":{\"type\":\"running\",\"relative\":\"today\",\"minutes\":42}}"

        for (part in listOf(PartOfDay.MORNING, PartOfDay.AFTERNOON, PartOfDay.EVENING)) {
            for ((language, question) in listOf("nl" to "Hoe ging je laatste training?", "en" to "How did your last workout go?")) {
                assertThat(ask(part, language, asks)).endsWith(question).hasSizeLessThanOrEqualTo(DailyNoteService.MAX_CHARS)
                assertThat(ask(part, language)).doesNotContain("?")
            }
        }
    }
}
