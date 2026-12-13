package io.github.ksvxydv.attendx.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.ksvxydv.attendx.domain.model.ComponentType

@Entity(
    tableName = "timetable_slots",
    foreignKeys = [
        ForeignKey(
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["subjectId"]),
        Index(value = ["dayOfWeek"]),
    ],
)
data class TimetableSlotEntity(
    @PrimaryKey val id: String,
    val subjectId: String,
    val componentType: ComponentType,
    val units: Int,
    val dayOfWeek: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val roomNumber: String?,
    val effectiveFromEpochDay: Long,
    val effectiveToEpochDay: Long?,
    val updatedAt: Long,
)
