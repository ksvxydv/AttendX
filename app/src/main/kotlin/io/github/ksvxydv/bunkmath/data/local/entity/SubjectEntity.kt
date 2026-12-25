package io.github.ksvxydv.bunkmath.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "subjects",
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
data class SubjectEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val name: String,
    val code: String?,
    val colorArgb: Long,
    val targetPercentOverride: Int?,
    val instructorName: String?,
    val meetingUrl: String?,
    val isArchived: Boolean,
    val updatedAt: Long,
)
