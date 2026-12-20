package com.examos.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.examos.core.database.entity.ExamAttemptEntity
import com.examos.core.database.entity.ExamBlueprintEntity
import com.examos.core.database.entity.ExamProfileEntity
import com.examos.core.database.entity.GeneratedReportEntity
import com.examos.core.database.entity.QuestionBankEntity
import com.examos.core.database.entity.QuestionEntity
import com.examos.core.database.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profiles ORDER BY createdAtEpochMs ASC")
    fun observeAllProfiles(): Flow<List<UserProfileEntity>>

    @Query("SELECT * FROM user_profiles ORDER BY createdAtEpochMs ASC")
    suspend fun getAllProfiles(): List<UserProfileEntity>

    @Query("SELECT * FROM user_profiles WHERE id = :id LIMIT 1")
    suspend fun getProfileById(id: String): UserProfileEntity?

    @Query("SELECT COUNT(*) FROM user_profiles")
    suspend fun getProfileCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("DELETE FROM user_profiles WHERE id = :id")
    suspend fun deleteProfileById(id: String)
}

@Dao
interface ExamProfileDao {
    @Query("SELECT * FROM exam_profiles WHERE ownerProfileId IS NULL OR ownerProfileId = :profileId ORDER BY name ASC, year DESC")
    fun observeExamProfilesForUser(profileId: String): Flow<List<ExamProfileEntity>>

    @Query("SELECT * FROM exam_profiles WHERE ownerProfileId IS NULL OR ownerProfileId = :profileId ORDER BY name ASC, year DESC")
    suspend fun getExamProfilesForUser(profileId: String): List<ExamProfileEntity>

    @Query("SELECT * FROM exam_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ExamProfileEntity?

    @Query("SELECT COUNT(*) FROM exam_profiles WHERE isBuiltIn = 1")
    suspend fun getBuiltInCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(profiles: List<ExamProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ExamProfileEntity)

    @Query("DELETE FROM exam_profiles WHERE isBuiltIn = 1 AND id NOT IN (:activeIds)")
    suspend fun deleteBuiltInsNotIn(activeIds: List<String>)

    @Query("DELETE FROM exam_profiles WHERE id = :id AND ownerProfileId = :profileId")
    suspend fun deleteCustomProfile(id: String, profileId: String)

    @Query("DELETE FROM exam_profiles WHERE isBuiltIn = 1 AND id NOT IN (:keepIds)")
    suspend fun deleteBuiltInProfilesNotIn(keepIds: List<String>)
}

@Dao
interface QuestionBankDao {
    @Query("SELECT * FROM question_banks WHERE profileId = :profileId ORDER BY updatedAtEpochMs DESC")
    fun observeBanks(profileId: String): Flow<List<QuestionBankEntity>>

    @Query("SELECT * FROM question_banks WHERE profileId = :profileId ORDER BY updatedAtEpochMs DESC")
    suspend fun getBanks(profileId: String): List<QuestionBankEntity>

    @Query("SELECT * FROM question_banks WHERE id = :bankId AND profileId = :profileId LIMIT 1")
    suspend fun getBank(bankId: String, profileId: String): QuestionBankEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBank(bank: QuestionBankEntity)

    @Query("DELETE FROM question_banks WHERE id = :bankId AND profileId = :profileId")
    suspend fun deleteBank(bankId: String, profileId: String)
}

@Dao
interface QuestionDao {
    @Query("SELECT * FROM questions WHERE bankId = :bankId AND profileId = :profileId ORDER BY createdAtEpochMs ASC")
    fun observeQuestionsByBank(bankId: String, profileId: String): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE profileId = :profileId ORDER BY updatedAtEpochMs DESC")
    fun observeAllQuestions(profileId: String): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE profileId = :profileId")
    suspend fun getAllQuestions(profileId: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE bankId = :bankId AND profileId = :profileId")
    suspend fun getQuestionsByBank(bankId: String, profileId: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE id = :questionId AND profileId = :profileId LIMIT 1")
    suspend fun getQuestionById(questionId: String, profileId: String): QuestionEntity?

    @Query("SELECT COUNT(*) FROM questions WHERE bankId = :bankId AND profileId = :profileId")
    suspend fun countInBank(bankId: String, profileId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestions(questions: List<QuestionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestion(question: QuestionEntity)

    @Query("DELETE FROM questions WHERE id = :questionId AND profileId = :profileId")
    suspend fun deleteQuestion(questionId: String, profileId: String)
}

@Dao
interface ExamBlueprintDao {
    @Query("SELECT * FROM exam_blueprints WHERE profileId = :profileId ORDER BY createdAtEpochMs DESC")
    fun observeBlueprints(profileId: String): Flow<List<ExamBlueprintEntity>>

    @Query("SELECT * FROM exam_blueprints WHERE id = :id AND profileId = :profileId LIMIT 1")
    suspend fun getBlueprint(id: String, profileId: String): ExamBlueprintEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlueprint(blueprint: ExamBlueprintEntity)

    @Query("DELETE FROM exam_blueprints WHERE id = :id AND profileId = :profileId")
    suspend fun deleteBlueprint(id: String, profileId: String)
}

@Dao
interface ExamAttemptDao {
    @Query("SELECT * FROM exam_attempts WHERE profileId = :profileId ORDER BY startedAtEpochMs DESC")
    fun observeAttempts(profileId: String): Flow<List<ExamAttemptEntity>>

    @Query("SELECT * FROM exam_attempts WHERE profileId = :profileId ORDER BY startedAtEpochMs DESC")
    suspend fun getAttempts(profileId: String): List<ExamAttemptEntity>

    @Query("SELECT * FROM exam_attempts WHERE profileId = :profileId AND status = 'IN_PROGRESS' ORDER BY lastHeartbeatEpochMs DESC LIMIT 1")
    fun observeActiveAttempt(profileId: String): Flow<ExamAttemptEntity?>

    @Query("SELECT * FROM exam_attempts WHERE profileId = :profileId AND status = 'IN_PROGRESS' ORDER BY lastHeartbeatEpochMs DESC LIMIT 1")
    suspend fun getActiveAttempt(profileId: String): ExamAttemptEntity?

    @Query("SELECT * FROM exam_attempts WHERE status = 'IN_PROGRESS'")
    suspend fun getAllInProgressAttempts(): List<ExamAttemptEntity>

    @Query("SELECT * FROM exam_attempts WHERE id = :attemptId AND profileId = :profileId LIMIT 1")
    suspend fun getAttempt(attemptId: String, profileId: String): ExamAttemptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempt(attempt: ExamAttemptEntity)

    @Query("DELETE FROM exam_attempts WHERE id = :attemptId AND profileId = :profileId")
    suspend fun deleteAttempt(attemptId: String, profileId: String)
}

@Dao
interface GeneratedReportDao {
    @Query("SELECT * FROM generated_reports WHERE profileId = :profileId ORDER BY createdAtEpochMs DESC")
    fun observeReports(profileId: String): Flow<List<GeneratedReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: GeneratedReportEntity)

    @Query("DELETE FROM generated_reports WHERE id = :id AND profileId = :profileId")
    suspend fun deleteReport(id: String, profileId: String)
}
