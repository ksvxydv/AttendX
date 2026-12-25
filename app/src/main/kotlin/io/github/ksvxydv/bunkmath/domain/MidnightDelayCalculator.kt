package io.github.ksvxydv.bunkmath.domain

import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure-Kotlin calculator for the exact wall-clock delay until the next local midnight.
 *
 * Uses `toLocalDate().plusDays(1).atStartOfDay(zone)` so DST transitions (23h, 25h, 23.5h, 24.5h)
 * and timezone shifts resolve to exact local midnight rather than drifting by a fixed 24 hours.
 */
object MidnightDelayCalculator {
    val MIN_DELAY: Duration = Duration.ofSeconds(1)

    fun delayUntilNextMidnight(
        now: ZonedDateTime,
        zone: ZoneId = now.zone,
    ): Duration {
        val zonedNow = now.withZoneSameInstant(zone)
        val nextMidnight = zonedNow.toLocalDate().plusDays(1).atStartOfDay(zone)
        return Duration.between(zonedNow, nextMidnight).coerceAtLeast(MIN_DELAY)
    }
}
