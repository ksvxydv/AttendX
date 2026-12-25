package io.github.ksvxydv.bunkmath.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "holidays",
    foreignKeys = [
        ForeignKey(
            entity = SemesterEntity::class,
            parentColumns = ["id"],
            childColumns = ["semesterId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["semesterId"]),
    ],
)
data class HolidayEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val label: String,
    val updatedAt: Long,
)
