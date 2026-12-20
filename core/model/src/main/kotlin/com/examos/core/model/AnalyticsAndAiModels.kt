package com.examos.core.model

import kotlinx.serialization.Serializable

@Serializable
data class AnalyticsFilter(
    val examName: String? = null,
    val examYear: Int? = null,
    val subject: String? = null,
    val topic: String? = null,
    val fromEpochMs: Long? = null,
    val toEpochMs: Long? = null,
    val testMode: TestMode? = null
)

@Serializable
data class SubjectPerformanceMetric(
    val subject: String,
    val totalQuestions: Int,
    val attempted: Int,
    val correct: Int,
    val incorrect: Int,
    val marksObtained: Double,
    val maxMarks: Double,
    val accuracyPercent: Double,
    val attemptRatePercent: Double,
    val averageTimeMs: Long
)

@Serializable
data class TopicPerformanceMetric(
    val subject: String,
    val topic: String,
    val totalQuestions: Int,
    val attempted: Int,
    val correct: Int,
    val incorrect: Int,
    val repeatedMistakeCount: Int,
    val accuracyPercent: Double,
    val hasSufficientEvidence: Boolean,
    val questionIds: List<String> = emptyList()
)

@Serializable
data class QuestionTypeMetric(
    val questionType: QuestionType,
    val totalQuestions: Int,
    val attempted: Int,
    val correct: Int,
    val incorrect: Int,
    val partiallyCorrect: Int,
    val marksObtained: Double,
    val accuracyPercent: Double
)

@Serializable
data class DifficultyMetric(
    val difficulty: DifficultyLevel,
    val totalQuestions: Int,
    val attempted: Int,
    val correct: Int,
    val incorrect: Int,
    val marksObtained: Double,
    val accuracyPercent: Double
)

@Serializable
data class TimeManagementMetrics(
    val totalTimeSpentMs: Long,
    val averageTimePerQuestionMs: Long,
    val fastestQuestions: List<QuestionTimeEntry>,
    val slowestQuestions: List<QuestionTimeEntry>,
    val disproportionatelySlowQuestions: List<QuestionTimeEntry>,
    val sectionTimeMs: Map<String, Long>
)

@Serializable
data class QuestionTimeEntry(
    val attemptId: String,
    val questionId: String,
    val questionNumber: Int,
    val subject: String,
    val topic: String,
    val timeSpentMs: Long,
    val outcome: QuestionOutcome
)

@Serializable
data class AttemptTrendPoint(
    val attemptId: String,
    val title: String,
    val examName: String,
    val timestampEpochMs: Long,
    val percentage: Double,
    val accuracyPercent: Double,
    val marksObtained: Double,
    val maxMarks: Double
)

@Serializable
data class AttemptComparison(
    val baselineAttempt: AttemptTrendPoint,
    val targetAttempt: AttemptTrendPoint,
    val scoreDelta: Double,
    val percentageDelta: Double,
    val accuracyDelta: Double,
    val subjectDeltas: Map<String, Double>
)

@Serializable
data class AnalyticsSnapshot(
    val totalTestsAttempted: Int,
    val totalQuestionsAttempted: Int,
    val totalQuestionsSeen: Int,
    val averageScore: Double,
    val bestScore: Double,
    val averagePercentage: Double,
    val averageAccuracy: Double,
    val totalTestTimeMs: Long,
    val totalNegativeMarkingLoss: Double,
    val unattemptedOpportunityCount: Int,
    val hasSufficientOverallData: Boolean,
    val subjectMetrics: List<SubjectPerformanceMetric>,
    val topicMetrics: List<TopicPerformanceMetric>,
    val strongTopics: List<TopicPerformanceMetric>,
    val weakTopics: List<TopicPerformanceMetric>,
    val insufficientEvidenceTopics: List<TopicPerformanceMetric>,
    val questionTypeMetrics: List<QuestionTypeMetric>,
    val difficultyMetrics: List<DifficultyMetric>,
    val timeMetrics: TimeManagementMetrics,
    val trendPoints: List<AttemptTrendPoint>,
    val persistentWeakTopics: List<TopicPerformanceMetric>
)

@Serializable
data class AiAnalysisConsentConfig(
    val shareIncorrectQuestionSummaries: Boolean = true,
    val shareTopicAccuracyStats: Boolean = true,
    val shareTimeManagementStats: Boolean = true,
    val shareQuestionTypeStats: Boolean = true,
    val includeQuestionText: Boolean = false,
    val userConsentConfirmed: Boolean = false
)

@Serializable
data class AiAnalysisResult(
    val providerName: String,
    val isOfflineFallback: Boolean,
    val generatedAtEpochMs: Long,
    val conceptualGaps: List<String>,
    val repeatedTopicMistakes: List<String>,
    val revisionPriorities: List<String>,
    val timeManagementAdvice: List<String>,
    val questionTypeWeaknesses: List<String>,
    val attemptComparisonNotes: List<String>,
    val suggestedPracticeDistribution: Map<String, Int>,
    val actionableNextSteps: List<String>,
    val groundingNote: String,
    val rawNotice: String? = null
)

@Serializable
data class GeneratedReportRecord(
    val id: String,
    val profileId: String,
    val attemptId: String?,
    val reportType: ReportType,
    val title: String,
    val filePath: String,
    val createdAtEpochMs: Long
)

@Serializable
enum class ReportType(val label: String) {
    ASSESSMENT_REPORT("Assessment Report"),
    PERFORMANCE_ANALYSIS_REPORT("Performance Analysis Report")
}
