package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.chat.port.ChatKind
import dev.opencoach.core.coach.ActionPayload
import dev.opencoach.core.coach.ProfileChange
import dev.opencoach.core.coach.ProfilePayload
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * One finished chat turn is ONE transaction (KDoc of `JdbcChatTurnStore`): when its last write fails, nothing before it stays. Not
 * transactional itself (the test must not supply the transaction), so it cleans up its own rows and trigger.
 */
@PersistenceTest
@Import(JdbcChatTurnStore::class, JdbcCoachMessageRepository::class, JdbcCoachActionRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JdbcChatTurnStoreAtomicityTest @Autowired constructor(
    private val store: JdbcChatTurnStore,
    private val jdbc: JdbcTemplate,
    private val postgres: TestDatabase,
) {
    private val t1 = Instant.parse("2026-03-15T09:00:00Z")
    private val t2 = Instant.parse("2026-03-15T09:05:00Z")
    private val card = ProfilePayload(listOf(ProfileChange("weightGoalKg", "80")))

    /** DDL needs the owner: the app role (ADR 0019) may not create functions or triggers. */
    private val owner: JdbcTemplate get() = postgres.owner

    @AfterEach
    fun cleanUp() {
        owner.execute("DROP TRIGGER IF EXISTS fail_card ON coach_action")
        owner.execute("DROP FUNCTION IF EXISTS fail_card()")
        jdbc.update("DELETE FROM coach_message")
        jdbc.update("DELETE FROM coach_profile")
    }

    private fun write(text: String, language: String, cards: List<ActionPayload>, now: Instant) =
        store.write(testUser(), text, "antwoord", ChatKind.TEXT, emptyList(), cards, emptyList(), language, now)

    private fun messages() = jdbc.queryForObject("SELECT count(*) FROM coach_message", Int::class.java)

    private fun cardStates() = jdbc.queryForList("SELECT status FROM coach_action ORDER BY id", String::class.java)

    private fun language() = jdbc.queryForObject("SELECT language FROM coach_profile", String::class.java)

    @Test
    fun `a turn whose card insert fails leaves no message, no language and no replaced card behind`() {
        write("eerste", "nl", listOf(card), t1)
        owner.execute("CREATE FUNCTION fail_card() RETURNS trigger LANGUAGE plpgsql AS \$\$ BEGIN RAISE EXCEPTION 'blocked'; END \$\$")
        owner.execute("CREATE TRIGGER fail_card BEFORE INSERT ON coach_action FOR EACH ROW EXECUTE FUNCTION fail_card()")

        assertThatThrownBy { write("tweede", "en", listOf(card), t2) }.isInstanceOf(DataAccessException::class.java)

        assertThat(messages()).isEqualTo(2)
        assertThat(cardStates()).containsExactly("OPEN")
        assertThat(language()).isEqualTo("nl")
        // The same reads see a turn that succeeds (the unchanged values are not row-level security hiding rows, ADR 0019 U4).
        owner.execute("DROP TRIGGER fail_card ON coach_action")
        write("tweede", "en", listOf(card), t2)
        assertThat(messages()).isEqualTo(4)
        assertThat(cardStates()).containsExactly("DISMISSED", "OPEN")
        assertThat(language()).isEqualTo("en")
    }
}
