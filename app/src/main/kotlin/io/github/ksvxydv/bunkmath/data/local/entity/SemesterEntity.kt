package io.github.ksvxydv.bunkmath.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy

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
