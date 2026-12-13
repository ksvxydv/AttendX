package io.github.ksvxydv.attendx.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ksvxydv.attendx.data.local.entity.HolidayEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HolidayDao {

    @Query("SELECT * FROM holidays WHERE semesterId = :semesterId ORDER BY startDateEpochDay ASC")
    fun observeBySemester(semesterId: String): Flow<List<HolidayEntity>>

    @Query("SELECT * FROM holidays WHERE semesterId = :semesterId ORDER BY startDateEpochDay ASC")
    suspend fun getBySemester(semesterId: String): List<HolidayEntity>

    @Upsert
    suspend fun upsert(holiday: HolidayEntity)

    @Query("DELETE FROM holidays WHERE id = :holidayId")
    suspend fun deleteById(holidayId: String): Int
}
