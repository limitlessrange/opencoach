package dev.garmincoach.app.garmin

import dev.garmincoach.core.port.StrengthDecoder
import dev.garmincoach.core.strength.StrengthSession
import dev.garmincoach.core.strength.StrengthSet
import dev.garmincoach.core.strength.StrengthStep
import dev.garmincoach.garmin.fit.FitStrengthDecoder
import org.springframework.stereotype.Component

/** Maps the garmin-client strength decoder to the core port; the Garmin types never reach core. */
@Component
class FitStrengthDecoderAdapter : StrengthDecoder {
    override fun decode(fit: ByteArray): StrengthSession = toCore(fit)

    companion object {
        fun toCore(fit: ByteArray): StrengthSession {
            val decoded = FitStrengthDecoder.decode(fit)
            return StrengthSession(
                workoutName = decoded.workoutName,
                steps = decoded.steps.map {
                    StrengthStep(it.index, it.durationType, it.targetReps, it.category, it.exerciseName, it.weightKg, it.rounds)
                },
                sets = decoded.sets.map {
                    StrengthSet(it.seq, it.startTime, it.category, it.exerciseName, it.reps, it.weightKg, it.durationSeconds, it.stepIndex)
                },
            )
        }
    }
}
