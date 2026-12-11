package dev.garmincoach.core.body

enum class BodyView { FRONT, BACK }

enum class BodySide { LEFT, RIGHT }

/**
 * ADR 0009 section 1: the body-part catalogue, in `docs/adr/0009-body-parts.json` order (head to toe). Written by
 * hand from the JSON; a core test asserts the ids equal the JSON, in order. [id] is what `body_log.part` stores.
 */
enum class BodyPart(val id: String, val region: String, val view: BodyView, val side: BodySide?) {
    NECK_FRONT("neck-front", "neck", BodyView.FRONT, null),
    NECK_BACK("neck-back", "neck", BodyView.BACK, null),
    UPPER_TRAPEZIUS_LEFT("upper-trapezius-left", "neck", BodyView.BACK, BodySide.LEFT),
    UPPER_TRAPEZIUS_RIGHT("upper-trapezius-right", "neck", BodyView.BACK, BodySide.RIGHT),
    FRONT_DELTOID_LEFT("front-deltoid-left", "shoulders", BodyView.FRONT, BodySide.LEFT),
    FRONT_DELTOID_RIGHT("front-deltoid-right", "shoulders", BodyView.FRONT, BodySide.RIGHT),
    SIDE_DELTOID_LEFT("side-deltoid-left", "shoulders", BodyView.FRONT, BodySide.LEFT),
    SIDE_DELTOID_RIGHT("side-deltoid-right", "shoulders", BodyView.FRONT, BodySide.RIGHT),
    REAR_DELTOID_LEFT("rear-deltoid-left", "shoulders", BodyView.BACK, BodySide.LEFT),
    REAR_DELTOID_RIGHT("rear-deltoid-right", "shoulders", BodyView.BACK, BodySide.RIGHT),
    ROTATOR_CUFF_LEFT("rotator-cuff-left", "shoulders", BodyView.BACK, BodySide.LEFT),
    ROTATOR_CUFF_RIGHT("rotator-cuff-right", "shoulders", BodyView.BACK, BodySide.RIGHT),
    BICEPS_LEFT("biceps-left", "arms", BodyView.FRONT, BodySide.LEFT),
    BICEPS_RIGHT("biceps-right", "arms", BodyView.FRONT, BodySide.RIGHT),
    TRICEPS_LEFT("triceps-left", "arms", BodyView.BACK, BodySide.LEFT),
    TRICEPS_RIGHT("triceps-right", "arms", BodyView.BACK, BodySide.RIGHT),
    FOREARM_FLEXORS_LEFT("forearm-flexors-left", "arms", BodyView.FRONT, BodySide.LEFT),
    FOREARM_FLEXORS_RIGHT("forearm-flexors-right", "arms", BodyView.FRONT, BodySide.RIGHT),
    FOREARM_EXTENSORS_LEFT("forearm-extensors-left", "arms", BodyView.BACK, BodySide.LEFT),
    FOREARM_EXTENSORS_RIGHT("forearm-extensors-right", "arms", BodyView.BACK, BodySide.RIGHT),
    WRIST_LEFT("wrist-left", "arms", BodyView.FRONT, BodySide.LEFT),
    WRIST_RIGHT("wrist-right", "arms", BodyView.FRONT, BodySide.RIGHT),
    HAND_LEFT("hand-left", "arms", BodyView.FRONT, BodySide.LEFT),
    HAND_RIGHT("hand-right", "arms", BodyView.FRONT, BodySide.RIGHT),
    PEC_LEFT("pec-left", "chest-core", BodyView.FRONT, BodySide.LEFT),
    PEC_RIGHT("pec-right", "chest-core", BodyView.FRONT, BodySide.RIGHT),
    ABS("abs", "chest-core", BodyView.FRONT, null),
    OBLIQUES_LEFT("obliques-left", "chest-core", BodyView.FRONT, BodySide.LEFT),
    OBLIQUES_RIGHT("obliques-right", "chest-core", BodyView.FRONT, BodySide.RIGHT),
    MIDDLE_TRAPEZIUS_LEFT("middle-trapezius-left", "back", BodyView.BACK, BodySide.LEFT),
    MIDDLE_TRAPEZIUS_RIGHT("middle-trapezius-right", "back", BodyView.BACK, BodySide.RIGHT),
    LATS_LEFT("lats-left", "back", BodyView.BACK, BodySide.LEFT),
    LATS_RIGHT("lats-right", "back", BodyView.BACK, BodySide.RIGHT),
    LOWER_BACK("lower-back", "back", BodyView.BACK, null),
    HIP_FLEXOR_LEFT("hip-flexor-left", "hips", BodyView.FRONT, BodySide.LEFT),
    HIP_FLEXOR_RIGHT("hip-flexor-right", "hips", BodyView.FRONT, BodySide.RIGHT),
    ADDUCTORS_LEFT("adductors-left", "hips", BodyView.FRONT, BodySide.LEFT),
    ADDUCTORS_RIGHT("adductors-right", "hips", BodyView.FRONT, BodySide.RIGHT),
    GLUTE_MAX_LEFT("glute-max-left", "hips", BodyView.BACK, BodySide.LEFT),
    GLUTE_MAX_RIGHT("glute-max-right", "hips", BodyView.BACK, BodySide.RIGHT),
    GLUTE_MEDIUS_LEFT("glute-medius-left", "hips", BodyView.BACK, BodySide.LEFT),
    GLUTE_MEDIUS_RIGHT("glute-medius-right", "hips", BodyView.BACK, BodySide.RIGHT),
    QUAD_OUTER_LEFT("quad-outer-left", "thighs", BodyView.FRONT, BodySide.LEFT),
    QUAD_OUTER_RIGHT("quad-outer-right", "thighs", BodyView.FRONT, BodySide.RIGHT),
    QUAD_MIDDLE_LEFT("quad-middle-left", "thighs", BodyView.FRONT, BodySide.LEFT),
    QUAD_MIDDLE_RIGHT("quad-middle-right", "thighs", BodyView.FRONT, BodySide.RIGHT),
    QUAD_INNER_LEFT("quad-inner-left", "thighs", BodyView.FRONT, BodySide.LEFT),
    QUAD_INNER_RIGHT("quad-inner-right", "thighs", BodyView.FRONT, BodySide.RIGHT),
    IT_BAND_LEFT("it-band-left", "thighs", BodyView.FRONT, BodySide.LEFT),
    IT_BAND_RIGHT("it-band-right", "thighs", BodyView.FRONT, BodySide.RIGHT),
    HAMSTRING_OUTER_LEFT("hamstring-outer-left", "thighs", BodyView.BACK, BodySide.LEFT),
    HAMSTRING_OUTER_RIGHT("hamstring-outer-right", "thighs", BodyView.BACK, BodySide.RIGHT),
    HAMSTRING_INNER_LEFT("hamstring-inner-left", "thighs", BodyView.BACK, BodySide.LEFT),
    HAMSTRING_INNER_RIGHT("hamstring-inner-right", "thighs", BodyView.BACK, BodySide.RIGHT),
    KNEE_LEFT("knee-left", "knees", BodyView.FRONT, BodySide.LEFT),
    KNEE_RIGHT("knee-right", "knees", BodyView.FRONT, BodySide.RIGHT),
    BACK_OF_KNEE_LEFT("back-of-knee-left", "knees", BodyView.BACK, BodySide.LEFT),
    BACK_OF_KNEE_RIGHT("back-of-knee-right", "knees", BodyView.BACK, BodySide.RIGHT),
    SHIN_LEFT("shin-left", "lower-legs", BodyView.FRONT, BodySide.LEFT),
    SHIN_RIGHT("shin-right", "lower-legs", BodyView.FRONT, BodySide.RIGHT),
    GASTROCNEMIUS_LEFT("gastrocnemius-left", "lower-legs", BodyView.BACK, BodySide.LEFT),
    GASTROCNEMIUS_RIGHT("gastrocnemius-right", "lower-legs", BodyView.BACK, BodySide.RIGHT),
    SOLEUS_LEFT("soleus-left", "lower-legs", BodyView.BACK, BodySide.LEFT),
    SOLEUS_RIGHT("soleus-right", "lower-legs", BodyView.BACK, BodySide.RIGHT),
    ACHILLES_LEFT("achilles-left", "lower-legs", BodyView.BACK, BodySide.LEFT),
    ACHILLES_RIGHT("achilles-right", "lower-legs", BodyView.BACK, BodySide.RIGHT),
    ANKLE_LEFT("ankle-left", "feet", BodyView.FRONT, BodySide.LEFT),
    ANKLE_RIGHT("ankle-right", "feet", BodyView.FRONT, BodySide.RIGHT),
    FOOT_SOLE_LEFT("foot-sole-left", "feet", BodyView.BACK, BodySide.LEFT),
    FOOT_SOLE_RIGHT("foot-sole-right", "feet", BodyView.BACK, BodySide.RIGHT),
    ;

    companion object {
        private val byId = entries.associateBy { it.id }

        fun fromId(id: String): BodyPart? = byId[id]
    }
}
