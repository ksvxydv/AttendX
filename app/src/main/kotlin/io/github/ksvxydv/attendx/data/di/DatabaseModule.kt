package io.github.ksvxydv.attendx.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.attendx.data.backup.BackupDocumentIO
import io.github.ksvxydv.attendx.data.backup.BackupPreferencesStore
import io.github.ksvxydv.attendx.data.backup.ContentResolverBackupDocumentIO
import io.github.ksvxydv.attendx.data.backup.SettingsPreferencesBackupStore
import io.github.ksvxydv.attendx.data.local.AttendXDatabase
import io.github.ksvxydv.attendx.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.attendx.data.local.dao.HolidayDao
import io.github.ksvxydv.attendx.data.local.dao.SemesterDao
import io.github.ksvxydv.attendx.data.local.dao.SubjectDao
import io.github.ksvxydv.attendx.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.data.repository.EpochClock
import io.github.ksvxydv.attendx.data.repository.SystemDateProvider
import io.github.ksvxydv.attendx.data.repository.SystemEpochClock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAttendXDatabase(
        @ApplicationContext context: Context,
    ): AttendXDatabase = Room.databaseBuilder(
        context,
        AttendXDatabase::class.java,
        AttendXDatabase.DATABASE_NAME,
    )
        .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        .build()

    @Provides
    fun provideSemesterDao(database: AttendXDatabase): SemesterDao = database.semesterDao()

    @Provides
    fun provideSubjectDao(database: AttendXDatabase): SubjectDao = database.subjectDao()

    @Provides
    fun provideTimetableSlotDao(database: AttendXDatabase): TimetableSlotDao =
        database.timetableSlotDao()

    @Provides
    fun provideAttendanceRecordDao(database: AttendXDatabase): AttendanceRecordDao =
        database.attendanceRecordDao()

    @Provides
    fun provideHolidayDao(database: AttendXDatabase): HolidayDao = database.holidayDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {

    @Binds
    abstract fun bindEpochClock(impl: SystemEpochClock): EpochClock

    @Binds
    abstract fun bindDateProvider(impl: SystemDateProvider): DateProvider

    @Binds
    abstract fun bindBackupPreferencesStore(
        impl: SettingsPreferencesBackupStore,
    ): BackupPreferencesStore

    @Binds
    abstract fun bindBackupDocumentIO(
        impl: ContentResolverBackupDocumentIO,
    ): BackupDocumentIO
}
