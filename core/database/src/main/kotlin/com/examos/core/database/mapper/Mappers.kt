package com.examos.core.database.mapper

import com.examos.core.database.entity.ExamAttemptEntity
import com.examos.core.database.entity.ExamBlueprintEntity
import com.examos.core.database.entity.ExamProfileEntity
import com.examos.core.database.entity.GeneratedReportEntity
import com.examos.core.database.entity.QuestionBankEntity
import com.examos.core.database.entity.QuestionEntity
import com.examos.core.database.entity.UserProfileEntity
import com.examos.core.model.AttemptQuestionSnapshot
import com.examos.core.model.AttemptScoringSummary
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.DifficultyLevel
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamTestBlueprint
import com.examos.core.model.GeneratedReportRecord
import com.examos.core.model.MarkingRule
import com.examos.core.model.Question
import com.examos.core.model.QuestionBank
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.ReportType
import com.examos.core.model.TestMode
import com.examos.core.model.UserProfile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object DbJson {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}

fun UserProfileEntity.toDomain() = UserProfile(
    id = id,
    displayName = displayName,
    avatarIdentifier = avatarIdentifier,
    avatarImagePath = avatarImagePath,
    pinHash = pinHash,
    pinSalt = pinSalt,
    biometricEnabled = biometricEnabled,
    isGuest = isGuest,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun UserProfile.toEntity() = UserProfileEntity(
    id = id,
    displayName = displayName,
    avatarIdentifier = avatarIdentifier,
    avatarImagePath = avatarImagePath,
    pinHash = pinHash,
    pinSalt = pinSalt,
    biometricEnabled = biometricEnabled,
    isGuest = isGuest,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun ExamProfileEntity.toDomain(): ExamProfile = DbJson.json.decodeFromString(configJson)

fun ExamProfile.toEntity() = ExamProfileEntity(
    id = id,
    ownerProfileId = ownerProfileId,
    name = name,
    shortName = shortName,
    category = category.name,
    year = year,
    stage = stage,
    paper = paper,
    verificationStatus = verificationStatus.name,
    sourceDate = sourceDate,
    version = version,
    isBuiltIn = isBuiltIn,
    configJson = DbJson.json.encodeToString(this),
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun QuestionBankEntity.toDomain() = QuestionBank(
    id = id,
    profileId = profileId,
    name = name,
    description = description,
    targetExamId = targetExamId,
    targetExamName = targetExamName,
    subject = subject,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun QuestionBank.toEntity() = QuestionBankEntity(
    id = id,
    profileId = profileId,
    name = name,
    description = description,
    targetExamId = targetExamId,
    targetExamName = targetExamName,
    subject = subject,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun QuestionEntity.toDomain(): Question = Question(
    id = id,
    bankId = bankId,
    profileId = profileId,
    questionNumberInSource = questionNumberInSource,
    questionText = questionText,
    questionType = QuestionType.valueOf(questionType),
    options = DbJson.json.decodeFromString<List<QuestionOption>>(optionsJson),
    correctAnswer = correctAnswerJson?.let { DbJson.json.decodeFromString<CorrectAnswer>(it) },
    explanation = explanation,
    positiveMarks = positiveMarks,
    negativeMarks = negativeMarks,
    partialMarkingRule = partialMarkingRuleJson?.let { DbJson.json.decodeFromString<MarkingRule>(it) },
    subject = subject,
    topic = topic,
    subtopic = subtopic,
    difficulty = DifficultyLevel.valueOf(difficulty),
    sourceDocument = sourceDocument,
    sourcePageNumber = sourcePageNumber,
    imagePaths = DbJson.json.decodeFromString<List<String>>(imagePathsJson),
    casePassageText = casePassageText,
    tableMarkdown = tableMarkdown,
    validationStatus = QuestionValidationStatus.valueOf(validationStatus),
    extractionConfidence = extractionConfidence,
    tags = DbJson.json.decodeFromString<List<String>>(tagsJson),
    version = version,
    isAmbiguousFlagged = isAmbiguousFlagged,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Question.toEntity(): QuestionEntity = QuestionEntity(
    id = id,
    bankId = bankId,
    profileId = profileId,
    questionNumberInSource = questionNumberInSource,
    questionText = questionText,
    questionType = questionType.name,
    optionsJson = DbJson.json.encodeToString(options),
    correctAnswerJson = correctAnswer?.let { DbJson.json.encodeToString(it) },
    explanation = explanation,
    positiveMarks = positiveMarks,
    negativeMarks = negativeMarks,
    partialMarkingRuleJson = partialMarkingRule?.let { DbJson.json.encodeToString(it) },
    subject = subject,
    topic = topic,
    subtopic = subtopic,
    difficulty = difficulty.name,
    sourceDocument = sourceDocument,
    sourcePageNumber = sourcePageNumber,
    imagePathsJson = DbJson.json.encodeToString(imagePaths),
    casePassageText = casePassageText,
    tableMarkdown = tableMarkdown,
    validationStatus = validationStatus.name,
    extractionConfidence = extractionConfidence,
    tagsJson = DbJson.json.encodeToString(tags),
    version = version,
    isAmbiguousFlagged = isAmbiguousFlagged,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun ExamBlueprintEntity.toDomain(): ExamTestBlueprint = DbJson.json.decodeFromString(blueprintJson)

fun ExamTestBlueprint.toEntity() = ExamBlueprintEntity(
    id = id,
    profileId = profileId,
    title = title,
    testMode = testMode.name,
    examProfileId = examProfileId,
    blueprintJson = DbJson.json.encodeToString(this),
    createdAtEpochMs = createdAtEpochMs
)

fun ExamAttemptEntity.toDomain(): ExamAttempt = ExamAttempt(
    id = id,
    profileId = profileId,
    blueprintId = blueprintId,
    title = title,
    testMode = TestMode.valueOf(testMode),
    examProfileSnapshot = DbJson.json.decodeFromString(examProfileSnapshotJson),
    questionSnapshots = DbJson.json.decodeFromString<List<AttemptQuestionSnapshot>>(questionSnapshotsJson),
    responses = DbJson.json.decodeFromString<Map<String, CandidateResponse>>(responsesJson),
    status = AttemptStatus.valueOf(status),
    startedAtEpochMs = startedAtEpochMs,
    startedElapsedRealtimeMs = startedElapsedRealtimeMs,
    lastHeartbeatEpochMs = lastHeartbeatEpochMs,
    lastHeartbeatElapsedRealtimeMs = lastHeartbeatElapsedRealtimeMs,
    accumulatedActiveMs = accumulatedActiveMs,
    totalDurationMs = totalDurationMs,
    currentQuestionIndex = currentQuestionIndex,
    currentSectionIndex = currentSectionIndex,
    sectionRemainingMs = DbJson.json.decodeFromString<Map<String, Long>>(sectionRemainingMsJson),
    lockedSections = DbJson.json.decodeFromString<Set<String>>(lockedSectionsJson),
    completedAtEpochMs = completedAtEpochMs,
    scoringSummary = scoringSummaryJson?.let { DbJson.json.decodeFromString<AttemptScoringSummary>(it) }
)

fun ExamAttempt.toEntity() = ExamAttemptEntity(
    id = id,
    profileId = profileId,
    blueprintId = blueprintId,
    title = title,
    testMode = testMode.name,
    status = status.name,
    examProfileSnapshotJson = DbJson.json.encodeToString(examProfileSnapshot),
    questionSnapshotsJson = DbJson.json.encodeToString(questionSnapshots),
    responsesJson = DbJson.json.encodeToString(responses),
    startedAtEpochMs = startedAtEpochMs,
    startedElapsedRealtimeMs = startedElapsedRealtimeMs,
    lastHeartbeatEpochMs = lastHeartbeatEpochMs,
    lastHeartbeatElapsedRealtimeMs = lastHeartbeatElapsedRealtimeMs,
    accumulatedActiveMs = accumulatedActiveMs,
    totalDurationMs = totalDurationMs,
    currentQuestionIndex = currentQuestionIndex,
    currentSectionIndex = currentSectionIndex,
    sectionRemainingMsJson = DbJson.json.encodeToString(sectionRemainingMs),
    lockedSectionsJson = DbJson.json.encodeToString(lockedSections),
    completedAtEpochMs = completedAtEpochMs,
    scoringSummaryJson = scoringSummary?.let { DbJson.json.encodeToString(it) }
)

fun GeneratedReportEntity.toDomain() = GeneratedReportRecord(
    id = id,
    profileId = profileId,
    attemptId = attemptId,
    reportType = ReportType.valueOf(reportType),
    title = title,
    filePath = filePath,
    createdAtEpochMs = createdAtEpochMs
)

fun GeneratedReportRecord.toEntity() = GeneratedReportEntity(
    id = id,
    profileId = profileId,
    attemptId = attemptId,
    reportType = reportType.name,
    title = title,
    filePath = filePath,
    createdAtEpochMs = createdAtEpochMs
)
