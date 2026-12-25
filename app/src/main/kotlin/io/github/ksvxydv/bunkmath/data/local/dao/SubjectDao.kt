package io.github.ksvxydv.bunkmath.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectBaselineEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectEntity
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import kotlinx.coroutines.flow.Flow

@Dao
interface SubjectDao {

    @Query("SELECT * FROM subjects WHERE semesterId = :semesterId ORDER BY isArchived ASC, name ASC")
    fun observeBySemester(semesterId: String): Flow<List<SubjectEntity>>

    @Query("SELECT * FROM subjects ORDER BY semesterId ASC, isArchived ASC, name ASC")
    suspend fun getAll(): List<SubjectEntity>

    @Query("SELECT * FROM subjects WHERE semesterId = :semesterId ORDER BY isArchived ASC, name ASC")
    suspend fun getAllBySemester(semesterId: String): List<SubjectEntity>

    @Query("SELECT * FROM subjects WHERE semesterId = :semesterId AND isArchived = 0 ORDER BY name ASC")
    suspend fun getActiveBySemester(semesterId: String): List<SubjectEntity>

    @Query("SELECT * FROM subjects WHERE id = :subjectId LIMIT 1")
    suspend fun getById(subjectId: String): SubjectEntity?

    @Upsert
    suspend fun upsert(subject: SubjectEntity)

    @Upsert
    suspend fun upsertAll(subjects: List<SubjectEntity>)

    @Query("UPDATE subjects SET isArchived = :isArchived, updatedAt = :updatedAt WHERE id = :subjectId")
    suspend fun setArchived(subjectId: String, isArchived: Boolean, updatedAt: Long)

    @Query("DELETE FROM subjects WHERE id = :subjectId")
    suspend fun deleteById(subjectId: String): Int

    @Query("DELETE FROM subjects")
    suspend fun deleteAll()

    @Query(
        """
        SELECT sb.* FROM subject_baselines sb
        INNER JOIN subjects s ON sb.subjectId = s.id
        WHERE s.semesterId = :semesterId
        ORDER BY sb.subjectId ASC, sb.componentType ASC
        """,
    )
    fun observeBaselinesBySemester(semesterId: String): Flow<List<SubjectBaselineEntity>>

    @Query(
        """
        SELECT sb.* FROM subject_baselines sb
        INNER JOIN subjects s ON sb.subjectId = s.id
        WHERE s.semesterId = :semesterId
        ORDER BY sb.subjectId ASC, sb.componentType ASC
        """,
    )
    suspend fun getBaselinesBySemester(semesterId: String): List<SubjectBaselineEntity>

    @Query("SELECT * FROM subject_baselines ORDER BY subjectId ASC, componentType ASC")
    suspend fun getAllBaselines(): List<SubjectBaselineEntity>

    @Query("SELECT * FROM subject_baselines WHERE subjectId = :subjectId ORDER BY componentType ASC")
    fun observeBaselinesBySubject(subjectId: String): Flow<List<SubjectBaselineEntity>>

    @Query("SELECT * FROM subject_baselines WHERE subjectId = :subjectId AND componentType = :componentType LIMIT 1")
    suspend fun getBaseline(subjectId: String, componentType: ComponentType): SubjectBaselineEntity?

    @Upsert
    suspend fun upsertBaseline(baseline: SubjectBaselineEntity)

    @Upsert
    suspend fun upsertAllBaselines(baselines: List<SubjectBaselineEntity>)

    @Query("DELETE FROM subject_baselines WHERE subjectId = :subjectId AND componentType = :componentType")
    suspend fun deleteBaseline(subjectId: String, componentType: ComponentType): Int

    @Query("DELETE FROM subject_baselines")
    suspend fun deleteAllBaselines()
}
