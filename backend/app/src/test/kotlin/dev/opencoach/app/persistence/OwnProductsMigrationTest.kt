package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.BarcodeTakenException
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.OwnProductDraft
import dev.opencoach.core.food.OwnSnapshot
import dev.opencoach.core.food.Per100
import dev.opencoach.core.model.UserId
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
import java.time.LocalDate

/**
 * V41 (ADR 0022 F28.1) on a real Postgres: `food_own_product` under the ADR 0019 rules (row-level security, user cascade, no default on
 * `user_id`), the source CHECK that accepts OWN, the entry's link that is cleared when its product goes (`ON DELETE SET NULL (own_product_id)`),
 * the snapshot an OWN entry needs, and the round trips of [JdbcOwnProductRepository] and the entry columns.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcOwnProductRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OwnProductsMigrationTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val food: JdbcFoodRepository,
    private val own: JdbcOwnProductRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-12-03T09:00:00Z")
    private val day = LocalDate.parse("2026-12-03")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("own-a")
        b = user("own-b")
    }

    @AfterEach
    fun clean() {
        listOf("food_entry", "food_own_product").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    private val draft = OwnProductDraft("Mijn granola", "Huismerk", "8710400000011", FoodUnit.GRAM, Per100(400.0, 10.0, 60.0, 14.0))
    private val snapshot = OwnSnapshot(FoodUnit.GRAM, "Huismerk", Per100(400.0, 10.0, 60.0, 14.0))

    private fun ownEntry(productId: Long?, snap: OwnSnapshot? = snapshot) = NewFoodEntry(
        day, FoodSlot.BREAKFAST, FoodSource.OWN, "Mijn granola", 50.0, FoodUnit.GRAM, 200.0, 5.0, 30.0, 7.0, null, null, null,
        ownProductId = productId, ownSnapshot = snap,
    )

    @Test
    fun `a product round-trips with its optional parts, lists by name and finds its barcode`() {
        UserScope.run(a) {
            val granola = own.insert(UserId(a), draft, now)
            val bare = own.insert(UserId(a), OwnProductDraft("appeltaart", null, null, FoodUnit.MILLILITRE, Per100(250.0, null, null, null, null)), now)
            val beer = own.insert(UserId(a), OwnProductDraft("Bier", null, "123456", FoodUnit.MILLILITRE, Per100(43.0, 0.5, 3.6, 0.0, 3.9)), now)

            assertThat(own.find(UserId(a), granola.id)).isEqualTo(granola)
            assertThat(granola).matches { it.name == "Mijn granola" && it.brand == "Huismerk" && it.barcode == "8710400000011" && it.per100 == Per100(400.0, 10.0, 60.0, 14.0, null) }
            assertThat(bare).matches { it.brand == null && it.barcode == null && it.unit == FoodUnit.MILLILITRE && it.per100.proteinG == null }
            assertThat(own.list(UserId(a)).map { it.name }).containsExactly("appeltaart", "Bier", "Mijn granola") // case-insensitive by name
            assertThat(own.byBarcode(UserId(a), "123456")).isEqualTo(beer)
            assertThat(own.byBarcode(UserId(a), "999999")).isNull()
            assertThat(own.count(UserId(a))).isEqualTo(3)
            assertThat(own.update(UserId(a), bare.id, draft.copy(barcode = null, name = "Taart"), now.plusSeconds(60))).matches { it?.name == "Taart" && it.id == bare.id }
            assertThat(own.update(UserId(a), 424242, draft, now)).isNull()
            assertThat(own.delete(UserId(a), bare.id)).isTrue()
            assertThat(own.delete(UserId(a), bare.id)).isFalse()
        }
    }

    @Test
    fun `a barcode is unique per user, the same barcode of another user is fine, and the database says so`() {
        UserScope.run(a) {
            own.insert(UserId(a), draft, now)
            assertThatThrownBy { own.insert(UserId(a), draft.copy(name = "Dubbel"), now) }.isInstanceOf(BarcodeTakenException::class.java)
            val other = own.insert(UserId(a), draft.copy(name = "Ander", barcode = "8710400000028"), now)
            assertThatThrownBy { own.update(UserId(a), other.id, draft.copy(name = "Ander"), now) }.isInstanceOf(BarcodeTakenException::class.java)
            assertThat(own.insert(UserId(a), draft.copy(name = "Zonder 1", barcode = null), now).barcode).isNull()
            assertThat(own.insert(UserId(a), draft.copy(name = "Zonder 2", barcode = null), now).barcode).describedAs("no barcode never collides").isNull()
        }
        UserScope.run(b) { assertThat(own.insert(UserId(b), draft, now).barcode).isEqualTo("8710400000011") }
    }

    @Test
    fun `the checks of the table refuse what core refuses`() {
        fun insert(columns: String, values: String) =
            postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at$columns) VALUES (?, 'x', 'g', 100, now(), now()$values)", a)

        assertThat(insert("", "")).isEqualTo(1)
        assertThat(insert(", barcode", ", '123456'")).isEqualTo(1)
        listOf(", barcode" to ", '12345'", ", barcode" to ", '123456789012345'", ", barcode" to ", '12345a'", ", protein_per_100" to ", -0.1", ", fat_per_100" to ", 100.1",
            ", alcohol_per_100" to ", 101", ", carbs_per_100" to ", -1").forEach { (column, value) ->
            assertThatThrownBy { insert(column, value) }.describedAs("$column$value").isInstanceOf(DataAccessException::class.java)
        }
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'x', 'serving', 100, now(), now())", a) }
            .isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'x', 'g', 900.1, now(), now())", a) }
            .isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, '', 'g', 100, now(), now())", a) }
            .isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_own_product (name, unit, kcal_per_100, created_at, updated_at) VALUES ('x', 'g', 100, now(), now())") }
            .describedAs("no default on user_id (ADR 0019 U19)").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `the source check accepts OWN`() {
        UserScope.run(a) {
            val product = own.insert(UserId(a), draft, now)
            val saved = food.insert(UserId(a), ownEntry(product.id), now)

            assertThat(saved.source).isEqualTo(FoodSource.OWN)
            assertThat(food.entry(UserId(a), saved.id)).matches { it != null && it.ownProductId == product.id && it.ownSnapshot == snapshot && it.source == FoodSource.OWN }
        }
        // The other five (and GARMIN) still pass, an unknown source does not.
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, '2026-12-03', 'LUNCH', 'MYSTERY', 'x', 1, now(), now())", a)
        }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_source_check")
        listOf("OFF", "MEALIE", "PLANNED", "ESTIMATE", "QUICK").forEach {
            assertThat(postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, '2026-12-03', 'LUNCH', '$it', 'x', 1, now(), now())", a)).isEqualTo(1)
        }
    }

    @Test
    fun `an OWN entry needs a snapshot`() {
        UserScope.run(a) {
            val product = own.insert(UserId(a), draft, now)

            assertThatThrownBy { food.insert(UserId(a), ownEntry(product.id, snap = null), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_own_snapshot")
            // An entry of another source needs none and carries none.
            assertThat(food.insert(UserId(a), ownEntry(null, null).copy(source = FoodSource.QUICK), now).ownSnapshot).isNull()
            // A snapshot without a product is fine: that is what an entry of a deleted product is.
            assertThat(food.insert(UserId(a), ownEntry(null), now)).matches { it.ownProductId == null && it.ownSnapshot == snapshot }
        }
    }

    @Test
    fun `deleting an own product keeps its entries and clears their link`() {
        UserScope.run(a) {
            val product = own.insert(UserId(a), draft, now)
            val other = own.insert(UserId(a), draft.copy(name = "Blijft", barcode = null), now)
            val entry = food.insert(UserId(a), ownEntry(product.id), now)
            val staying = food.insert(UserId(a), ownEntry(other.id), now)

            assertThat(own.delete(UserId(a), product.id)).isTrue()

            assertThat(food.entry(UserId(a), entry.id)).matches { it != null && it.ownProductId == null && it.ownSnapshot == snapshot && it.kcal == 200.0 }
            assertThat(food.entry(UserId(a), staying.id)?.ownProductId).isEqualTo(other.id)
        }
        // user_id stayed: only the product column was cleared (both entries are still the user's own).
        assertThat(ownerCount("food_entry", a)).isEqualTo(2L)
    }

    @Test
    fun `an entry cannot point at another user's product`() {
        val theirs = UserScope.run(b) { own.insert(UserId(b), draft, now) }

        assertThatThrownBy {
            postgres.owner.update(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, own_product_id, own_snapshot, created_at, updated_at) " +
                    "VALUES (?, '2026-12-03', 'LUNCH', 'OWN', 'x', 1, ?, '{}'::jsonb, now(), now())",
                a, theirs.id,
            )
        }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_own_product_fk")
    }

    @Test
    fun `a replace of an OWN entry never changes its link or snapshot`() {
        UserScope.run(a) {
            val product = own.insert(UserId(a), draft, now)
            val entry = food.insert(UserId(a), ownEntry(product.id), now)

            val replaced = food.replace(UserId(a), entry.id, ownEntry(null, snapshot.copy(brand = "Anders")).copy(amount = 100.0, kcal = 400.0), now)

            assertThat(replaced).matches { it != null && it.amount == 100.0 && it.ownProductId == product.id && it.ownSnapshot == snapshot }
        }
    }

    @Test
    fun `without a scope no product is visible and no write gets through, with a scope only the own rows are`() {
        postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'van a', 'g', 100, now(), now())", a)
        postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'van b', 'g', 100, now(), now())", b)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM food_own_product", Long::class.java)).describedAs("without a scope").isZero()
        assertThat(jdbc.update("DELETE FROM food_own_product")).isZero()
        assertThatThrownBy { own.insert(UserId(a), draft, now) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(own.list(UserId(b)).map { it.name }).containsExactly("van b")
            assertThat(own.list(UserId(a))).describedAs("another user's id in a scope still sees nothing of theirs").isEmpty()
            assertThat(own.delete(UserId(a), own.list(UserId(b)).single().id)).describedAs("B's product id under A's name is nobody's").isFalse()
        }
    }

    @Test
    fun `an own product of a deleted user is gone, a scope cannot write a product for another user`() {
        UserScope.run(b) {
            assertThatThrownBy { own.insert(UserId(a), draft, now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }
        assertThat(ownerCount("food_own_product", a)).isZero()
        postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'van a', 'g', 100, now(), now())", a)
        postgres.owner.update("INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'van b', 'g', 100, now(), now())", b)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount("food_own_product", a)).describedAs("an own product of a deleted user is gone").isZero()
        assertThat(ownerCount("food_own_product", b)).isEqualTo(1L)
    }
}
