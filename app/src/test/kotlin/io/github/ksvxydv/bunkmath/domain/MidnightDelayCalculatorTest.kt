package io.github.ksvxydv.bunkmath.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class MidnightDelayCalculatorTest {

    @Test
    fun normalDay_returnsExactDelayToNextLocalMidnight() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.of(2026, 12, 20, 20, 15, 0, 0, zone)

        val delay = MidnightDelayCalculator.delayUntilNextMidnight(now = now, zone = zone)

        assertEquals(Duration.ofHours(3).plusMinutes(45), delay)
    }

    @Test
    fun lastSecondEdge_returnsOneSecondAndSubSecondClampsToOneSecond() {
        val zone = ZoneId.of("UTC")
        val oneSecondLeft = ZonedDateTime.of(2026, 12, 20, 23, 59, 59, 0, zone)
        val fiftyMillisLeft = ZonedDateTime.of(2026, 12, 20, 23, 59, 59, 950_000_000, zone)

        assertEquals(
            Duration.ofSeconds(1),
            MidnightDelayCalculator.delayUntilNextMidnight(now = oneSecondLeft, zone = zone),
        )
        assertEquals(
            Duration.ofSeconds(1),
            MidnightDelayCalculator.delayUntilNextMidnight(now = fiftyMillisLeft, zone = zone),
        )
    }

    @Test
    fun dstSpringForward_americaNewYork_23HourDay() {
        val zone = ZoneId.of("America/New_York")
        val startOfDay = ZonedDateTime.of(2026, 3, 8, 0, 0, 0, 0, zone)

        assertEquals(
            Duration.ofHours(23),
            MidnightDelayCalculator.delayUntilNextMidnight(now = startOfDay, zone = zone),
        )
    }

    @Test
    fun dstFallBack_americaNewYork_25HourDay() {
        val zone = ZoneId.of("America/New_York")
        val startOfDay = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, zone)

        assertEquals(
            Duration.ofHours(25),
            MidnightDelayCalculator.delayUntilNextMidnight(now = startOfDay, zone = zone),
        )
    }

    @Test
    fun dstThirtyMinute_australiaLordHowe_fallBackAndSpringForward() {
        val zone = ZoneId.of("Australia/Lord_Howe")
        val fallBack = ZonedDateTime.of(2026, 4, 5, 0, 0, 0, 0, zone)
        val springForward = ZonedDateTime.of(2026, 10, 4, 0, 0, 0, 0, zone)

        assertEquals(
            Duration.ofHours(24).plusMinutes(30),
            MidnightDelayCalculator.delayUntilNextMidnight(now = fallBack, zone = zone),
        )
        assertEquals(
            Duration.ofHours(23).plusMinutes(30),
            MidnightDelayCalculator.delayUntilNextMidnight(now = springForward, zone = zone),
        )
    }

    @Test
    fun timezoneShift_convertsInstantIntoTargetZoneBeforeComputingMidnight() {
        val utc = ZoneId.of("UTC")
        val ist = ZoneId.of("Asia/Kolkata")
        // 2026-12-20 18:00 UTC == 2026-12-20 23:30 IST -> 30 minutes to next IST midnight.
        val nowUtc = ZonedDateTime.of(2026, 12, 20, 18, 0, 0, 0, utc)

        assertEquals(
            Duration.ofMinutes(30),
            MidnightDelayCalculator.delayUntilNextMidnight(now = nowUtc, zone = ist),
        )
    }
}
