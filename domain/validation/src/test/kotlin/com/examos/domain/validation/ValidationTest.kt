package com.examos.domain.validation

import com.examos.core.model.CorrectAnswer
import com.examos.core.model.Question
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ValidationTest {

    @Test
    fun `publish guard excludes unverified questions unless explicitly opted in`() {
        val verified = Question(
            id = "v1", bankId = "b", profileId = "p",
            questionText = "Valid Q", questionType = QuestionType.SINGLE_CHOICE_MCQ,
            options = listOf(QuestionOption("A", "1"), QuestionOption("B", "2")),
            correctAnswer = CorrectAnswer(selectedLabels = listOf("A")),
            validationStatus = QuestionValidationStatus.VERIFIED,
            createdAtEpochMs = 0L, updatedAtEpochMs = 0L
        )
        val needsReview = verified.copy(id = "r1", validationStatus = QuestionValidationStatus.NEEDS_REVIEW)
        val failed = verified.copy(id = "f1", validationStatus = QuestionValidationStatus.PARSING_FAILED)

        val defaultPublished = ImportPublishGuard.filterPublishableQuestions(listOf(verified, needsReview, failed), includeUnverified = false)
        assertEquals(listOf("v1"), defaultPublished.map { it.id })

        val practiceAllowed = ImportPublishGuard.filterPublishableQuestions(listOf(verified, needsReview, failed), includeUnverified = true)
        assertEquals(listOf("v1", "r1"), practiceAllowed.map { it.id })
    }
}
