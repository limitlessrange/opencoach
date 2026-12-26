package dev.opencoach.core.model

enum class AvailabilityStatus { OK, NOT_IN_YET, LEARNING, NO_DATA }

enum class AvailabilityUnit { NIGHTS, DAYS }

/** Whether an answer can be given yet (ADR 0014). [have], [need] and [unit] are set exactly when [status] is LEARNING. */
data class Availability(val status: AvailabilityStatus, val have: Int?, val need: Int?, val unit: AvailabilityUnit?) {
    companion object {
        val OK = Availability(AvailabilityStatus.OK, null, null, null)
        val NOT_IN_YET = Availability(AvailabilityStatus.NOT_IN_YET, null, null, null)
        val NO_DATA = Availability(AvailabilityStatus.NO_DATA, null, null, null)

        fun learning(have: Int, need: Int, unit: AvailabilityUnit) =
            Availability(AvailabilityStatus.LEARNING, have.coerceIn(0, need), need, unit)
    }
}
