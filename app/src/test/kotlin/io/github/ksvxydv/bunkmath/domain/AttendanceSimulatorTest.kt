package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceSimulatorTest {

    @Test
    fun zeroClassSubject_attendingAndSkipping_computeExactPercentAndStanding() {
        val zero = AttendanceCalculator.calculateFromCounts(0L, 0L, targetPercent = 75)
        assertNull(zero.percentageHundredths)

        val unchanged = AttendanceSimulator.simulate(zero)
        assertNull(unchanged.deltaHundredths)
        assertEquals("—", unchanged.deltaFormatted)
        assertEquals(AttendanceStanding.NoClasses, unchanged.simulated.standing)

        val attendOne = AttendanceSimulator.simulate(zero, attendClasses = 1, unitsPerClass = 2)
        assertEquals(10_000, attendOne.simulated.percentageHundredths)
        assertNull(attendOne.deltaHundredths)
        assertEquals(AttendanceStanding.Safe(0L), attendOne.simulated.standing)

        val skipOne = AttendanceSimulator.simulate(zero, skipClasses = 1, unitsPerClass = 1)
        assertEquals(0, skipOne.simulated.percentageHundredths)
        assertEquals(3L, skipOne.recoveryNeededUnits)
        assertTrue(skipOne.isPossibleToRecover)
    }

    @Test
    fun attendAndSkipStreaks_exactBoundaryCrossingAt75Percent() {
        // 3/4 = 75.00% exactly
        val base = AttendanceCalculator.calculateFromCounts(3L, 1L, targetPercent = 75)
        assertEquals(7500, base.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(0L), base.standing)

        // Skipping 1 unit drops to 3/5 = 60.00% (-15.0%), needing 3 consecutive classes to recover
        val skipOne = AttendanceSimulator.simulate(base, skipClasses = 1, unitsPerClass = 1)
        assertEquals(6000, skipOne.simulated.percentageHundredths)
        assertEquals(-1500, skipOne.deltaHundredths)
        assertEquals("-15.0%", skipOne.deltaFormatted)
        assertEquals(0L, skipOne.bufferRemainingUnits)
        assertEquals(3L, skipOne.recoveryNeededUnits)

        // Recovering with 3 attended classes returns to 6/8 = 75.00% exactly (delta 0.0%)
        val recovered = AttendanceSimulator.simulate(base, attendClasses = 3, skipClasses = 1, unitsPerClass = 1)
        assertEquals(7500, recovered.simulated.percentageHundredths)
        assertEquals(0, recovered.deltaHundredths)
        assertEquals("0.0%", recovered.deltaFormatted)
        assertEquals(0L, recovered.recoveryNeededUnits)
        assertTrue(recovered.simulated.isOnTrack)
    }

    @Test
    fun unitsMultiplier_appliesExactWeightsFor2And3UnitSessions() {
        // 6/8 = 75.00%
        val base = AttendanceCalculator.calculateFromCounts(6L, 2L, targetPercent = 75)
        val attendLab = AttendanceSimulator.simulate(base, attendClasses = 1, unitsPerClass = 2)
        // 8/10 = 80.00% (+5.0%)
        assertEquals(8L, attendLab.simulated.presentUnits)
        assertEquals(10L, attendLab.simulated.totalCountedUnits)
        assertEquals(8000, attendLab.simulated.percentageHundredths)
        assertEquals("+5.0%", attendLab.deltaFormatted)

        val skipTriple = AttendanceSimulator.simulate(base, skipClasses = 1, unitsPerClass = 3)
        // 6/11 = 54.54% (-20.46% -> "-20.4%")
        assertEquals(6L, skipTriple.simulated.presentUnits)
        assertEquals(11L, skipTriple.simulated.totalCountedUnits)
        assertEquals(5454, skipTriple.simulated.percentageHundredths)
        assertEquals(-2046, skipTriple.deltaHundredths)
        assertEquals("-20.4%", skipTriple.deltaFormatted)
        assertEquals(9L, skipTriple.recoveryNeededUnits)
    }

    @Test
    fun customTargetPercent_andExcusedPolicy_areHonored() {
        val records = listOf(
            AttendanceRecord("r1", "s1", ComponentType.LECTURE, null, 100L, AttendanceStatus.PRESENT, 2),
            AttendanceRecord("r2", "s1", ComponentType.LECTURE, null, 101L, AttendanceStatus.ABSENT, 1),
            AttendanceRecord("r3", "s1", ComponentType.LECTURE, null, 102L, AttendanceStatus.EXCUSED, 1),
        )
        // Excused counted as present -> 3/4 = 75%; custom target 80% -> MustAttend(1)
        val asPresent = AttendanceSimulator.simulateFromRecords(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
            targetPercent = 80,
            attendClasses = 1,
            unitsPerClass = 1,
        )
        assertEquals(3L, asPresent.current.presentUnits)
        assertEquals(4L, asPresent.current.totalCountedUnits)
        assertEquals(8000, asPresent.simulated.percentageHundredths)
        assertEquals("+5.0%", asPresent.deltaFormatted)
        assertEquals(0L, asPresent.recoveryNeededUnits)

        // Excused excluded -> 2/3 = 66.66%; attending 1 -> 3/4 = 75% (still below 80%, need 1 more)
        val excluded = AttendanceSimulator.simulateFromRecords(
            baselines = emptyList(),
            records = records,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            targetPercent = 80,
            attendClasses = 1,
            unitsPerClass = 1,
        )
        assertEquals(2L, excluded.current.presentUnits)
        assertEquals(3L, excluded.current.totalCountedUnits)
        assertEquals(7500, excluded.simulated.percentageHundredths)
        assertEquals(1L, excluded.recoveryNeededUnits)

        // 100% target with 1 absence is impossible to recover
        val hundredTarget = AttendanceCalculator.calculateFromCounts(4L, 1L, targetPercent = 100)
        val sim100 = AttendanceSimulator.simulate(hundredTarget, attendClasses = 5)
        assertFalse(sim100.isPossibleToRecover)
        assertEquals(AttendanceStanding.ImpossibleToRecover, sim100.simulated.standing)
    }
}
