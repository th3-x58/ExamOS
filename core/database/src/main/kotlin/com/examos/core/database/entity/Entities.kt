package com.examos.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val avatarIdentifier: String,
    val avatarImagePath: String?,
    val pinHash: String?,
    val pinSalt: String?,
    val biometricEnabled: Boolean,
    val isGuest: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "exam_profiles",
    indices = [Index("ownerProfileId"), Index("category")]
)
data class ExamProfileEntity(
    @PrimaryKey val id: String,
    val ownerProfileId: String?,
    val name: String,
    val shortName: String,
    val category: String,
    val year: Int,
    val stage: String,
    val paper: String,
    val verificationStatus: String,
    val sourceDate: String,
    val version: Int,
    val isBuiltIn: Boolean,
    val configJson: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "question_banks",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId")]
)
data class QuestionBankEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val name: String,
    val description: String,
    val targetExamId: String?,
    val targetExamName: String?,
    val subject: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "questions",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionBankEntity::class,
            parentColumns = ["id"],
            childColumns = ["bankId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId"), Index("bankId"), Index("subject"), Index("topic"), Index("validationStatus")]
)
data class QuestionEntity(
    @PrimaryKey val id: String,
    val bankId: String,
    val profileId: String,
    val questionNumberInSource: String?,
    val questionText: String,
    val questionType: String,
    val optionsJson: String,
    val correctAnswerJson: String?,
    val explanation: String?,
    val positiveMarks: Double?,
    val negativeMarks: Double?,
    val partialMarkingRuleJson: String?,
    val subject: String,
    val topic: String,
    val subtopic: String?,
    val difficulty: String,
    val sourceDocument: String?,
    val sourcePageNumber: Int?,
    val imagePathsJson: String,
    val casePassageText: String?,
    val tableMarkdown: String?,
    val validationStatus: String,
    val extractionConfidence: Float,
    val tagsJson: String,
    val version: Int,
    val isAmbiguousFlagged: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "exam_blueprints",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId")]
)
data class ExamBlueprintEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val title: String,
    val testMode: String,
    val examProfileId: String,
    val blueprintJson: String,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "exam_attempts",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId"), Index("status"), Index("startedAtEpochMs")]
)
data class ExamAttemptEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val blueprintId: String,
    val title: String,
    val testMode: String,
    val status: String,
    val examProfileSnapshotJson: String,
    val questionSnapshotsJson: String,
    val responsesJson: String,
    val startedAtEpochMs: Long,
    val startedElapsedRealtimeMs: Long,
    val lastHeartbeatEpochMs: Long,
    val lastHeartbeatElapsedRealtimeMs: Long,
    val accumulatedActiveMs: Long,
    val totalDurationMs: Long,
    val currentQuestionIndex: Int,
    val currentSectionIndex: Int,
    val sectionRemainingMsJson: String,
    val lockedSectionsJson: String,
    val completedAtEpochMs: Long?,
    val scoringSummaryJson: String?
)

@Entity(
    tableName = "generated_reports",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId"), Index("attemptId")]
)
data class GeneratedReportEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val attemptId: String?,
    val reportType: String,
    val title: String,
    val filePath: String,
    val createdAtEpochMs: Long
)
