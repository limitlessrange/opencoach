package dev.opencoach.core.model

private val CONTROL = Regex("\\p{Cntrl}")

/** Text of a person or a model as one clean line: control characters (a NUL cannot be stored) become spaces, the ends are trimmed. */
fun cleanLine(text: String): String = text.replace(CONTROL, " ").trim()
