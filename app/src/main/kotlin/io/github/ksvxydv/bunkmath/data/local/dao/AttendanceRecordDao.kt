package io.github.ksvxydv.bunkmath.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import io.github.ksvxydv.bunkmath.data.local.entity.AttendanceRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AttendanceRecordDao {

    @Query(
        """
        SELECT ar.* FROM attendance_records ar
        INNER JOIN subjects s ON ar.subjectId = s.id
        WHERE s.semesterId = :semesterId
        ORDER BY ar.dateEpochDay DESC, ar.updatedAt DESC
        """,
    )
    fun observeBySemester(semesterId: String): Flow<List<AttendanceRecordEntity>>

    @Query(
        """
        SELECT ar.* FROM attendance_records ar
        INNER JOIN subjects s ON ar.subjectId = s.id
        WHERE s.semesterId = :semesterId
        ORDER BY ar.dateEpochDay DESC, ar.updatedAt DESC
        """,
    )
    suspend fun getBySemester(semesterId: String): List<AttendanceRecordEntity>

    @Query("SELECT * FROM attendance_records ORDER BY dateEpochDay DESC, updatedAt DESC")
    suspend fun getAll(): List<AttendanceRecordEntity>

    @Query("SELECT * FROM attendance_records WHERE subjectId = :subjectId ORDER BY dateEpochDay DESC, updatedAt DESC")
    fun observeBySubject(subjectId: String): Flow<List<AttendanceRecordEntity>>

    @Query("SELECT * FROM attendance_records WHERE dateEpochDay = :dateEpochDay ORDER BY updatedAt ASC")
    fun observeByDate(dateEpochDay: Long): Flow<List<AttendanceRecordEntity>>

    @Query("SELECT * FROM attendance_records WHERE dateEpochDay = :dateEpochDay ORDER BY updatedAt ASC")
    suspend fun getByDate(dateEpochDay: Long): List<AttendanceRecordEntity>

    @Query("SELECT * FROM attendance_records WHERE slotId = :slotId AND dateEpochDay = :dateEpochDay LIMIT 1")
    suspend fun getBySlotAndDate(slotId: String, dateEpochDay: Long): AttendanceRecordEntity?

    @Query("SELECT * FROM attendance_records WHERE id = :recordId LIMIT 1")
    suspend fun getById(recordId: String): AttendanceRecordEntity?

    @Upsert
    suspend fun upsert(record: AttendanceRecordEntity)

    @Upsert
    suspend fun upsertAll(records: List<AttendanceRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStrict(record: AttendanceRecordEntity)

    @Query("SELECT COUNT(*) FROM attendance_records WHERE slotId = :slotId")
    suspend fun countBySlotId(slotId: String): Int

    @Query(
        """
        UPDATE attendance_records
        SET slotId = :newSlotId, updatedAt = :updatedAt
        WHERE slotId = :oldSlotId AND dateEpochDay >= :fromEpochDay
        """,
    )
    suspend fun reassignSlotFromDate(
        oldSlotId: String,
        newSlotId: String,
        fromEpochDay: Long,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM attendance_records WHERE slotId = :slotId AND dateEpochDay = :dateEpochDay")
    suspend fun deleteBySlotAndDate(slotId: String, dateEpochDay: Long): Int

    @Query("DELETE FROM attendance_records WHERE id = :recordId")
    suspend fun deleteById(recordId: String): Int

    @Query("DELETE FROM attendance_records")
    suspend fun deleteAll()
}
