package io.github.ksvxydv.bunkmath.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType

@Entity(
    tableName = "attendance_records",
    foreignKeys = [
        ForeignKey(
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TimetableSlotEntity::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["subjectId"]),
        Index(value = ["dateEpochDay"]),
        Index(value = ["slotId", "dateEpochDay"], unique = true),
    ],
)
data class AttendanceRecordEntity(
    @PrimaryKey val id: String,
    val subjectId: String,
    val componentType: ComponentType,
    val slotId: String?,
    val dateEpochDay: Long,
    val status: AttendanceStatus,
    val unitsSnapshot: Int,
    val note: String?,
    val updatedAt: Long,
)
