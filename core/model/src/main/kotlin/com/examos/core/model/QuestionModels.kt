package com.examos.core.model

import kotlinx.serialization.Serializable

@Serializable
data class QuestionBank(
    val id: String,
    val profileId: String,
    val name: String,
    val description: String = "",
    val targetExamId: String? = null,
    val targetExamName: String? = null,
    val subject: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
data class QuestionOption(
    val label: String,
    val text: String,
    val imagePath: String? = null
)

@Serializable
data class CorrectAnswer(
    val selectedLabels: List<String> = emptyList(),
    val numericalValue: Double? = null,
    val numericalMin: Double? = null,
    val numericalMax: Double? = null,
    val numericalTolerance: Double = 0.0,
    val textAnswer: String? = null,
    val acceptedKeywords: List<String> = emptyList()
)

@Serializable
data class Question(
    val id: String,
    val bankId: String,
    val profileId: String,
    val questionNumberInSource: String? = null,
    val questionText: String,
    val questionType: QuestionType,
    val options: List<QuestionOption> = emptyList(),
    val correctAnswer: CorrectAnswer? = null,
    val explanation: String? = null,
    val positiveMarks: Double? = null,
    val negativeMarks: Double? = null,
    val partialMarkingRule: MarkingRule? = null,
    val subject: String = "General",
    val topic: String = "General",
    val subtopic: String? = null,
    val difficulty: DifficultyLevel = DifficultyLevel.MEDIUM,
    val sourceDocument: String? = null,
    val sourcePageNumber: Int? = null,
    val imagePaths: List<String> = emptyList(),
    val casePassageText: String? = null,
    val tableMarkdown: String? = null,
    val validationStatus: QuestionValidationStatus = QuestionValidationStatus.NEEDS_REVIEW,
    val extractionConfidence: Float = 1.0f,
    val tags: List<String> = emptyList(),
    val version: Int = 1,
    val isAmbiguousFlagged: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
data class ExtractedQuestionDraft(
    val tempId: String,
    val sourceDocumentName: String,
    val sourcePageNumber: Int? = null,
    val rawBlockText: String,
    val questionNumber: String? = null,
    val questionText: String,
    val questionType: QuestionType,
    val options: List<QuestionOption> = emptyList(),
    val detectedInlineAnswer: CorrectAnswer? = null,
    val matchedAnswerKey: CorrectAnswer? = null,
    val explanation: String? = null,
    val imagePaths: List<String> = emptyList(),
    val tableMarkdown: String? = null,
    val validationStatus: QuestionValidationStatus,
    val extractionConfidence: Float,
    val extractionNotes: List<String> = emptyList(),
    val duplicateOfQuestionId: String? = null,
    val duplicateSimilarity: Float = 0f,
    val subject: String = "General",
    val topic: String = "General",
    val difficulty: DifficultyLevel = DifficultyLevel.MEDIUM
) {
    val effectiveAnswer: CorrectAnswer? get() = matchedAnswerKey ?: detectedInlineAnswer
}
