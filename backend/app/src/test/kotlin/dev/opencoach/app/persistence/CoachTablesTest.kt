package dev.opencoach.app.persistence

import dev.opencoach.app.coach.ConnectionRow
import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.integrations.SealedSecret
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.COACH_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.chat.port.ChatKind
import dev.opencoach.core.chat.port.ChatRole
import dev.opencoach.core.chat.port.CoachReplyDraft
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * V17 (ADR 0021 R15.2, R16.1, R20.3) on a real Postgres: row-level security of `coach_connection` and `coach_message` on
 * the app's DataSource, the user-delete cascade (also of the sealed key), the connection's key handling (replaced and
 * unlinked keys are deleted, a kept key stays), the message paging and the daily count, and the global `server_setting`.
 * Rows are seeded and removed over the owner connection, requests run in a [UserScope].
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcCoachConnectionRepository::class, JdbcCoachMessageRepository::class, JdbcCoachActionRepository::class, JdbcServerSettings::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CoachTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val connections: JdbcCoachConnectionRepository,
    private val messages: JdbcCoachMessageRepository,
    private val actions: JdbcCoachActionRepository,
    private val settings: JdbcServerSettings,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-29T10:00:00Z")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("coach-a")
        b = user("coach-b")
    }

    @AfterEach
    fun clean() {
        listOf("coach_message", "coach_connection").forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM integration_secret WHERE kind = 'COACH_KEY'")
        postgres.owner.update("DELETE FROM server_setting")
    }

    private fun row(provider: String = "openai-compatible", model: String = "m1") =
        ConnectionRow(provider, "https://model.example/v1/", model, "Name", null, true, true, now, null)

    private fun sealed(tag: String) = "ref-$tag" to SealedSecret(ByteArray(12) { 1 }, "cipher-$tag".toByteArray())

    private fun ownerCount(table: String, user: Long, where: String = "true"): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ? AND ($where)", Long::class.java, user, ))

    private fun turn(user: Long, text: String = "vraag", at: Instant = now, proposals: List<Long> = emptyList(), kind: ChatKind = ChatKind.TEXT) =
        UserScope.run(user) { messages.appendTurn(UserId(user), text, CoachReplyDraft("antwoord op $text", kind, proposals), at) }

    @Test
    fun `the latest user message and the messages of a time window are the own ones, newest kept, oldest first`() {
        val from = Instant.parse("2026-11-29T00:00:00Z")
        val to = Instant.parse("2026-11-30T00:00:00Z")
        turn(a, "gisteren", Instant.parse("2026-11-28T23:00:00Z"))
        turn(a, "een", Instant.parse("2026-11-29T07:00:00Z"))
        turn(a, "twee", Instant.parse("2026-11-29T08:00:00Z"))
        turn(a, "morgen", Instant.parse("2026-11-30T00:00:00Z"))
        turn(b, "van b", Instant.parse("2026-11-29T09:00:00Z"))

        UserScope.run(a) {
            assertThat(messages.latestUserMessageAt(UserId(a), from, to)).isEqualTo(Instant.parse("2026-11-29T08:00:00Z"))
            assertThat(messages.between(UserId(a), from, to, 3).map { it.text }).containsExactly("antwoord op een", "twee", "antwoord op twee")
            assertThat(messages.between(UserId(b), from, to, 10)).describedAs("B's messages as A").isEmpty()
            assertThat(messages.latestUserMessageAt(UserId(b), from, to)).isNull()
        }
        assertThat(messages.latestUserMessageAt(UserId(a), from, to)).describedAs("without a scope").isNull()
    }

    @Test
    fun `the messages of a time window are TEXT only, so tool-limit rows never crowd out the limit`() {
        val from = Instant.parse("2026-11-29T00:00:00Z")
        val to = Instant.parse("2026-11-30T00:00:00Z")
        turn(a, "een", Instant.parse("2026-11-29T07:00:00Z"))
        turn(a, "twee", Instant.parse("2026-11-29T08:00:00Z"), kind = ChatKind.TOOL_LIMIT)
        turn(a, "drie", Instant.parse("2026-11-29T09:00:00Z"), kind = ChatKind.TOOL_LIMIT)

        val page = UserScope.run(a) { messages.between(UserId(a), from, to, 4) }

        assertThat(page).hasSize(4)
        assertThat(page.map { it.kind }).containsOnly(ChatKind.TEXT)
        assertThat(page.map { it.text }).containsExactly("een", "antwoord op een", "twee", "drie")
    }

    // ------------------------------------------------------------------------------------------ RLS and cascade

    @Test
    fun `without a scope no coach row is visible and no write gets through, with a scope only the own rows are`() {
        UserScope.run(a) { connections.save(UserId(a), row(), sealed("a"), now) }
        turn(a)
        turn(b)

        COACH_TABLES.forEach { assertThat(jdbc.queryForObject("SELECT count(*) FROM $it", Long::class.java)).describedAs("$it without a scope").isZero() }
        COACH_TABLES.forEach { assertThat(jdbc.update("DELETE FROM $it")).describedAs(it).isZero() }
        assertThatThrownBy { messages.appendTurn(UserId(a), "x", CoachReplyDraft("y", ChatKind.TEXT, emptyList()), now) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(connections.find(UserId(a))).describedAs("A's connection as B").isNull()
            assertThat(messages.recent(UserId(a), 10)).describedAs("A's messages as B").isEmpty()
            assertThat(messages.recent(UserId(b), 10)).hasSize(2)
        }
        assertThat(ownerCount("coach_connection", a)).isEqualTo(1)
        assertThat(ownerCount("coach_message", a)).isEqualTo(2)
    }

    @Test
    fun `V25 adds a nullable fallback model that the app role writes and reads under row-level security, and a save replaces it`() {
        assertThat(
            postgres.owner.queryForObject(
                "SELECT is_nullable FROM information_schema.columns WHERE table_name = 'coach_connection' AND column_name = 'fallback_model'", String::class.java,
            ),
        ).isEqualTo("YES")
        UserScope.run(a) { connections.save(UserId(a), row().copy(fallbackModel = "backup-1"), sealed("a"), now) }
        UserScope.run(b) { connections.save(UserId(b), row(), sealed("b"), now) }

        UserScope.run(a) { assertThat(connections.find(UserId(a))?.fallbackModel).isEqualTo("backup-1") }
        UserScope.run(b) { assertThat(connections.find(UserId(b))?.fallbackModel).isNull() }

        UserScope.run(a) { connections.save(UserId(a), row(model = "m2"), null, now) }
        UserScope.run(a) { assertThat(connections.find(UserId(a))?.fallbackModel).describedAs("a save without a backup clears it").isNull() }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM coach_connection WHERE fallback_model IS NOT NULL", Long::class.java)).isZero()
    }

    @Test
    fun `V26 coach_action is isolated per user, belongs to a message of its own user, goes with its message, and keeps links on the message`() {
        val reply = UserScope.run(a) {
            messages.appendTurn(UserId(a), "ontbijt", CoachReplyDraft("klaargezet", ChatKind.TEXT, emptyList(), listOf("food", "workout:7")), now)
        }
        assertThat(reply.links).containsExactly("food", "workout:7")
        val payload = dev.opencoach.core.coach.ProfilePayload(listOf(dev.opencoach.core.coach.ProfileChange("notes", "x")))
        UserScope.run(a) { actions.insert(UserId(a), reply.id, payload, now) }

        UserScope.run(b) {
            assertThat(actions.forMessages(UserId(a), listOf(reply.id))).describedAs("A's card as B").isEmpty()
            assertThat(messages.recent(UserId(a), 10)).isEmpty()
            assertThat(actions.lock(UserId(a), 1)).isNull()
            assertThatThrownBy { actions.insert(UserId(a), reply.id, payload, now) }.describedAs("a card for A written as B").isInstanceOf(DataAccessException::class.java)
            assertThatThrownBy { actions.insert(UserId(b), reply.id, payload, now) }.describedAs("a card of B on A's message").isInstanceOf(DataAccessException::class.java)
        }
        UserScope.run(a) {
            val card = actions.forMessages(UserId(a), listOf(reply.id)).getValue(reply.id).single()
            assertThat(card).matches { it.status == dev.opencoach.core.coach.ActionStatus.OPEN && it.payload == payload }
        }
        assertThatThrownBy { postgres.owner.update("UPDATE coach_action SET status = 'MAYBE' WHERE user_id = ?", a) }.isInstanceOf(DataAccessException::class.java)

        postgres.owner.update("DELETE FROM coach_message WHERE user_id = ?", a)

        assertThat(ownerCount("coach_action", a)).describedAs("the card goes with its message").isZero()
    }

    @Test
    fun `a stored card the server cannot read is skipped, the readable ones of the list stay, and a tap on it is not found`() {
        val reply = turn(a)
        val payload = dev.opencoach.core.coach.ProfilePayload(listOf(dev.opencoach.core.coach.ProfileChange("notes", "x")))
        UserScope.run(a) { actions.insert(UserId(a), reply.id, payload, now) }
        // A card of a later kind, or a payload of another shape (after a rollback of the server).
        postgres.owner.update(
            "INSERT INTO coach_action (user_id, message_id, kind, payload, status, created_at) VALUES (?, ?, 'CHECKIN', CAST('{}' AS jsonb), 'OPEN', now())", a, reply.id,
        )
        postgres.owner.update(
            "INSERT INTO coach_action (user_id, message_id, kind, payload, status, created_at) VALUES (?, ?, 'FOOD_LOG', CAST('{\"items\":1}' AS jsonb), 'OPEN', now())", a, reply.id,
        )
        val unreadable = checkNotNull(postgres.owner.queryForObject("SELECT min(id) FROM coach_action WHERE kind = 'CHECKIN'", Long::class.java))

        UserScope.run(a) {
            assertThat(actions.forMessages(UserId(a), listOf(reply.id)).getValue(reply.id).map { it.payload }).containsExactly(payload)
            assertThat(actions.lock(UserId(a), unreadable)).isNull()
        }
    }

    @Test
    fun `a scope cannot write a row for another user`() {
        UserScope.run(b) {
            assertThatThrownBy {
                jdbc.update("INSERT INTO coach_message (user_id, role, text, created_at) VALUES ($a, 'USER', 'planted', now())")
            }.isInstanceOf(DataAccessException::class.java)
            assertThatThrownBy { connections.save(UserId(a), row(), null, now) }.isInstanceOf(DataAccessException::class.java)
        }
        assertThat(ownerCount("coach_message", a)).isZero()
        assertThat(ownerCount("coach_connection", a)).isZero()
    }

    @Test
    fun `deleting a user removes their connection, key and conversation and nobody else's`() {
        UserScope.run(a) { connections.save(UserId(a), row(), sealed("a"), now) }
        UserScope.run(b) { connections.save(UserId(b), row(), sealed("b"), now) }
        turn(a)
        turn(b)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount("coach_connection", a)).isZero()
        assertThat(ownerCount("coach_message", a)).isZero()
        assertThat(ownerCount("integration_secret", a, "kind = 'COACH_KEY'")).isZero()
        assertThat(ownerCount("coach_connection", b)).isEqualTo(1)
        assertThat(ownerCount("coach_message", b)).isEqualTo(2)
        assertThat(ownerCount("integration_secret", b, "kind = 'COACH_KEY'")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------ the connection

    @Test
    fun `a connection round trips, a new key replaces the old one, no key keeps it, and unlinking deletes it`() {
        UserScope.run(a) {
            connections.save(UserId(a), row(model = "m1").copy(lastCheckOk = true, lastCheckAt = now), sealed("one"), now)
            val first = checkNotNull(connections.find(UserId(a)))
            assertThat(first).matches { it.model == "m1" && it.apiKeyRef == "ref-one" && it.structuredOutput && it.lastCheckOk == true && it.lastCheckAt == now && it.providerName == "Name" }

            connections.save(UserId(a), row(model = "m2"), null, now.plusSeconds(60))
            assertThat(connections.find(UserId(a))).matches { it?.model == "m2" && it.apiKeyRef == "ref-one" }
            assertThat(ownerCount("integration_secret", a, "kind = 'COACH_KEY'")).isEqualTo(1)

            connections.save(UserId(a), row(model = "m3"), sealed("two"), now.plusSeconds(120))
            assertThat(connections.find(UserId(a))?.apiKeyRef).isEqualTo("ref-two")
            assertThat(postgres.owner.queryForList("SELECT ref FROM integration_secret WHERE user_id = ? AND kind = 'COACH_KEY'", String::class.java, a)).containsExactly("ref-two")
            assertThat(ownerCount("coach_connection", a)).isEqualTo(1)

            connections.delete(UserId(a))
            assertThat(connections.find(UserId(a))).isNull()
            assertThat(ownerCount("integration_secret", a, "kind = 'COACH_KEY'")).isZero()
            connections.delete(UserId(a)) // nothing to unlink: fine
        }
    }

    @Test
    fun `a key is stored as sealed bytes and read back as such, and a connection without a key has no secret`() {
        UserScope.run(a) {
            connections.save(UserId(a), row(), sealed("a"), now)
        }
        assertThat(postgres.owner.queryForObject("SELECT convert_from(ciphertext, 'UTF8') FROM integration_secret WHERE user_id = ?", String::class.java, a)).isEqualTo("cipher-a")
        assertThat(postgres.owner.queryForObject("SELECT kind FROM integration_secret WHERE user_id = ?", String::class.java, a)).isEqualTo("COACH_KEY")
        UserScope.run(b) {
            connections.save(UserId(b), row(), null, now)
            assertThat(connections.find(UserId(b))?.apiKeyRef).isNull()
        }
        assertThat(ownerCount("integration_secret", b)).isZero()
    }

    @Test
    fun `a key that does not belong to the connection's user cannot be referenced`() {
        UserScope.run(a) { connections.save(UserId(a), row(), sealed("a"), now) }

        assertThatThrownBy {
            postgres.owner.update("UPDATE coach_connection SET api_key_ref = 'ref-a' WHERE user_id = ?", b) // no row of b: nothing to update
            postgres.owner.update(
                "INSERT INTO coach_connection (user_id, provider, base_url, model, api_key_ref, updated_at) VALUES (?, 'openai-compatible', 'http://x/', 'm', 'ref-a', now())", b,
            )
        }.isInstanceOf(DataAccessException::class.java)
    }

    // ------------------------------------------------------------------------------------------ the conversation

    @Test
    fun `a turn stores the user message and the coach reply together, with kind and proposal ids, and returns the reply`() {
        val reply = turn(a, "hoi", proposals = listOf(7L, 9L), kind = ChatKind.TOOL_LIMIT)

        assertThat(reply).matches { it.role == ChatRole.COACH && it.kind == ChatKind.TOOL_LIMIT && it.proposalIds == listOf(7L, 9L) && it.createdAt == now && it.text == "antwoord op hoi" }
        val stored = UserScope.run(a) { messages.recent(UserId(a), 10) }
        assertThat(stored.map { it.role }).containsExactly(ChatRole.USER, ChatRole.COACH)
        assertThat(stored.map { it.kind }).containsExactly(ChatKind.TEXT, ChatKind.TOOL_LIMIT)
        assertThat(stored[0].proposalIds).isEmpty()
        assertThat(stored.last().id).isEqualTo(reply.id)
    }

    @Test
    fun `paging returns the newest messages oldest first, before is exclusive`() {
        repeat(4) { turn(a, "vraag $it") } // ids ascending, eight messages
        val ids = UserScope.run(a) { messages.recent(UserId(a), 100).map { it.id } }
        assertThat(ids).isSorted().hasSize(8)

        UserScope.run(a) {
            assertThat(messages.page(UserId(a), null, 3).map { it.id }).containsExactlyElementsOf(ids.takeLast(3))
            assertThat(messages.page(UserId(a), ids[5], 100).map { it.id }).containsExactlyElementsOf(ids.take(5))
            assertThat(messages.page(UserId(a), ids[5], 2).map { it.id }).containsExactly(ids[3], ids[4])
            assertThat(messages.page(UserId(a), null, 9).map { it.id }).describedAs("limit + 1 rows say there is nothing older").hasSize(8)
            assertThat(messages.page(UserId(a), ids[0], 10)).isEmpty()
        }
    }

    @Test
    fun `the daily count counts USER messages of the user inside the window only`() {
        val day = Instant.parse("2026-11-29T00:00:00Z")
        turn(a, "vannacht", at = day.plusSeconds(60))
        turn(a, "laat", at = day.plusSeconds(86_399))
        turn(a, "gisteren", at = day.minusSeconds(1))
        turn(a, "morgen", at = day.plusSeconds(86_400))
        turn(b, "andere gebruiker", at = day.plusSeconds(60))

        UserScope.run(a) {
            assertThat(messages.countUserMessages(UserId(a), day, day.plusSeconds(86_400))).isEqualTo(2)
            assertThat(messages.countUserMessages(UserId(a), day.minusSeconds(86_400), day)).isEqualTo(1)
        }
    }

    @Test
    fun `an unknown role or kind is refused by the schema`() {
        assertThatThrownBy { postgres.owner.update("INSERT INTO coach_message (user_id, role, text, created_at) VALUES (?, 'ROBOT', 'x', now())", a) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO coach_message (user_id, role, text, kind, created_at) VALUES (?, 'COACH', 'x', 'WHISPER', now())", a) }.isInstanceOf(DataAccessException::class.java)
    }

    // ------------------------------------------------------------------------------------------ server_setting

    @Test
    fun `a server setting is global, put replaces, get reads it in any scope, delete removes it`() {
        assertThat(settings.get("mealie.defaultUrl")).isNull()

        settings.put("mealie.defaultUrl", "http://mealie:9000", now)
        settings.put("mealie.defaultUrl", "http://mealie:9001", now.plusSeconds(5))

        UserScope.run(a) { assertThat(settings.get("mealie.defaultUrl")).isEqualTo("http://mealie:9001") }
        UserScope.run(b) { assertThat(settings.get("mealie.defaultUrl")).isEqualTo("http://mealie:9001") }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM server_setting", Long::class.java)).isEqualTo(1L)
        assertThat(postgres.owner.queryForObject("SELECT secret FROM server_setting", Boolean::class.java)).isFalse()
        settings.delete("mealie.defaultUrl")
        assertThat(settings.get("mealie.defaultUrl")).isNull()
    }
}
