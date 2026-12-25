package io.github.ksvxydv.bunkmath.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import io.github.ksvxydv.bunkmath.data.local.converter.BunkMathTypeConverters
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.local.entity.AttendanceRecordEntity
import io.github.ksvxydv.bunkmath.data.local.entity.HolidayEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SemesterEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectBaselineEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectEntity
import io.github.ksvxydv.bunkmath.data.local.entity.TimetableSlotEntity

/**
 * Primary Room database for BunkMath.
 *
 * Configured with `exportSchema = true` and opened with `JournalMode.TRUNCATE` so single-file
 * backups and Android Auto Backup remain consistent.
 */
@Database(
    entities = [
        SemesterEntity::class,
        SubjectEntity::class,
        SubjectBaselineEntity::class,
        TimetableSlotEntity::class,
        AttendanceRecordEntity::class,
        HolidayEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(BunkMathTypeConverters::class)
abstract class BunkMathDatabase : RoomDatabase() {
    abstract fun semesterDao(): SemesterDao
    abstract fun subjectDao(): SubjectDao
    abstract fun timetableSlotDao(): TimetableSlotDao
    abstract fun attendanceRecordDao(): AttendanceRecordDao
    abstract fun holidayDao(): HolidayDao

    companion object {
        const val DATABASE_NAME: String = "bunkmath.db"
    }
}
