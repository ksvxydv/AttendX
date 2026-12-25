package io.github.ksvxydv.bunkmath.domain

/**
 * Pure-domain formatter for exact integer attendance percentage hundredths (`0..10000`).
 *
 * Shared by Today, Analytics, Subjects, and the home screen widget so percentages render
 * identically everywhere in the app.
 */
object PercentFormatter {

    fun format(
        hundredths: Int?,
        placeholder: String = "--%",
    ): String {
        if (hundredths == null) return placeholder
        val clamped = hundredths.coerceIn(0, 10_000)
        val whole = clamped / 100
        val tenths = (clamped % 100) / 10
        return if (tenths == 0) "$whole%" else "$whole.$tenths%"
    }
}
