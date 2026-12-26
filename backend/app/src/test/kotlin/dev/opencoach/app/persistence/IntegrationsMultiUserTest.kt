package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.integrations.AddFeedResult
import dev.opencoach.app.integrations.LinkStatus
import dev.opencoach.app.integrations.RecipeRow
import dev.opencoach.app.integrations.SealedSecret
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.INTEGRATION_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.port.BusyInterval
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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * ADR 0019 pattern for the V15 tables (ADR 0021 section 8): row-level security on the app's DataSource, the explicit
 * `user_id` of every repository statement on the owner connection (which bypasses RLS), the user-delete cascade, and
 * the repository's round trip. Not a `@PersistenceTest` (that would run as the owner); rows are seeded and removed over
 * the owner connection.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcIntegrationRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class IntegrationsMultiUserTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val repository: JdbcIntegrationRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-29T10:00:00Z")
    private val from = Instant.parse("2026-11-29T00:00:00Z")
    private val to = Instant.parse("2026-12-20T00:00:00Z")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java,
            name,
        ),
    )

    private fun sealed(text: String) = SealedSecret(ByteArray(12) { 1 }, text.toByteArray())

    private fun seed(user: Long, who: String, feedId: Long) {
        val o = postgres.owner
        o.update("INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, ?, 'CALENDAR_FEED', ?, ?, now())", user, "$who-feed", ByteArray(12), "$who-c".toByteArray())
        o.update("INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, ?, 'MEALIE_TOKEN', ?, ?, now())", user, "$who-token", ByteArray(12), "$who-t".toByteArray())
        o.update("INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) VALUES (?, ?, ?, ?, 'OK', now())", user, feedId, "$who-label", "$who-feed")
        o.update(
            "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day) VALUES (?, ?, '2026-12-01T09:00:00Z', '2026-12-01T10:00:00Z', false)",
            user, feedId,
        )
        o.update("INSERT INTO mealie_connection (user_id, base_url, secret_ref, status, created_at) VALUES (?, ?, ?, 'OK', now())", user, "http://$who.example", "$who-token")
        o.update("INSERT INTO mealie_recipe (user_id, recipe_id, slug, name, tags, raw, synced_at) VALUES (?, ?, 's', ?, '{}', '{}', now())", user, "r-$who", "$who-recipe")
    }

    @BeforeEach
    fun setUp() {
        clean()
        a = user("integrations-a")
        b = user("integrations-b")
        seed(a, "a", 11)
        seed(b, "b", 22)
    }

    /** DELETE, not TRUNCATE: see [UserScopeTest]. Children first. */
    @AfterEach
    fun clean() {
        listOf("calendar_busy", "mealie_recipe", "mealie_connection", "calendar_feed", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
        // Other test classes of the shared container draw feed ids too; the seeds here use small explicit ids.
        postgres.owner.execute("ALTER TABLE calendar_feed ALTER COLUMN id RESTART WITH 1000")
    }

    private fun counts(template: JdbcTemplate = jdbc): Map<String, Long> =
        INTEGRATION_TABLES.associateWith { template.queryForObject("SELECT count(*) FROM $it", Long::class.java) ?: -1L }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `without a scope no integration row is visible and no write gets through, with a scope only the own rows are`() {
        assertThat(counts().values).containsOnly(0L)
        assertThatThrownBy { repository.saveMealie(UserId(a), "http://x.example", "new", sealed("x"), now) }.isInstanceOf(DataAccessException::class.java)
        INTEGRATION_TABLES.forEach { assertThat(jdbc.update("DELETE FROM $it")).describedAs(it).isZero() }

        // Positive pair: the rows exist, and each scope sees exactly its own.
        assertThat(INTEGRATION_TABLES.map { ownerCount(it, a) + ownerCount(it, b) }).describedAs("rows exist").allSatisfy { assertThat(it).isGreaterThanOrEqualTo(2) }
        assertThat(UserScope.run(a) { counts() }).containsEntry("calendar_feed", 1L).containsEntry("integration_secret", 2L).containsEntry("mealie_recipe", 1L)
        assertThat(UserScope.run(b) { jdbc.queryForList("SELECT label FROM calendar_feed", String::class.java) }).containsExactly("b-label")
        assertThat(UserScope.run(a) { jdbc.queryForList("SELECT base_url FROM mealie_connection", String::class.java) }).containsExactly("http://a.example")
    }

    @Test
    fun `a scope cannot write a row for another user, on every table`() {
        UserScope.run(b) {
            val inserts = mapOf(
                "integration_secret" to "INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES ($a, 'x', 'CALENDAR_FEED', '\\x000000000000000000000000'::bytea, '\\x01'::bytea, now())",
                "calendar_feed" to "INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) VALUES ($a, 99, 'x', 'a-feed', 'OK', now())",
                "calendar_busy" to "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day) VALUES ($a, 11, '2026-12-02T09:00:00Z', '2026-12-02T10:00:00Z', false)",
                "mealie_connection" to "INSERT INTO mealie_connection (user_id, base_url, secret_ref, status, created_at) VALUES ($a, 'http://x.example', 'a-token', 'OK', now())",
                "mealie_recipe" to "INSERT INTO mealie_recipe (user_id, recipe_id, slug, name, tags, raw, synced_at) VALUES ($a, 'zz', 's', 'x', '{}', '{}', now())",
            )
            inserts.forEach { (table, sql) ->
                assertThatThrownBy { jdbc.update(sql) }.describedAs(table).isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
            }
            assertThatThrownBy { jdbc.update("UPDATE calendar_feed SET user_id = ?", a) }.hasStackTraceContaining("row-level security")
        }

        assertThat(INTEGRATION_TABLES.map { ownerCount(it, a) }).containsExactly(2L, 1L, 1L, 1L, 1L)
    }

    @Test
    fun `deleting a user removes all their integration rows and nobody else's`() {
        val doomed = user("integrations-doomed")
        seed(doomed, "d", 33)
        assertThat(INTEGRATION_TABLES.map { ownerCount(it, doomed) }).allSatisfy { assertThat(it).isPositive() }

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", doomed)

        assertThat(INTEGRATION_TABLES.map { ownerCount(it, doomed) }).containsOnly(0L)
        assertThat(INTEGRATION_TABLES.map { ownerCount(it, a) }).containsExactly(2L, 1L, 1L, 1L, 1L)
        assertThat(INTEGRATION_TABLES.map { ownerCount(it, b) }).containsExactly(2L, 1L, 1L, 1L, 1L)
    }

    @Test
    fun `a feed and a Mealie connection need a secret of the same user, a ciphertext needs a 96-bit nonce`() {
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) VALUES (?, 77, 'x', 'b-feed', 'OK', now())", a)
        }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, 'short', 'CALENDAR_FEED', ?, ?, now())", a, ByteArray(8), ByteArray(4))
        }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, 'bad', 'OTHER', ?, ?, now())", a, ByteArray(12), ByteArray(4))
        }.isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a secret round trips as bytes and the stored ciphertext is exactly what was given`() {
        UserScope.run(a) {
            val result = repository.addFeed(UserId(a), "Werk", "ref-1", sealed("sealed-bytes"), 5, now)
            assertThat(result).isInstanceOf(AddFeedResult.Added::class.java)
        }

        val stored = UserScope.run(a) { repository.secret(UserId(a), "ref-1") }
        assertThat(stored?.ciphertext).isEqualTo("sealed-bytes".toByteArray())
        assertThat(stored?.nonce).hasSize(12)
        assertThat(UserScope.run(b) { repository.secret(UserId(b), "ref-1") }).isNull()
        assertThat(UserScope.run(b) { repository.secret(UserId(b), "a-feed") }).describedAs("another user's ref").isNull()
    }

    @Test
    fun `at most five feeds per user, and a user at the limit does not block another`() {
        UserScope.run(a) {
            (2..5).forEach { assertThat(repository.addFeed(UserId(a), "f$it", "ref-$it", sealed("x"), 5, now)).isInstanceOf(AddFeedResult.Added::class.java) }
            assertThat(repository.addFeed(UserId(a), "sixth", "ref-6", sealed("x"), 5, now)).isEqualTo(AddFeedResult.TooMany)
            assertThat(repository.feeds(UserId(a))).hasSize(5)
        }
        assertThat(ownerCount("integration_secret", a)).describedAs("the refused feed left no secret").isEqualTo(6L) // 5 feeds + the Mealie token
        UserScope.run(b) { assertThat(repository.addFeed(UserId(b), "b2", "b-ref-2", sealed("x"), 5, now)).isInstanceOf(AddFeedResult.Added::class.java) }
    }

    @Test
    fun `a good fetch replaces the feed's intervals, a failed one keeps them and the last good time`() {
        val interval = BusyInterval(Instant.parse("2026-12-03T09:00:00Z"), Instant.parse("2026-12-03T10:00:00Z"), false)
        val allDay = BusyInterval(Instant.parse("2026-12-05T00:00:00Z"), Instant.parse("2026-12-06T00:00:00Z"), true)
        UserScope.run(a) {
            assertThat(repository.replaceBusy(UserId(a), 11, listOf(interval, allDay, interval), now)).isTrue()
            assertThat(repository.busy(UserId(a), from, to)).containsExactly(
                BusyInterval(Instant.parse("2026-12-03T09:00:00Z"), Instant.parse("2026-12-03T10:00:00Z"), false), allDay,
            )

            repository.markFeedFailed(UserId(a), 11, "HTTP_404")

            assertThat(repository.busy(UserId(a), from, to)).hasSize(2)
            val feed = checkNotNull(repository.feed(UserId(a), 11))
            assertThat(feed.status).isEqualTo(LinkStatus.FAILED)
            assertThat(feed.errorCode).isEqualTo("HTTP_404")
            assertThat(feed.lastFetchedAt).isEqualTo(now)

            assertThat(repository.replaceBusy(UserId(a), 11, emptyList(), now.plusSeconds(60))).isTrue()
            assertThat(repository.busy(UserId(a), from, to)).isEmpty()
            assertThat(checkNotNull(repository.feed(UserId(a), 11)).status).isEqualTo(LinkStatus.OK)
            assertThat(repository.replaceBusy(UserId(a), 999, listOf(interval), now)).describedAs("a feed that is gone").isFalse()
        }
        assertThat(UserScope.run(b) { repository.busy(UserId(b), from, to) }).describedAs("B's own interval").hasSize(1)
    }

    @Test
    fun `busy intervals are limited to the range asked for and the repository names its user on the owner connection too`() {
        val onOwner = JdbcIntegrationRepository(NamedParameterJdbcTemplate(checkNotNull(postgres.owner.dataSource)))

        assertThat(onOwner.busy(UserId(a), from, to)).hasSize(1)
        assertThat(onOwner.busy(UserId(a), Instant.parse("2026-12-01T10:00:00Z"), to)).describedAs("ends exactly at the start of the range").isEmpty()
        assertThat(onOwner.busy(UserId(a), from, Instant.parse("2026-12-01T09:00:00Z"))).describedAs("starts exactly at the end of the range").isEmpty()
        assertThat(onOwner.busy(UserId(Long.MAX_VALUE), from, to)).isEmpty()
        assertThat(onOwner.feeds(UserId(a)).map { it.label }).containsExactly("a-label")
        assertThat(onOwner.recipes(UserId(b)).map { it.name }).containsExactly("b-recipe")
        assertThat(onOwner.mealie(UserId(a))?.baseUrl).isEqualTo("http://a.example")
    }

    @Test
    fun `recipes are replaced as a set with tags and calories, a failed fetch keeps them, a deleted connection takes them along`() {
        val recipes = listOf(
            RecipeRow("r1", "linzensoep", "Linzensoep", listOf("soep", "vegetarisch"), 320.0, """{"id":"r1"}"""),
            RecipeRow("r2", null, "Hutspot", emptyList(), null, """{"id":"r2"}"""),
        )
        UserScope.run(a) {
            assertThat(repository.replaceRecipes(UserId(a), recipes, now)).isTrue()
            assertThat(repository.recipes(UserId(a)).map { it.name }).containsExactly("Hutspot", "Linzensoep")
            val soup = repository.recipes(UserId(a)).single { it.id == "r1" }
            assertThat(soup.tags).containsExactly("soep", "vegetarisch")
            assertThat(soup.kcalPerServing).isEqualTo(320.0)
            assertThat(repository.recipes(UserId(a)).single { it.id == "r2" }.kcalPerServing).isNull()
            assertThat(checkNotNull(repository.mealie(UserId(a))).recipeCount).isEqualTo(2)

            repository.markMealieFailed(UserId(a), "UNREACHABLE")
            assertThat(repository.recipes(UserId(a))).hasSize(2)
            assertThat(checkNotNull(repository.mealie(UserId(a))).status).isEqualTo(LinkStatus.FAILED)

            repository.deleteMealie(UserId(a))
            assertThat(repository.recipes(UserId(a))).isEmpty()
            assertThat(repository.mealie(UserId(a))).isNull()
            assertThat(repository.secret(UserId(a), "a-token")).describedAs("the token goes with the connection").isNull()
            assertThat(repository.replaceRecipes(UserId(a), recipes, now)).describedAs("no connection: nothing written").isFalse()
            assertThat(repository.recipes(UserId(a))).isEmpty()
        }
        assertThat(UserScope.run(b) { repository.recipes(UserId(b)) }).hasSize(1)
    }

    @Test
    fun `saving Mealie again replaces the address and the old token`() {
        UserScope.run(a) {
            repository.saveMealie(UserId(a), "http://new.example", "a-token-2", sealed("new"), now)

            val connection = checkNotNull(repository.mealie(UserId(a)))
            assertThat(connection.baseUrl).isEqualTo("http://new.example")
            assertThat(connection.secretRef).isEqualTo("a-token-2")
            assertThat(connection.status).isEqualTo(LinkStatus.PENDING)
            assertThat(repository.secret(UserId(a), "a-token")).isNull()
            assertThat(repository.secret(UserId(a), "a-token-2")?.ciphertext).isEqualTo("new".toByteArray())
        }
    }

    @Test
    fun `deleting a feed removes its intervals and its secret, and never another user's feed`() {
        UserScope.run(a) {
            assertThat(repository.deleteFeed(UserId(a), 22, now)).describedAs("B's feed id").isFalse()
            assertThat(repository.deleteFeed(UserId(a), 11, now)).isTrue()
            assertThat(repository.deleteFeed(UserId(a), 11, now)).isFalse()
        }

        assertThat(ownerCount("calendar_feed", a)).isZero()
        assertThat(ownerCount("calendar_busy", a)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret WHERE user_id = ? AND kind = 'CALENDAR_FEED'", Long::class.java, a)).isZero()
        assertThat(ownerCount("calendar_feed", b)).isEqualTo(1L)
        assertThat(ownerCount("calendar_busy", b)).isEqualTo(1L)
    }
}
