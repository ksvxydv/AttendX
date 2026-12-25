package io.github.ksvxydv.bunkmath.data.local.converter

import androidx.room.TypeConverter
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy

/** Room type converters for domain enum types stored as stable string names. */
class BunkMathTypeConverters {

    @TypeConverter
    fun fromComponentType(value: ComponentType): String = value.name

    @TypeConverter
    fun toComponentType(value: String): ComponentType = ComponentType.valueOf(value)

    @TypeConverter
    fun fromAttendanceStatus(value: AttendanceStatus): String = value.name

    @TypeConverter
    fun toAttendanceStatus(value: String): AttendanceStatus = AttendanceStatus.valueOf(value)

    @TypeConverter
    fun fromExcusedPolicy(value: ExcusedPolicy): String = value.name

    @TypeConverter
    fun toExcusedPolicy(value: String): ExcusedPolicy = ExcusedPolicy.valueOf(value)
}
