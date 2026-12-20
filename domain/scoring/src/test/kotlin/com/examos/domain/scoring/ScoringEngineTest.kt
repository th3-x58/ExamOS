package com.examos.domain.scoring

import com.examos.core.model.AttemptQuestionSnapshot
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamCategory
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamSectionConfig
import com.examos.core.model.MarkingRule
import com.examos.core.model.PartialMarkingType
import com.examos.core.model.Question
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionOutcome
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.TestMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ScoringEngineTest {

    private fun sampleProfile(
        pos: Double = 2.0,
        neg: Double = 0.5,
        qOverrides: Map<QuestionType, MarkingRule> = emptyMap(),
        sections: List<ExamSectionConfig> = listOf(
            ExamSectionConfig("s1", "Section A", "CS", 10),
            ExamSectionConfig("s2", "Section B", "Math", 10)
        )
    ) = ExamProfile(
        id = "test_exam",
        name = "Test Exam",
        shortName = "TE",
        category = ExamCategory.ENGINEERING_SCIENTIFIC,
        durationMinutes = 60,
        totalQuestions = 20,
        maxMarks = 40.0,
        defaultPositiveMarks = pos,
        defaultNegativeMarks = neg,
        questionTypeMarkingOverrides = qOverrides,
        sections = sections
    )

    private fun baseQuestion(
        id: String,
        type: QuestionType,
        answer: CorrectAnswer?,
        pos: Double? = null,
        neg: Double? = null,
        partial: MarkingRule? = null
    ) = Question(
        id = id,
        bankId = "b1",
        profileId = "p1",
        questionText = "Question $id",
        questionType = type,
        options = listOf(
            QuestionOption("A", "Opt A"),
            QuestionOption("B", "Opt B"),
            QuestionOption("C", "Opt C"),
            QuestionOption("D", "Opt D")
        ),
        correctAnswer = answer,
        positiveMarks = pos,
        negativeMarks = neg,
        partialMarkingRule = partial,
        validationStatus = QuestionValidationStatus.VERIFIED,
        createdAtEpochMs = 0L,
        updatedAtEpochMs = 0L
    )

    @Test
    fun `single choice MCQ correct incorrect and unattempted`() {
        val profile = sampleProfile(pos = 4.0, neg = 1.0)
        val q1 = baseQuestion("q1", QuestionType.SINGLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("B")))
        val q2 = baseQuestion("q2", QuestionType.SINGLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("C")))
        val q3 = baseQuestion("q3", QuestionType.SINGLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("A")))

        val r1 = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", q1), CandidateResponse("q1", selectedOptionLabels = listOf("b")), profile)
        val r2 = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(1, "Section A", q2), CandidateResponse("q2", selectedOptionLabels = listOf("A")), profile)
        val r3 = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(2, "Section A", q3), CandidateResponse("q3"), profile)

        assertEquals(QuestionOutcome.CORRECT, r1.outcome)
        assertEquals(4.0, r1.marksAwarded, 1e-6)
        assertEquals(QuestionOutcome.INCORRECT, r2.outcome)
        assertEquals(1.0, r2.marksDeducted, 1e-6)
        assertEquals(QuestionOutcome.UNATTEMPTED, r3.outcome)
        assertEquals(0.0, r3.marksAwarded, 1e-6)
        assertEquals(0.0, r3.marksDeducted, 1e-6)
    }

    @Test
    fun `GATE style MSQ has no partial credit and zero negative marks`() {
        val gateOverrides = mapOf(
            QuestionType.MULTIPLE_CHOICE_MCQ to MarkingRule(positiveMarks = 2.0, negativeMarks = 0.0, partialMarkingType = PartialMarkingType.NONE)
        )
        val profile = sampleProfile(pos = 1.0, neg = 0.33, qOverrides = gateOverrides)
        val msq = baseQuestion("q_msq", QuestionType.MULTIPLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("A", "C")))

        val exact = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", msq), CandidateResponse("q_msq", selectedOptionLabels = listOf("C", "A")), profile)
        val partialSubset = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", msq), CandidateResponse("q_msq", selectedOptionLabels = listOf("A")), profile)

        assertEquals(QuestionOutcome.CORRECT, exact.outcome)
        assertEquals(2.0, exact.marksAwarded, 1e-6)
        assertEquals(QuestionOutcome.INCORRECT, partialSubset.outcome)
        assertEquals(0.0, partialSubset.marksDeducted, 1e-6)
    }

    @Test
    fun `JEE Advanced partial marking awards per correct option if no wrong selected and deducts if any wrong`() {
        val jeeOverrides = mapOf(
            QuestionType.MULTIPLE_CHOICE_MCQ to MarkingRule(
                positiveMarks = 4.0,
                negativeMarks = 2.0,
                partialMarkingType = PartialMarkingType.PER_CORRECT_OPTION_NO_WRONG
            )
        )
        val profile = sampleProfile(qOverrides = jeeOverrides)
        val msq = baseQuestion("q_jee", QuestionType.MULTIPLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("A", "B", "D", "C")))

        val twoOfFour = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", msq), CandidateResponse("q_jee", selectedOptionLabels = listOf("A", "C")), profile)
        assertEquals(QuestionOutcome.PARTIALLY_CORRECT, twoOfFour.outcome)
        assertEquals(2.0, twoOfFour.marksAwarded, 1e-6)

        val msq2 = baseQuestion("q_jee2", QuestionType.MULTIPLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("A", "B")))
        val withWrong = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", msq2), CandidateResponse("q_jee2", selectedOptionLabels = listOf("A", "D")), profile)
        assertEquals(QuestionOutcome.INCORRECT, withWrong.outcome)
        assertEquals(2.0, withWrong.marksDeducted, 1e-6)
    }

    @Test
    fun `NAT numerical tolerance and range checks`() {
        val profile = sampleProfile(pos = 2.0, neg = 0.0)
        val natTol = baseQuestion("n1", QuestionType.NUMERICAL_ANSWER_TYPE, CorrectAnswer(numericalValue = 3.14, numericalTolerance = 0.02))
        val natRange = baseQuestion("n2", QuestionType.NUMERICAL_ANSWER_TYPE, CorrectAnswer(numericalMin = 9.8, numericalMax = 10.2))

        val insideTol = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", natTol), CandidateResponse("n1", numericalInput = "3.15"), profile)
        val outsideTol = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(0, "Section A", natTol), CandidateResponse("n1", numericalInput = "3.20"), profile)
        val insideRange = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(1, "Section A", natRange), CandidateResponse("n2", numericalInput = "10.0"), profile)
        val invalidStr = ScoringEngine.evaluateQuestion(AttemptQuestionSnapshot(1, "Section A", natRange), CandidateResponse("n2", numericalInput = "abc"), profile)

        assertEquals(QuestionOutcome.CORRECT, insideTol.outcome)
        assertEquals(QuestionOutcome.INCORRECT, outsideTol.outcome)
        assertEquals(QuestionOutcome.CORRECT, insideRange.outcome)
        assertEquals(QuestionOutcome.INCORRECT, invalidStr.outcome)
    }

    @Test
    fun `descriptive question remains pending until manually graded and section totals aggregate deterministically`() {
        val profile = sampleProfile(pos = 5.0, neg = 1.0)
        val qMcq = baseQuestion("q1", QuestionType.SINGLE_CHOICE_MCQ, CorrectAnswer(selectedLabels = listOf("A")))
        val qDesc = baseQuestion("q2", QuestionType.DESCRIPTIVE_ESSAY, CorrectAnswer(textAnswer = "Rubric"), pos = 10.0, neg = 0.0)

        val attempt = ExamAttempt(
            id = "a1",
            profileId = "p1",
            blueprintId = "bp1",
            title = "Mixed Test",
            testMode = TestMode.CUSTOM_COUNT,
            examProfileSnapshot = profile,
            questionSnapshots = listOf(
                AttemptQuestionSnapshot(0, "Section A", qMcq),
                AttemptQuestionSnapshot(1, "Section B", qDesc)
            ),
            responses = mapOf(
                "q1" to CandidateResponse("q1", selectedOptionLabels = listOf("A"), timeSpentMs = 15_000L),
                "q2" to CandidateResponse("q2", textInput = "Detailed answer", timeSpentMs = 45_000L)
            ),
            status = AttemptStatus.COMPLETED,
            startedAtEpochMs = 1000L,
            startedElapsedRealtimeMs = 100L,
            lastHeartbeatEpochMs = 61000L,
            lastHeartbeatElapsedRealtimeMs = 60100L,
            accumulatedActiveMs = 60000L,
            totalDurationMs = 3600_000L
        )

        val beforeGrade = ScoringEngine.evaluateAttempt(attempt)
        assertEquals(1, beforeGrade.pendingManualCount)
        assertEquals(5.0, beforeGrade.marksObtained, 1e-6)
        assertEquals(2, beforeGrade.sectionResults.size)

        val gradedAttempt = attempt.copy(
            responses = attempt.responses.toMutableMap().apply {
                put("q2", attempt.responses["q2"]!!.copy(manualAwardedMarks = 7.5))
            }
        )
        val afterGrade = ScoringEngine.evaluateAttempt(gradedAttempt)
        assertEquals(0, afterGrade.pendingManualCount)
        assertEquals(12.5, afterGrade.marksObtained, 1e-6)
        assertEquals(15.0, afterGrade.maxMarks, 1e-6)
    }
}
