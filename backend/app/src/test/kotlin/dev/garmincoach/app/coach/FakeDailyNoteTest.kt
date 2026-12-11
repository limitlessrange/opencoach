package dev.garmincoach.app.coach

import dev.garmincoach.app.coach.model.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.planner.ChatPrompts
import dev.garmincoach.core.planner.DailyNotePrompts
import dev.garmincoach.core.planner.DailyNoteService
import dev.garmincoach.core.planner.PartOfDay
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0027 section 9: the stub model answers the daily note with a fixed synthetic note per part of day that the service accepts. */
class FakeDailyNoteTest {
    private val model = FakeLanguageModel()

    private fun ask(part: PartOfDay, language: String): String {
        val system = "Answer in ${if (language == "en") "English" else "Dutch"}.\n${DailyNotePrompts.PART_MARK}${part.name}. Their local time is 09:00.\nThe context follows as JSON.\n{}"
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
}
