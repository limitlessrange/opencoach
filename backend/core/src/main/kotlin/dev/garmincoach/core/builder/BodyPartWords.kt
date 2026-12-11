package dev.garmincoach.core.builder

import java.util.Locale

/** The plain names of the body parts (ADR 0009 base ids), as the clients' body map words them, for `loadsSpot` (ADR 0026 B13). */
object BodyPartWords {
    private val WORDS: Map<String, Pair<String, String>> = mapOf(
        "neck-front" to ("Voorkant nek" to "Front of neck"), "neck-back" to ("Achterkant nek" to "Back of neck"),
        "upper-trapezius" to ("Bovenste trapezius" to "Upper trapezius"), "front-deltoid" to ("Voorste schouder" to "Front shoulder"),
        "side-deltoid" to ("Zijkant schouder" to "Side shoulder"), "rear-deltoid" to ("Achterste schouder" to "Rear shoulder"),
        "rotator-cuff" to ("Rotatorcuff" to "Rotator cuff"), "biceps" to ("Biceps" to "Biceps"), "triceps" to ("Triceps" to "Triceps"),
        "forearm-flexors" to ("Binnenkant onderarm" to "Inner forearm"), "forearm-extensors" to ("Buitenkant onderarm" to "Outer forearm"),
        "wrist" to ("Pols" to "Wrist"), "hand" to ("Hand" to "Hand"), "pec" to ("Borst" to "Chest"), "abs" to ("Buikspieren" to "Abs"),
        "obliques" to ("Zijkant buik" to "Side of the belly"), "middle-trapezius" to ("Bovenrug" to "Upper back"),
        "lats" to ("Zijkant rug" to "Side of the back"), "lower-back" to ("Onderrug" to "Lower back"),
        "hip-flexor" to ("Heupbuiger" to "Hip flexor"), "adductors" to ("Lies" to "Groin"), "glute-max" to ("Bil" to "Glute"),
        "glute-medius" to ("Zijkant heup" to "Side of the hip"), "quad-outer" to ("Buitenste quad" to "Outer quad"),
        "quad-middle" to ("Middelste quad" to "Middle quad"), "quad-inner" to ("Binnenste quad" to "Inner quad"),
        "it-band" to ("IT-band" to "IT band"), "hamstring-outer" to ("Buitenste hamstring" to "Outer hamstring"),
        "hamstring-inner" to ("Binnenste hamstring" to "Inner hamstring"), "knee" to ("Knie" to "Knee"),
        "back-of-knee" to ("Knieholte" to "Back of the knee"), "shin" to ("Scheen" to "Shin"), "gastrocnemius" to ("Bovenste kuit" to "Upper calf"),
        "soleus" to ("Onderste kuit" to "Lower calf"), "achilles" to ("Achillespees" to "Achilles"), "ankle" to ("Enkel" to "Ankle"),
        "foot-sole" to ("Voetzool" to "Sole of the foot"),
    )

    /** The ids of the catalogue without a side (`knee`, `abs`, ...). */
    val BASE_IDS: Set<String> get() = WORDS.keys

    /** The sentence-case name of the base part [base] as the body map shows it (`Binnenste quad`); the id itself for an unknown part. */
    fun name(base: String, language: String): String = WORDS[base]?.let { if (language == "en") it.second else it.first } ?: base

    /** The lower-case word of the base part [base] in [language] (`nl` unless `en`); the id itself for an unknown part. */
    fun word(base: String, language: String): String {
        val locale = Locale.forLanguageTag(if (language == "en") "en" else "nl")
        return WORDS[base]?.let { if (language == "en") it.second else it.first }?.lowercase(locale) ?: base
    }
}
