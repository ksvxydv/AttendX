package io.github.ksvxydv.bunkmath.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ksvxydv.bunkmath.data.local.entity.TimetableSlotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableSlotDao {

    @Query(
        """
        SELECT ts.* FROM timetable_slots ts
        INNER JOIN subjects s ON ts.subjectId = s.id
        WHERE s.semesterId = :semesterId AND s.isArchived = 0
        ORDER BY ts.dayOfWeek ASC, ts.startTimeMinutes ASC
        """,
    )
    fun observeActiveBySemester(semesterId: String): Flow<List<TimetableSlotEntity>>

    @Query(
        """
        SELECT ts.* FROM timetable_slots ts
        INNER JOIN subjects s ON ts.subjectId = s.id
        WHERE s.semesterId = :semesterId AND s.isArchived = 0
        ORDER BY ts.dayOfWeek ASC, ts.startTimeMinutes ASC
        """,
    )
    suspend fun getActiveBySemester(semesterId: String): List<TimetableSlotEntity>

    @Query("SELECT * FROM timetable_slots ORDER BY subjectId ASC, dayOfWeek ASC, startTimeMinutes ASC")
    suspend fun getAll(): List<TimetableSlotEntity>

    @Query("SELECT * FROM timetable_slots WHERE subjectId = :subjectId ORDER BY dayOfWeek ASC, startTimeMinutes ASC")
    fun observeBySubject(subjectId: String): Flow<List<TimetableSlotEntity>>

    @Query("SELECT * FROM timetable_slots WHERE id = :slotId LIMIT 1")
    suspend fun getById(slotId: String): TimetableSlotEntity?

    @Upsert
    suspend fun upsert(slot: TimetableSlotEntity)

    @Upsert
    suspend fun upsertAll(slots: List<TimetableSlotEntity>)

    @Query("UPDATE timetable_slots SET effectiveToEpochDay = :effectiveToEpochDay, updatedAt = :updatedAt WHERE id = :slotId")
    suspend fun closeSlot(slotId: String, effectiveToEpochDay: Long, updatedAt: Long)

    @Query("DELETE FROM timetable_slots WHERE id = :slotId")
    suspend fun deleteById(slotId: String): Int

    @Query("DELETE FROM timetable_slots")
    suspend fun deleteAll()
}
