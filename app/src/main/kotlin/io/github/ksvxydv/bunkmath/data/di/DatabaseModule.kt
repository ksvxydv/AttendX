package io.github.ksvxydv.bunkmath.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.data.backup.AppPrivateSafetyBackupWriter
import io.github.ksvxydv.bunkmath.data.backup.BackupDocumentIO
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferencesStore
import io.github.ksvxydv.bunkmath.data.backup.ContentResolverBackupDocumentIO
import io.github.ksvxydv.bunkmath.data.backup.SafetyBackupWriter
import io.github.ksvxydv.bunkmath.data.backup.SettingsPreferencesBackupStore
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.SystemDateProvider
import io.github.ksvxydv.bunkmath.data.repository.SystemEpochClock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideBunkMathDatabase(
        @ApplicationContext context: Context,
    ): BunkMathDatabase = Room.databaseBuilder(
        context,
        BunkMathDatabase::class.java,
        BunkMathDatabase.DATABASE_NAME,
    )
        .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        .build()

    @Provides
    fun provideSemesterDao(database: BunkMathDatabase): SemesterDao = database.semesterDao()

    @Provides
    fun provideSubjectDao(database: BunkMathDatabase): SubjectDao = database.subjectDao()

    @Provides
    fun provideTimetableSlotDao(database: BunkMathDatabase): TimetableSlotDao =
        database.timetableSlotDao()

    @Provides
    fun provideAttendanceRecordDao(database: BunkMathDatabase): AttendanceRecordDao =
        database.attendanceRecordDao()

    @Provides
    fun provideHolidayDao(database: BunkMathDatabase): HolidayDao = database.holidayDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {

    @Binds
    abstract fun bindEpochClock(impl: SystemEpochClock): EpochClock

    @Binds
    abstract fun bindDateProvider(impl: SystemDateProvider): DateProvider

    @Binds
    abstract fun bindTodayClock(impl: io.github.ksvxydv.bunkmath.data.repository.SystemTodayClock): io.github.ksvxydv.bunkmath.data.repository.TodayClock

    @Binds
    abstract fun bindBackupPreferencesStore(
        impl: SettingsPreferencesBackupStore,
    ): BackupPreferencesStore

    @Binds
    abstract fun bindBackupDocumentIO(
        impl: ContentResolverBackupDocumentIO,
    ): BackupDocumentIO

    @Binds
    abstract fun bindSafetyBackupWriter(
        impl: AppPrivateSafetyBackupWriter,
    ): SafetyBackupWriter
}
