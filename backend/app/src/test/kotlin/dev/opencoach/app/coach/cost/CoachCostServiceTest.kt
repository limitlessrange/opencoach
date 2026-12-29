package dev.opencoach.app.coach.cost

import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * ADR 0043 section 4 and C5-C8: the price precedence, the backup rule, MEASURED from the first recorded call (days in the sync zone) against
 * ESTIMATE, null counts at typical tokens, rounding. In-memory rows, no database.
 */
class CoachCostServiceTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val now = Instant.parse("2026-12-13T10:00:00Z") // 11:00 on 13 December in Amsterdam
    private val user = UserId(5)
    private val google = "https://generativelanguage.googleapis.com/v1beta/openai/"
    private val main = "gemini-3.5-flash-lite"

    private class Call(val at: Instant, val purpose: ModelPurpose, val model: String, val input: Long?, val output: Long?, val cached: Long?)

    /** One sum per call; CoachUsageMigrationTest has the query that adds them up. */
    private class Calls(val calls: List<Call>) : ModelUsageReads {
        override fun perDay(userId: UserId, from: LocalDate, zone: ZoneId): List<ModelUsageSum> = calls
            .map { ModelUsageSum(LocalDate.ofInstant(it.at, zone), it.purpose, it.model, 1, it.input, it.output, if (it.input == null) 0 else it.cached?.coerceIn(0, it.input) ?: 0) }
            .filter { it.day >= from }
    }

    private fun service(rows: List<Call> = emptyList(), zone: ZoneId = amsterdam, at: Instant = now) =
        CoachCostService(Calls(rows), zone, Clock.fixed(at, ZoneOffset.UTC))

    private fun row(at: String, model: String = main, input: Long? = 1_000_000, output: Long? = 100_000, purpose: ModelPurpose = ModelPurpose.CHAT, cached: Long? = null) =
        Call(Instant.parse(at), purpose, model, input, output, cached)

    private fun user(input: String, output: String) = OwnPrice(Price(BigDecimal(input), BigDecimal(output)), PriceSource.USER)

    private fun eur(cost: Cost) = checkNotNull(cost.eurPerMonth)

    // ------------------------------------------------------------------------------------------------ ESTIMATE

    @Test
    fun `without any recorded call the typical use of the table price is the estimate`() {
        val cost = service().forConnection(user, google, main, null)

        assertThat(cost.basis).isEqualTo(CostBasis.ESTIMATE)
        assertThat(cost.state).isEqualTo(CostState.PRICED)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("1.28")
        assertThat(cost.days).isNull()
        assertThat(cost.calls).isNull()
        assertThat(cost.priceSource).isEqualTo(PriceSource.TABLE)
        assertThat(cost.inputUsdPerMillion).isEqualByComparingTo("0.30")
        assertThat(cost.outputUsdPerMillion).isEqualByComparingTo("2.50")
        assertThat(cost.pricesAsOf.toString()).isEqualTo("2026-12-13")
        assertThat(cost.usdToEur).isEqualByComparingTo("0.9242")
    }

    @Test
    fun `only rows of the current model older than the 30-day window give the estimate`() {
        val cost = service(
            listOf(
                row("2026-11-01T09:00:00Z"),
                row("2026-11-10T09:00:00Z"),
                row("2026-12-13T09:00:00Z", model = "gemini-3.1-flash-lite"),
            ),
        ).forConnection(user, google, main, null)

        assertThat(cost.basis).isEqualTo(CostBasis.ESTIMATE)
        assertThat(cost.days).isNull()
        assertThat(cost.calls).isNull()
        assertThat(cost.eurPerMonth).isEqualByComparingTo("1.28")
    }

    @Test
    fun `the typical month of the ADR amounts to the euros it states for each model`() {
        fun estimate(model: String) = eur(service().estimate(google, model, null))

        assertThat(estimate("gemini-3.5-flash-lite")).isEqualByComparingTo("1.28")
        assertThat(estimate("gemini-3.1-flash-lite")).isEqualByComparingTo("0.94")
        assertThat(estimate("gemini-2.5-flash-lite")).isEqualByComparingTo("0.33")
        assertThat(estimate("gemini-3.8-flash")).isEqualByComparingTo("2.67")
        assertThat(estimate("gpt-5.4-mini")).isEqualByComparingTo("2.83")
        assertThat(estimate("claude-haiku-5-5")).isEqualByComparingTo("0.36")
        assertThat(estimate("claude-sonnet-5-5")).isEqualByComparingTo("7.12")
    }

    @Test
    fun `the table price of a date row applies by the clock's date`() {
        val after = service(at = Instant.parse("2027-01-02T10:00:00Z")).estimate(google, "gemini-3.8-flash", null)

        assertThat(after.inputUsdPerMillion).isEqualByComparingTo("1.50")
        assertThat(eur(after)).isGreaterThan(BigDecimal("5"))
    }

    // ------------------------------------------------------------------------------------------------ #225: a price change known beforehand

    @Test
    fun `a model whose table price changes says from when and what the typical month costs then`() {
        val cost = service().estimate(google, "gemini-3.8-flash", null)

        assertThat(cost.eurPerMonth).isEqualByComparingTo("2.67")
        assertThat(cost.nextPrice?.from).isEqualTo(LocalDate.parse("2027-01-01"))
        assertThat(cost.nextPrice?.eurPerMonth).isEqualByComparingTo("5.34")
        assertThat(cost.nextPrice?.eurPerMonth).isEqualByComparingTo(eur(service(at = Instant.parse("2027-01-02T10:00:00Z")).estimate(google, "gemini-3.8-flash", null)))
    }

    @Test
    fun `the measured amount at the later price is the same rows and days, the backup's later price too`() {
        val one = service(listOf(row("2026-12-13T08:00:00Z", model = "gemini-3.8-flash"))).forConnection(user, google, "gemini-3.8-flash", null)
        // (1 000 000 x 0.75 + 100 000 x 3.75) / 1e6 = 1.125 USD now, 2.25 USD from 2027; x 0.9242 x 30
        assertThat(one.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(one.eurPerMonth).isEqualByComparingTo("31.19")
        assertThat(one.nextPrice?.eurPerMonth).isEqualByComparingTo("62.38")

        val both = service(listOf(row("2026-12-13T07:00:00Z", model = "gemini-3.8-flash"), row("2026-12-13T08:00:00Z", model = "gemini-3.6-flash")))
            .forConnection(user, google, "gemini-3.8-flash", null, "gemini-3.6-flash")
        assertThat(both.eurPerMonth).isEqualByComparingTo("62.38")
        assertThat(both.nextPrice?.eurPerMonth).isEqualByComparingTo("124.77")
    }

    @Test
    fun `no later price with the user's or the server's own price, on or after the day itself, or for a model without a later row`() {
        val own = user("0.75", "3.75")
        assertThat(service().forConnection(user, google, "gemini-3.8-flash", own).nextPrice).isNull()
        assertThat(service().forConnection(user, google, "gemini-3.8-flash", OwnPrice(own.price, PriceSource.ENV)).nextPrice).isNull()
        assertThat(service(at = Instant.parse("2026-12-31T23:30:00Z")).estimate(google, "gemini-3.8-flash", null).nextPrice)
            .describedAs("already 1 January in Amsterdam").isNull()
        assertThat(service(at = Instant.parse("2027-02-01T10:00:00Z")).estimate(google, "gemini-3.8-flash", null).nextPrice).isNull()
        assertThat(service().estimate(google, main, null).nextPrice).isNull()
        assertThat(service().estimate("http://localhost:11434/v1/", "llama3.1:8b", null).nextPrice).isNull()
        assertThat(service().estimate(google, "sonar", null).nextPrice).isNull()
    }

    @Test
    fun `a later amount that rounds to the same is not sent`() {
        val cost = service(listOf(row("2026-12-13T08:00:00Z", model = "gemini-3.8-flash", input = 10, output = 1))).forConnection(user, google, "gemini-3.8-flash", null)

        assertThat(cost.eurPerMonth).isEqualByComparingTo("0")
        assertThat(cost.nextPrice).isNull()
    }

    @Test
    fun `the user's price beats the table and is the USER source`() {
        val cost = service().forConnection(user, google, main, user("0.35", "2.80"))

        assertThat(cost.priceSource).isEqualTo(PriceSource.USER)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("1.47")
        assertThat(cost.inputUsdPerMillion).isEqualByComparingTo("0.35")
        assertThat(cost.outputUsdPerMillion).isEqualByComparingTo("2.80")
    }

    @Test
    fun `an unknown model without a price has no amount, a state and no price`() {
        val cost = service().forConnection(user, "https://api.perplexity.ai/", "sonar", null)

        assertThat(cost.basis).isEqualTo(CostBasis.ESTIMATE)
        assertThat(cost.state).isEqualTo(CostState.UNKNOWN_PRICE)
        assertThat(cost.eurPerMonth).isNull()
        assertThat(cost.priceSource).isNull()
        assertThat(cost.inputUsdPerMillion).isNull()
        assertThat(cost.outputUsdPerMillion).isNull()
    }

    @Test
    fun `a model on a local server costs 0 and is LOCAL, a user price still wins`() {
        val local = service().forConnection(user, "http://localhost:11434/v1/", "llama3.1:8b", null)
        assertThat(local.state).isEqualTo(CostState.LOCAL)
        assertThat(local.eurPerMonth).isEqualByComparingTo("0")
        assertThat(local.priceSource).isNull()
        assertThat(local.inputUsdPerMillion).isNull()

        val priced = service().forConnection(user, "http://localhost:11434/v1/", "llama3.1:8b", user("1", "2"))
        assertThat(priced.state).isEqualTo(CostState.PRICED)
        assertThat(priced.priceSource).isEqualTo(PriceSource.USER)
    }

    @Test
    fun `a local proxy in front of a table model is priced, the table beats LOCAL`() {
        val cost = service().forConnection(user, "http://localhost:4000/v1/", main, null)

        assertThat(cost.state).isEqualTo(CostState.PRICED)
        assertThat(cost.priceSource).isEqualTo(PriceSource.TABLE)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("1.28")
    }

    @Test
    fun `an ENV price is the ENV source`() {
        val cost = service().forConnection(user, null, null, OwnPrice(Price(BigDecimal("0.30"), BigDecimal("2.50")), PriceSource.ENV))

        assertThat(cost.state).isEqualTo(CostState.PRICED)
        assertThat(cost.priceSource).isEqualTo(PriceSource.ENV)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("1.28")
    }

    // ------------------------------------------------------------------------------------------------ MEASURED

    @Test
    fun `one row today is MEASURED over 1 day, scaled by 30`() {
        val cost = service(listOf(row("2026-12-13T08:00:00Z"))).forConnection(user, google, main, null)

        assertThat(cost.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(cost.days).isEqualTo(1)
        assertThat(cost.calls).isEqualTo(1)
        // (1 000 000 x 0.30 + 100 000 x 2.50) / 1e6 = 0.55 USD, x 0.9242 x 30 / 1
        assertThat(cost.eurPerMonth).isEqualByComparingTo("15.25")
        assertThat(cost.priceSource).isEqualTo(PriceSource.TABLE)
    }

    @Test
    fun `a first call at 23-30 local yesterday is 2 days`() {
        val cost = service(listOf(row("2026-12-12T22:30:00Z"), row("2026-12-13T08:00:00Z"))).forConnection(user, google, main, null)

        assertThat(cost.days).isEqualTo(2)
        assertThat(cost.calls).isEqualTo(2)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("15.25") // 2 x 0.55 x 0.9242 x 30 / 2
    }

    @Test
    fun `the day is the date in the sync zone, not the UTC date of the first call`() {
        // 23:30 UTC on the 12th is 00:30 on the 13th in Amsterdam: the same local day as now, so 1 day, not 2.
        val inAmsterdam = service(listOf(row("2026-12-12T23:30:00Z"))).forConnection(user, google, main, null)
        val inUtc = service(listOf(row("2026-12-12T23:30:00Z")), zone = ZoneOffset.UTC).forConnection(user, google, main, null)

        assertThat(inAmsterdam.days).isEqualTo(1)
        assertThat(inUtc.days).isEqualTo(2)
    }

    @Test
    fun `45 days of rows are 30 days and only the window of the last 30 local days counts`() {
        val rows = listOf(row("2026-10-30T09:00:00Z")) + // 44 days ago: outside
            row("2026-11-13T22:59:00Z").let { listOf(it) } + // 23:59 local on 13 November: the day before the window starts, outside
            (0L..29L).map { row(Instant.parse("2026-12-13T08:00:00Z").minusSeconds(it * 86_400).toString()) } // one a day, 30 of them
        val cost = service(rows).forConnection(user, google, main, null)

        assertThat(cost.days).isEqualTo(30)
        assertThat(cost.calls).isEqualTo(30)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("15.25") // 30 x 0.55 x 0.9242 x 30 / 30
    }

    @Test
    fun `a row on the first minute of the first window day is in, the minute before is out`() {
        // today 13 December, window of 30 days starts 14 November 00:00 local = 13 November 23:00 UTC
        val rows = listOf(row("2026-10-01T09:00:00Z"), row("2026-11-13T22:59:59Z"), row("2026-11-13T23:00:00Z"))
        val cost = service(rows).forConnection(user, google, main, null)

        assertThat(cost.days).isEqualTo(30)
        assertThat(cost.calls).isEqualTo(1)
    }

    @Test
    fun `a row without counts costs the typical tokens of its purpose`() {
        val cost = service(listOf(row("2026-12-13T08:00:00Z", input = null, output = null, purpose = ModelPurpose.CHAT))).forConnection(user, google, main, null)

        // chat 12 000 in, 400 out: (12 000 x 0.30 + 400 x 2.50) / 1e6 = 0.0046 USD, x 0.9242 x 30
        assertThat(cost.eurPerMonth).isEqualByComparingTo("0.13")
        val week = service(listOf(row("2026-12-13T08:00:00Z", input = null, output = 4_000, purpose = ModelPurpose.REPAIR_WEEK))).forConnection(user, google, main, null)
        // repair week: typical input 10 000, the reported output 4 000: (10 000 x 0.30 + 4 000 x 2.50) / 1e6 = 0.013 USD
        assertThat(week.eurPerMonth).isEqualByComparingTo("0.36")
    }

    @Test
    fun `cached input costs the table's cached price, the rest of the input the normal price (C19)`() {
        fun eur(cached: Long?) = service(listOf(row("2026-12-13T08:00:00Z", cached = cached))).forConnection(user, google, main, null).eurPerMonth

        // (200 000 x 0.30 + 800 000 x 0.03 + 100 000 x 2.50) / 1e6 = 0.334 USD, x 0.9242 x 30
        assertThat(eur(800_000)).isEqualByComparingTo("9.26")
        assertThat(eur(null)).describedAs("no cached count reported").isEqualByComparingTo("15.25")
        assertThat(eur(0)).isEqualByComparingTo("15.25")
        assertThat(eur(2_000_000)).describedAs("never more cached than input: 0.03 + 0.25 = 0.28 USD").isEqualByComparingTo("7.76")
    }

    @Test
    fun `cached input costs the normal price with the user's own price and for a model without a cached price (C19)`() {
        fun eur(model: String, own: OwnPrice?, cached: Long?) =
            service(listOf(row("2026-12-13T08:00:00Z", model = model, cached = cached))).forConnection(user, google, model, own).eurPerMonth

        assertThat(eur(main, user("0.30", "2.50"), 800_000)).isEqualByComparingTo("15.25")
        assertThat(eur("claude-sonnet-5-5", null, 800_000)).isEqualByComparingTo(eur("claude-sonnet-5-5", null, null))
    }

    @Test
    fun `a cached count without an input count is ignored, the typical tokens count in full`() {
        val cost = service(listOf(row("2026-12-13T08:00:00Z", input = null, output = null, cached = 5_000))).forConnection(user, google, main, null)

        assertThat(cost.eurPerMonth).isEqualByComparingTo("0.13")
    }

    @Test
    fun `a tiny amount rounds to 0 and stays PRICED, the ADR's below-a-cent case`() {
        val cost = service(listOf(row("2026-12-13T08:00:00Z", input = 100, output = 10))).forConnection(user, google, main, null)

        assertThat(cost.state).isEqualTo(CostState.PRICED)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("0")
    }

    @Test
    fun `half a cent rounds up`() {
        // 317 500 000 input tokens at 1 USD per million, no output: 317.5 USD x 0.9242 x 30 = 8803.005 EUR
        val cost = service(listOf(row("2026-12-13T08:00:00Z", input = 317_500_000, output = 0))).forConnection(user, google, main, user("1", "0"))

        assertThat(cost.eurPerMonth).isEqualByComparingTo("8803.01")
    }

    @Test
    fun `a backup row is priced by the model that answered and counts for the connection (C15)`() {
        val backup = "gemini-3.1-flash-lite"
        val rows = listOf(row("2026-12-13T07:00:00Z", model = main), row("2026-12-13T08:00:00Z", model = backup))

        val cost = service(rows).forConnection(user, google, main, null, backup)

        // per row: main (0.30 + 0.25) = 0.55 USD; backup (0.25 + 0.15) = 0.40 USD -> 0.95 USD x 0.9242 x 30
        assertThat(cost.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(cost.calls).isEqualTo(2)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("26.34")
        assertThat(cost.inputUsdPerMillion).describedAs("the main model's price is shown").isEqualByComparingTo("0.30")
    }

    @Test
    fun `a backup row without a price of its own is priced at the main model's price`() {
        val rows = listOf(row("2026-12-13T07:00:00Z", model = main), row("2026-12-13T09:00:00Z", model = "a-backup-we-have-no-price-for"))

        val cost = service(rows).forConnection(user, google, main, null, "a-backup-we-have-no-price-for")

        // 2 x 0.55 USD x 0.9242 x 30
        assertThat(cost.eurPerMonth).isEqualByComparingTo("30.50")
    }

    @Test
    fun `rows of a model that is neither the main nor the backup do not count, and without any other row the cost is the estimate (C15)`() {
        val old = listOf(row("2026-12-12T08:00:00Z", model = "gemini-3.1-flash-lite"), row("2026-12-13T08:00:00Z", model = "gemini-3.1-flash-lite"))

        val switched = service(old).forConnection(user, "https://api.anthropic.com/v1/", "claude-sonnet-5-5", null)
        assertThat(switched.basis).isEqualTo(CostBasis.ESTIMATE)
        assertThat(switched.state).isEqualTo(CostState.PRICED)
        assertThat(switched.days).isNull()
        assertThat(switched.calls).isNull()

        val mixed = service(old + row("2026-12-13T09:00:00Z", model = "claude-sonnet-5-5"))
            .forConnection(user, "https://api.anthropic.com/v1/", "claude-sonnet-5-5", null)
        assertThat(mixed.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(mixed.calls).describedAs("only the new model's row").isEqualTo(1)
        assertThat(mixed.days).describedAs("counted from the new model's first call, not the old model's of yesterday").isEqualTo(1)
    }

    @Test
    fun `a row's model is matched like the table matches ids`() {
        val rows = listOf(row("2026-12-13T08:00:00Z", model = "models/gemini-3.5-flash-lite"))

        val cost = service(rows).forConnection(user, google, "gemini-3.5-flash-lite", null)

        assertThat(cost.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(cost.calls).isEqualTo(1)
    }

    @Test
    fun `the user's price is for the main model only, a backup in the table keeps its table price`() {
        val rows = listOf(row("2026-12-13T07:00:00Z", model = main), row("2026-12-13T08:00:00Z", model = "gemini-3.1-flash-lite"))

        val cost = service(rows).forConnection(user, google, main, user("1", "1"), "gemini-3.1-flash-lite")

        // main row: (1 000 000 + 100 000) / 1e6 = 1.10 USD; backup row 0.40 USD; 1.50 x 0.9242 x 30
        assertThat(cost.eurPerMonth).isEqualByComparingTo("41.59")
        assertThat(cost.priceSource).isEqualTo(PriceSource.USER)
    }

    @Test
    fun `with an unpriced main model there is no amount, though the calls and days are measured`() {
        val rows = listOf(row("2026-12-12T08:00:00Z", model = "sonar"), row("2026-12-13T08:00:00Z", model = "sonar-backup"))

        val cost = service(rows).forConnection(user, "https://api.perplexity.ai/", "sonar", null, "sonar-backup")

        assertThat(cost.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(cost.state).isEqualTo(CostState.UNKNOWN_PRICE)
        assertThat(cost.eurPerMonth).isNull()
        assertThat(cost.days).isEqualTo(2)
        assertThat(cost.calls).isEqualTo(2)
    }

    @Test
    fun `a model on a local server is 0 euros, measured`() {
        val rows = (0L..9L).map { row(Instant.parse("2026-12-13T08:00:00Z").minusSeconds(it * 86_400).toString(), model = "llama3.1:8b") }

        val cost = service(rows).forConnection(user, "http://localhost:11434/v1/", "llama3.1:8b", null)

        assertThat(cost.basis).isEqualTo(CostBasis.MEASURED)
        assertThat(cost.state).isEqualTo(CostState.LOCAL)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("0")
        assertThat(cost.days).isEqualTo(10)
        assertThat(cost.calls).isEqualTo(10)
    }

    @Test
    fun `an ENV fake model's rows are priced at the ENV price`() {
        val env = OwnPrice(Price(BigDecimal("0.30"), BigDecimal("2.50")), PriceSource.ENV)

        val cost = service(listOf(row("2026-12-13T08:00:00Z", model = "fake"))).forConnection(user, null, "fake", env)

        assertThat(cost.priceSource).isEqualTo(PriceSource.ENV)
        assertThat(cost.eurPerMonth).isEqualByComparingTo("15.25")
    }
}
