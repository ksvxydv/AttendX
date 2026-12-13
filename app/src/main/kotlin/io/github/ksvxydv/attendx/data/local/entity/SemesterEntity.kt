package io.github.ksvxydv.attendx.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy

@Entity(tableName = "semesters")
data class SemesterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val defaultTargetPercent: Int,
    val excusedPolicy: ExcusedPolicy,
    val isActive: Boolean,
    val updatedAt: Long,
)
