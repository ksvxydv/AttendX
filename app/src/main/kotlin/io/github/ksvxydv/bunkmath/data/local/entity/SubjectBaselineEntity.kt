package io.github.ksvxydv.bunkmath.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import io.github.ksvxydv.bunkmath.domain.model.ComponentType

@Entity(
    tableName = "subject_baselines",
    primaryKeys = ["subjectId", "componentType"],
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
    ],
)
data class SubjectBaselineEntity(
    val subjectId: String,
    val componentType: ComponentType,
    val attendedUnits: Int,
    val totalUnits: Int,
    val updatedAt: Long,
)
