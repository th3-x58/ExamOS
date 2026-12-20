package com.examos.domain.validation

import com.examos.core.model.CorrectAnswer
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExtractedQuestionDraft
import com.examos.core.model.Question
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus

object QuestionValidator {

    fun evaluateStatus(
        questionText: String,
        questionType: QuestionType,
        optionLabels: List<String>,
        correctAnswer: CorrectAnswer?,
        extractionConfidence: Float = 1.0f,
        isDuplicate: Boolean = false,
        isAmbiguous: Boolean = false,
        explicitlyVerifiedByUser: Boolean = false
    ): QuestionValidationStatus {
        if (questionText.isBlank()) return QuestionValidationStatus.PARSING_FAILED

        val requiresOptions = questionType in setOf(
            QuestionType.SINGLE_CHOICE_MCQ,
            QuestionType.MULTIPLE_CHOICE_MCQ,
            QuestionType.TRUE_FALSE
        )
        if (requiresOptions && optionLabels.size < 2) {
            return QuestionValidationStatus.INCOMPLETE
        }

        val hasAnswer = hasValidAnswer(questionType, correctAnswer)
        if (questionType.isAutoGradable && !hasAnswer) {
            return QuestionValidationStatus.ANSWER_MISSING
        }

        if (requiresOptions && correctAnswer != null && correctAnswer.selectedLabels.isNotEmpty()) {
            val normalizedOpts = optionLabels.map { it.trim().uppercase() }.toSet()
            val invalidLabels = correctAnswer.selectedLabels.any { it.trim().uppercase() !in normalizedOpts }
            if (invalidLabels) return QuestionValidationStatus.NEEDS_REVIEW
        }

        if (!explicitlyVerifiedByUser) {
            if (isAmbiguous || isDuplicate || extractionConfidence < 0.72f) {
                return QuestionValidationStatus.NEEDS_REVIEW
            }
        }

        return QuestionValidationStatus.VERIFIED
    }

    fun evaluateDraft(draft: ExtractedQuestionDraft, explicitlyVerifiedByUser: Boolean = false): QuestionValidationStatus {
        return evaluateStatus(
            questionText = draft.questionText,
            questionType = draft.questionType,
            optionLabels = draft.options.map { it.label },
            correctAnswer = draft.effectiveAnswer,
            extractionConfidence = draft.extractionConfidence,
            isDuplicate = draft.duplicateOfQuestionId != null,
            isAmbiguous = draft.extractionNotes.isNotEmpty(),
            explicitlyVerifiedByUser = explicitlyVerifiedByUser
        )
    }

    fun hasValidAnswer(questionType: QuestionType, answer: CorrectAnswer?): Boolean {
        if (answer == null) return false
        return when (questionType) {
            QuestionType.SINGLE_CHOICE_MCQ,
            QuestionType.MULTIPLE_CHOICE_MCQ,
            QuestionType.TRUE_FALSE -> answer.selectedLabels.isNotEmpty()
            QuestionType.NUMERICAL_ANSWER_TYPE ->
                answer.numericalValue != null || (answer.numericalMin != null && answer.numericalMax != null)
            QuestionType.SHORT_ANSWER,
            QuestionType.DESCRIPTIVE_ESSAY ->
                !answer.textAnswer.isNullOrBlank() || answer.acceptedKeywords.isNotEmpty()
            QuestionType.IMAGE_BASED,
            QuestionType.CASE_BASED,
            QuestionType.TABLE_DIAGRAM_MATH ->
                answer.selectedLabels.isNotEmpty() ||
                    answer.numericalValue != null ||
                    (answer.numericalMin != null && answer.numericalMax != null) ||
                    !answer.textAnswer.isNullOrBlank()
        }
    }
}

object ImportPublishGuard {
    fun filterPublishableQuestions(
        questions: List<Question>,
        includeUnverified: Boolean
    ): List<Question> {
        return if (includeUnverified) {
            questions.filter { it.validationStatus != QuestionValidationStatus.PARSING_FAILED }
        } else {
            questions.filter { it.validationStatus == QuestionValidationStatus.VERIFIED }
        }
    }
}

object ExamProfileValidator {
    fun validate(profile: ExamProfile): List<String> {
        val errors = mutableListOf<String>()
        if (profile.name.isBlank()) errors += "Examination name is required."
        if (profile.durationMinutes <= 0) errors += "Duration must be greater than 0 minutes."
        if (profile.totalQuestions <= 0) errors += "Total questions must be greater than 0."
        if (profile.maxMarks <= 0.0) errors += "Maximum marks must be greater than 0."
        if (profile.defaultPositiveMarks <= 0.0) errors += "Positive marks must be greater than 0."
        if (profile.defaultNegativeMarks < 0.0) errors += "Negative marks cannot be negative."
        return errors
    }
}
