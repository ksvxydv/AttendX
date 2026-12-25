package io.github.ksvxydv.bunkmath.domain.model

/** Academic term configuration and default attendance policy. */
data class Semester(
    val id: String,
    val name: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val defaultTargetPercent: Int = 75,
    val excusedPolicy: ExcusedPolicy = ExcusedPolicy.EXCLUDE,
    val isActive: Boolean = true,
    val updatedAt: Long = 0L,
) {
    init {
        require(defaultTargetPercent in 1..100) {
            "defaultTargetPercent must be in 1..100, got $defaultTargetPercent"
        }
        require(endDateEpochDay >= startDateEpochDay) {
            "endDateEpochDay ($endDateEpochDay) must be >= startDateEpochDay ($startDateEpochDay)"
        }
    }

    /** Returns true if [epochDay] falls within this inclusive semester date range. */
    fun containsEpochDay(epochDay: Long): Boolean = epochDay in startDateEpochDay..endDateEpochDay
}

/** Course tracked within a semester. */
data class Subject(
    val id: String,
    val semesterId: String,
    val name: String,
    val code: String? = null,
    val colorArgb: Long,
    val targetPercentOverride: Int? = null,
    val instructorName: String? = null,
    val meetingUrl: String? = null,
    val isArchived: Boolean = false,
    val updatedAt: Long = 0L,
) {
    init {
        targetPercentOverride?.let { target ->
            require(target in 1..100) {
                "targetPercentOverride must be in 1..100, got $target"
            }
        }
    }

    /** Returns the subject's target override if set, or the semester default. */
    fun effectiveTargetPercent(semester: Semester): Int =
        targetPercentOverride ?: semester.defaultTargetPercent
}

/** Mid-semester baseline attendance logged before live tracking started. */
data class SubjectBaseline(
    val subjectId: String,
    val componentType: ComponentType,
    val attendedUnits: Int,
    val totalUnits: Int,
    val updatedAt: Long = 0L,
) {
    init {
        require(attendedUnits >= 0) { "attendedUnits must be >= 0, got $attendedUnits" }
        require(totalUnits >= attendedUnits) {
            "totalUnits ($totalUnits) must be >= attendedUnits ($attendedUnits)"
        }
    }

    val missedUnits: Int
        get() = totalUnits - attendedUnits
}

/** Recurring weekly timetable slot with effective date window for history preservation. */
data class TimetableSlot(
    val id: String,
    val subjectId: String,
    val componentType: ComponentType,
    val units: Int,
    val dayOfWeek: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val roomNumber: String? = null,
    val effectiveFromEpochDay: Long,
    val effectiveToEpochDay: Long? = null,
    val updatedAt: Long = 0L,
) {
    init {
        require(units >= 1) { "units must be >= 1, got $units" }
        require(dayOfWeek in 1..7) { "dayOfWeek must be in 1..7 (ISO-8601), got $dayOfWeek" }
        require(startTimeMinutes in 0..1439) {
            "startTimeMinutes must be in 0..1439, got $startTimeMinutes"
        }
        require(endTimeMinutes in (startTimeMinutes + 1)..1440) {
            "endTimeMinutes ($endTimeMinutes) must be > startTimeMinutes ($startTimeMinutes) and <= 1440"
        }
        effectiveToEpochDay?.let { endDay ->
            require(endDay >= effectiveFromEpochDay - 1L) {
                "effectiveToEpochDay ($endDay) must be >= effectiveFromEpochDay - 1 (${effectiveFromEpochDay - 1L})"
            }
        }
    }
}

/** Recorded attendance event for a scheduled slot or extra class. */
data class AttendanceRecord(
    val id: String,
    val subjectId: String,
    val componentType: ComponentType,
    val slotId: String? = null,
    val dateEpochDay: Long,
    val status: AttendanceStatus,
    val unitsSnapshot: Int,
    val note: String? = null,
    val updatedAt: Long = 0L,
) {
    init {
        require(unitsSnapshot >= 1) { "unitsSnapshot must be >= 1, got $unitsSnapshot" }
    }
}

/** Inclusive holiday date range within a semester. */
data class Holiday(
    val id: String,
    val semesterId: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val label: String,
    val updatedAt: Long = 0L,
) {
    init {
        require(endDateEpochDay >= startDateEpochDay) {
            "endDateEpochDay ($endDateEpochDay) must be >= startDateEpochDay ($startDateEpochDay)"
        }
    }

    /** Returns true if [epochDay] falls within this inclusive holiday range. */
    fun contains(epochDay: Long): Boolean = epochDay in startDateEpochDay..endDateEpochDay
}

/** Concrete timetable class occurrence expanded onto a specific calendar date. */
data class ScheduledOccurrence(
    val epochDay: Long,
    val slot: TimetableSlot,
)
