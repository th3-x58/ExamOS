package com.examos.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TestMode(val displayName: String) {
    FULL_LENGTH_MOCK("Full-Length Mock Test"),
    SECTIONAL("Sectional Test"),
    SUBJECT_WISE("Subject-Wise Test"),
    TOPIC_WISE("Topic-Wise Test"),
    DIFFICULTY_WISE("Difficulty-Wise Test"),
    CUSTOM_COUNT("Custom Question Count"),
    RANDOMIZED_PRACTICE("Randomized Practice"),
    PREVIOUS_YEAR_SIMULATION("Previous-Year Paper Simulation")
}

@Serializable
data class ExamTestBlueprint(
    val id: String,
    val profileId: String,
    val title: String,
    val testMode: TestMode,
    val examProfileId: String,
    val examProfileSnapshot: ExamProfile,
    val questionIds: List<String> = emptyList(),
    val questionCount: Int,
    val maxMarks: Double,
    val durationMinutes: Int,
    val sectionalTimingEnabled: Boolean = false,
    val navigationRule: SectionNavigationRule = SectionNavigationRule.FREE,
    val selectedSections: List<String> = emptyList(),
    val selectedSubjects: List<String> = emptyList(),
    val selectedTopics: List<String> = emptyList(),
    val selectedDifficulties: List<DifficultyLevel> = emptyList(),
    val selectedQuestionTypes: List<QuestionType> = emptyList(),
    val negativeMarkingOverride: Double? = null,
    val randomizeQuestions: Boolean = false,
    val randomizeOptions: Boolean = false,
    val allowDuplicateQuestions: Boolean = false,
    val includeUnverifiedQuestions: Boolean = false,
    val createdAtEpochMs: Long
)

@Serializable
enum class PaletteState {
    NOT_VISITED,
    VISITED_UNANSWERED,
    ANSWERED,
    MARKED_FOR_REVIEW,
    ANSWERED_AND_MARKED_FOR_REVIEW
}

@Serializable
enum class AttemptStatus {
    IN_PROGRESS,
    COMPLETED,
    AUTO_SUBMITTED,
    ABANDONED
}

@Serializable
enum class QuestionOutcome(val label: String) {
    CORRECT("Correct"),
    INCORRECT("Incorrect"),
    PARTIALLY_CORRECT("Partially Correct"),
    UNATTEMPTED("Unattempted"),
    PENDING_MANUAL_GRADE("Pending Manual Grading")
}

@Serializable
data class CandidateResponse(
    val questionId: String,
    val selectedOptionLabels: List<String> = emptyList(),
    val numericalInput: String? = null,
    val textInput: String? = null,
    val paletteState: PaletteState = PaletteState.NOT_VISITED,
    val timeSpentMs: Long = 0L,
    val visitCount: Int = 0,
    val manualAwardedMarks: Double? = null,
    val manualFeedback: String? = null,
    val updatedAtEpochMs: Long = 0L
) {
    val hasAnswer: Boolean
        get() = selectedOptionLabels.isNotEmpty() || !numericalInput.isNullOrBlank() || !textInput.isNullOrBlank()
}

@Serializable
data class AttemptQuestionSnapshot(
    val orderIndex: Int,
    val sectionName: String,
    val question: Question
)

@Serializable
data class QuestionResult(
    val questionId: String,
    val questionNumber: Int,
    val sectionName: String,
    val questionSnapshot: Question,
    val candidateResponse: CandidateResponse,
    val outcome: QuestionOutcome,
    val marksAwarded: Double,
    val marksDeducted: Double,
    val maxPossibleMarks: Double
)

@Serializable
data class SectionResult(
    val sectionName: String,
    val totalQuestions: Int,
    val attempted: Int,
    val correct: Int,
    val incorrect: Int,
    val partiallyCorrect: Int,
    val unattempted: Int,
    val pendingManual: Int,
    val marksObtained: Double,
    val maxMarks: Double,
    val accuracyPercent: Double,
    val timeSpentMs: Long
)

@Serializable
data class AttemptScoringSummary(
    val totalQuestions: Int,
    val attemptedCount: Int,
    val correctCount: Int,
    val incorrectCount: Int,
    val partiallyCorrectCount: Int,
    val unattemptedCount: Int,
    val pendingManualCount: Int,
    val marksObtained: Double,
    val marksGained: Double,
    val marksDeducted: Double,
    val maxMarks: Double,
    val percentage: Double,
    val accuracyPercent: Double,
    val totalTimeSpentMs: Long,
    val sectionResults: List<SectionResult>,
    val questionResults: List<QuestionResult>
)

@Serializable
data class ExamAttempt(
    val id: String,
    val profileId: String,
    val blueprintId: String,
    val title: String,
    val testMode: TestMode,
    val examProfileSnapshot: ExamProfile,
    val questionSnapshots: List<AttemptQuestionSnapshot>,
    val responses: Map<String, CandidateResponse>,
    val status: AttemptStatus,
    val startedAtEpochMs: Long,
    val startedElapsedRealtimeMs: Long,
    val lastHeartbeatEpochMs: Long,
    val lastHeartbeatElapsedRealtimeMs: Long,
    val accumulatedActiveMs: Long,
    val totalDurationMs: Long,
    val currentQuestionIndex: Int = 0,
    val currentSectionIndex: Int = 0,
    val sectionRemainingMs: Map<String, Long> = emptyMap(),
    val lockedSections: Set<String> = emptySet(),
    val completedAtEpochMs: Long? = null,
    val scoringSummary: AttemptScoringSummary? = null
)
