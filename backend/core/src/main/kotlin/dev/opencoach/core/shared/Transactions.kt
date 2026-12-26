package dev.opencoach.core.shared

/** Runs [block] in ONE transaction over every repository it touches (done mark + journal entry, ADR 0016 section 4). */
interface TransactionRunner {
    fun <T> run(block: () -> T): T
}

fun interface NestedTransaction {
    /**
     * Runs [block] in a savepoint of the surrounding transaction: when it throws, everything it wrote is rolled back to the
     * savepoint and the exception goes on; the outer transaction stays usable (ADR 0025 A6: a FOOD_LOG tap writes all or none).
     */
    fun run(block: () -> Unit)
}
