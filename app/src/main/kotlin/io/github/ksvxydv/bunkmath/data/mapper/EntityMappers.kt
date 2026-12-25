package io.github.ksvxydv.bunkmath.data.mapper

import io.github.ksvxydv.bunkmath.data.local.entity.AttendanceRecordEntity
import io.github.ksvxydv.bunkmath.data.local.entity.HolidayEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SemesterEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectBaselineEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectEntity
import io.github.ksvxydv.bunkmath.data.local.entity.TimetableSlotEntity
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot

fun SemesterEntity.toDomain(): Semester = Semester(
    id = id,
    name = name,
    startDateEpochDay = startDateEpochDay,
    endDateEpochDay = endDateEpochDay,
    defaultTargetPercent = defaultTargetPercent,
    excusedPolicy = excusedPolicy,
    isActive = isActive,
    updatedAt = updatedAt,
)

fun Semester.toEntity(): SemesterEntity = SemesterEntity(
    id = id,
    name = name,
    startDateEpochDay = startDateEpochDay,
    endDateEpochDay = endDateEpochDay,
    defaultTargetPercent = defaultTargetPercent,
    excusedPolicy = excusedPolicy,
    isActive = isActive,
    updatedAt = updatedAt,
)

fun SubjectEntity.toDomain(): Subject = Subject(
    id = id,
    semesterId = semesterId,
    name = name,
    code = code,
    colorArgb = colorArgb,
    targetPercentOverride = targetPercentOverride,
    instructorName = instructorName,
    meetingUrl = meetingUrl,
    isArchived = isArchived,
    updatedAt = updatedAt,
)

fun Subject.toEntity(): SubjectEntity = SubjectEntity(
    id = id,
    semesterId = semesterId,
    name = name,
    code = code,
    colorArgb = colorArgb,
    targetPercentOverride = targetPercentOverride,
    instructorName = instructorName,
    meetingUrl = meetingUrl,
    isArchived = isArchived,
    updatedAt = updatedAt,
)

fun SubjectBaselineEntity.toDomain(): SubjectBaseline = SubjectBaseline(
    subjectId = subjectId,
    componentType = componentType,
    attendedUnits = attendedUnits,
    totalUnits = totalUnits,
    updatedAt = updatedAt,
)

fun SubjectBaseline.toEntity(): SubjectBaselineEntity = SubjectBaselineEntity(
    subjectId = subjectId,
    componentType = componentType,
    attendedUnits = attendedUnits,
    totalUnits = totalUnits,
    updatedAt = updatedAt,
)

fun TimetableSlotEntity.toDomain(): TimetableSlot = TimetableSlot(
    id = id,
    subjectId = subjectId,
    componentType = componentType,
    units = units,
    dayOfWeek = dayOfWeek,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    roomNumber = roomNumber,
    effectiveFromEpochDay = effectiveFromEpochDay,
    effectiveToEpochDay = effectiveToEpochDay,
    updatedAt = updatedAt,
)

fun TimetableSlot.toEntity(): TimetableSlotEntity = TimetableSlotEntity(
    id = id,
    subjectId = subjectId,
    componentType = componentType,
    units = units,
    dayOfWeek = dayOfWeek,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    roomNumber = roomNumber,
    effectiveFromEpochDay = effectiveFromEpochDay,
    effectiveToEpochDay = effectiveToEpochDay,
    updatedAt = updatedAt,
)

fun AttendanceRecordEntity.toDomain(): AttendanceRecord = AttendanceRecord(
    id = id,
    subjectId = subjectId,
    componentType = componentType,
    slotId = slotId,
    dateEpochDay = dateEpochDay,
    status = status,
    unitsSnapshot = unitsSnapshot,
    note = note,
    updatedAt = updatedAt,
)

fun AttendanceRecord.toEntity(): AttendanceRecordEntity = AttendanceRecordEntity(
    id = id,
    subjectId = subjectId,
    componentType = componentType,
    slotId = slotId,
    dateEpochDay = dateEpochDay,
    status = status,
    unitsSnapshot = unitsSnapshot,
    note = note,
    updatedAt = updatedAt,
)

fun HolidayEntity.toDomain(): Holiday = Holiday(
    id = id,
    semesterId = semesterId,
    startDateEpochDay = startDateEpochDay,
    endDateEpochDay = endDateEpochDay,
    label = label,
    updatedAt = updatedAt,
)

fun Holiday.toEntity(): HolidayEntity = HolidayEntity(
    id = id,
    semesterId = semesterId,
    startDateEpochDay = startDateEpochDay,
    endDateEpochDay = endDateEpochDay,
    label = label,
    updatedAt = updatedAt,
)
