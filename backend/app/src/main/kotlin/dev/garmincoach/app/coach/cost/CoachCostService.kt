package dev.garmincoach.app.coach.cost

import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.model.UserId
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class CostBasis { MEASURED, ESTIMATE }

enum class CostState { PRICED, LOCAL, UNKNOWN_PRICE }

enum class PriceSource { USER, ENV, TABLE }

/** `cost` of `GET/PUT /api/coach/connection` and `POST /api/coach/connection/estimate` (ADR 0043 section 5). */
data class Cost(
    val basis: CostBasis,
    val state: CostState,
    val eurPerMonth: BigDecimal?,
    /** MEASURED only. */
    val days: Int?,
    /** MEASURED only. */
    val calls: Int?,
    val priceSource: PriceSource?,
    val inputUsdPerMillion: BigDecimal?,
    val outputUsdPerMillion: BigDecimal?,
    val pricesAsOf: LocalDate,
    val usdToEur: BigDecimal,
)

/** One answered call as read back (ADR 0043): counts null = the provider reported none. [cachedTokens] is the part of [inputTokens] read from the prompt cache. */
data class ModelUsageRow(
    val recordedAt: Instant, val purpose: ModelPurpose, val model: String, val inputTokens: Long?, val outputTokens: Long?, val cachedTokens: Long? = null,
)

/** What [CoachCostService] reads of the recorded usage (one user's rows only, inside that user's scope). */
interface ModelUsageReads {
    /** The user's rows from [from] on. */
    fun since(userId: UserId, from: Instant): List<ModelUsageRow>
}

/** No exponent and no trailing zeros in the JSON (`0.35`, `10`, `0`). */
internal fun BigDecimal.plain(): BigDecimal = stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }

/** The price the person (UI, [PriceSource.USER]) or the server environment ([PriceSource.ENV]) set for the main model. */
data class OwnPrice(val price: Price, val source: PriceSource)

/**
 * ADR 0043 sections 4 and 5 (C5-C8): what the coach costs per month, in euro. MEASURED from the first recorded call (over the days measured so
 * far, at most 30, in [zone]), ESTIMATE from the typical-use table only for a connection without any recorded call and for the link form.
 * Pure reads; nothing here calls a model or writes.
 */
class CoachCostService(private val usage: ModelUsageReads, private val zone: ZoneId, private val clock: Clock) {

    /** The cost of the linked connection of [userId]; call inside that user's scope. */
    fun forConnection(userId: UserId, baseUrl: String?, model: String?, own: OwnPrice?, fallbackModel: String? = null): Cost {
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val main = resolveMain(model, baseUrl, own, today)
        // C15: only the current main or backup model's rows count; the old model's use never shows as the new model's cost,
        // and the days are counted from that model's first call, not from an older model's (rows live at most 90 days, C3).
        val current = listOfNotNull(model, fallbackModel).filter { it.isNotBlank() }.map(ModelPrices::normalise).toSet()
        val kept = usage.since(userId, today.minusDays(RETENTION_DAYS - 1).atStartOfDay(zone).toInstant())
            .filter { ModelPrices.normalise(it.model) in current }
        val first = kept.minOfOrNull { it.recordedAt } ?: return estimateCost(main)
        val days = ChronoUnit.DAYS.between(LocalDate.ofInstant(first, zone), today).plus(1).coerceIn(1, MEASURE_DAYS)
        val windowStart = today.minusDays(days - 1).atStartOfDay(zone).toInstant()
        val rows = kept.filter { !it.recordedAt.isBefore(windowStart) }
        if (rows.isEmpty()) return estimateCost(main)
        val eur = when (main) {
            is Resolved.Priced -> rows.fold(BigDecimal.ZERO) { sum, row -> sum + usd(row, resolveRow(row.model, model, main, baseUrl, today)) }
                .multiply(ModelPrices.USD_TO_EUR).multiply(BigDecimal(MEASURE_DAYS)).divide(BigDecimal(days), WORK_SCALE, RoundingMode.HALF_UP).money()
            Resolved.Local -> BigDecimal.ZERO
            Resolved.Unknown -> null
        }
        return cost(CostBasis.MEASURED, main, eur, days.toInt(), rows.size)
    }

    /** The typical-use estimate for a model being picked (the link form); [model] must not be blank. */
    fun estimate(baseUrl: String?, model: String, own: OwnPrice?): Cost =
        estimateCost(resolveMain(model, baseUrl, own, LocalDate.ofInstant(clock.instant(), zone)))

    private fun estimateCost(main: Resolved): Cost {
        val eur = when (main) {
            is Resolved.Priced -> TypicalUsage.MONTH.fold(BigDecimal.ZERO) { sum, call -> sum + usd(call.calls.toLong(), call.inputTokens, call.outputTokens, main.price) }
                .multiply(ModelPrices.USD_TO_EUR).money()
            Resolved.Local -> BigDecimal.ZERO
            Resolved.Unknown -> null
        }
        return cost(CostBasis.ESTIMATE, main, eur, null, null)
    }

    private fun cost(basis: CostBasis, main: Resolved, eur: BigDecimal?, days: Int?, calls: Int?): Cost {
        val priced = main as? Resolved.Priced
        return Cost(
            basis = basis,
            state = when (main) {
                is Resolved.Priced -> CostState.PRICED
                Resolved.Local -> CostState.LOCAL
                Resolved.Unknown -> CostState.UNKNOWN_PRICE
            },
            eurPerMonth = eur?.plain(), days = days, calls = calls, priceSource = priced?.source,
            inputUsdPerMillion = priced?.price?.inputUsdPerMillion?.plain(), outputUsdPerMillion = priced?.price?.outputUsdPerMillion?.plain(),
            pricesAsOf = ModelPrices.PRICES_AS_OF, usdToEur = ModelPrices.USD_TO_EUR,
        )
    }

    /** C5: the own price (of the main model only), then the table, then LOCAL, else unknown. */
    private fun resolveMain(model: String?, baseUrl: String?, own: OwnPrice?, today: LocalDate): Resolved {
        if (own != null) return Resolved.Priced(own.price, own.source)
        model?.takeIf { it.isNotBlank() }?.let { ModelPrices.lookup(it, today) }?.let { return Resolved.Priced(it, PriceSource.TABLE) }
        return if (ModelPrices.isLocal(baseUrl)) Resolved.Local else Resolved.Unknown
    }

    /** C6: a row is priced by the model that answered; one without a price of its own takes the main model's. */
    private fun resolveRow(rowModel: String, mainModel: String?, main: Resolved, baseUrl: String?, today: LocalDate): Resolved {
        if (rowModel == mainModel?.trim()) return main
        ModelPrices.lookup(rowModel, today)?.let { return Resolved.Priced(it, PriceSource.TABLE) }
        return if (ModelPrices.isLocal(baseUrl)) Resolved.Local else main
    }

    /** A row without counts costs its purpose's typical per-call tokens (C8); its cached input costs the cached price, when there is one (C19). */
    private fun usd(row: ModelUsageRow, price: Resolved): BigDecimal {
        if (price !is Resolved.Priced) return BigDecimal.ZERO
        val typical = TypicalUsage.PER_PURPOSE.getValue(row.purpose)
        val cached = row.inputTokens?.let { input -> row.cachedTokens?.coerceIn(0, input) } ?: 0
        return usd(1, row.inputTokens ?: typical.inputTokens, row.outputTokens ?: typical.outputTokens, price.price, cached)
    }

    /** [cached] is the part of [input] read from the provider's cache. */
    private fun usd(calls: Long, input: Long, output: Long, price: Price, cached: Long = 0): BigDecimal =
        (
            price.inputUsdPerMillion.multiply(BigDecimal(input - cached)) +
                (price.cachedInputUsdPerMillion ?: price.inputUsdPerMillion).multiply(BigDecimal(cached)) +
                price.outputUsdPerMillion.multiply(BigDecimal(output))
            ).multiply(BigDecimal(calls)).divide(MILLION, WORK_SCALE, RoundingMode.HALF_UP)

    private fun BigDecimal.money(): BigDecimal = setScale(2, RoundingMode.HALF_UP)

    private sealed interface Resolved {
        data class Priced(val price: Price, val source: PriceSource) : Resolved
        data object Local : Resolved
        data object Unknown : Resolved
    }

    private companion object {
        const val MEASURE_DAYS = 30L

        /** C3: rows are kept 90 days, so the first call of the current model is within them. */
        const val RETENTION_DAYS = 90L
        const val WORK_SCALE = 10
        val MILLION = BigDecimal(1_000_000)
    }
}
