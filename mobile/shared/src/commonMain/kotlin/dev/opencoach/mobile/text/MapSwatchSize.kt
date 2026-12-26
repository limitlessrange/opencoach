package dev.opencoach.mobile.text

/** Design v5 p1-app-rulings #79: the size of the swatch in the key and the list of Lichaam, in dp. */
object MapSwatchSize {
    /** The size at the default text size. */
    const val DEFAULT = 16f

    /** At large text the swatch is 0.9 x the font size of its word, rounded to a whole point: the rule of the check-in's tick (#81), so one table rules both. */
    fun dp(fontSize: Float, largeText: Boolean): Float = if (largeText) TickSize.points(fontSize, true).toFloat() else DEFAULT
}
