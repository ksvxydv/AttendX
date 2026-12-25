package io.github.ksvxydv.bunkmath.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ksvxydv.bunkmath.data.local.entity.SemesterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SemesterDao {

    @Query("SELECT * FROM semesters ORDER BY startDateEpochDay DESC")
    fun observeAll(): Flow<List<SemesterEntity>>

    @Query("SELECT * FROM semesters WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<SemesterEntity?>

    @Query("SELECT * FROM semesters WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): SemesterEntity?

    @Query("SELECT * FROM semesters ORDER BY startDateEpochDay DESC")
    suspend fun getAll(): List<SemesterEntity>

    @Query("SELECT * FROM semesters WHERE id = :semesterId LIMIT 1")
    suspend fun getById(semesterId: String): SemesterEntity?

    @Upsert
    suspend fun upsert(semester: SemesterEntity)

    @Upsert
    suspend fun upsertAll(semesters: List<SemesterEntity>)

    @Query("UPDATE semesters SET isActive = 0, updatedAt = :updatedAt WHERE isActive = 1")
    suspend fun clearActive(updatedAt: Long)

    @Query("UPDATE semesters SET isActive = 1, updatedAt = :updatedAt WHERE id = :semesterId")
    suspend fun markActive(semesterId: String, updatedAt: Long)

    @Query("DELETE FROM semesters WHERE id = :semesterId")
    suspend fun deleteById(semesterId: String): Int

    @Query("DELETE FROM semesters")
    suspend fun deleteAll()
}
