package com.examos.domain.analytics

import com.examos.core.model.AttemptQuestionSnapshot
import com.examos.core.model.AttemptScoringSummary
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.DifficultyLevel
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamCategory
import com.examos.core.model.ExamProfile
import com.examos.core.model.Question
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.TestMode
import com.examos.domain.scoring.ScoringEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsEngineTest {

    private val profile = ExamProfile(
        id = "ex1",
        name = "GATE",
        shortName = "GATE",
        category = ExamCategory.ENGINEERING_SCIENTIFIC,
        durationMinutes = 60,
        totalQuestions = 10,
        maxMarks = 10.0,
        defaultPositiveMarks = 1.0,
        defaultNegativeMarks = 0.25
    )

    private fun q(id: String, subject: String, topic: String, ans: String = "A") = Question(
        id = id,
        bankId = "b1",
        profileId = "p1",
        questionText = "Q $id",
        questionType = QuestionType.SINGLE_CHOICE_MCQ,
        options = listOf(QuestionOption("A", "1"), QuestionOption("B", "2")),
        correctAnswer = CorrectAnswer(selectedLabels = listOf(ans)),
        subject = subject,
        topic = topic,
        difficulty = DifficultyLevel.MEDIUM,
        validationStatus = QuestionValidationStatus.VERIFIED,
        createdAtEpochMs = 0L,
        updatedAtEpochMs = 0L
    )

    @Test
    fun `separates sufficient evidence topics from insufficient evidence topics and computes attempt comparison`() {
        val qs1 = listOf(
            q("q1", "CS", "Graphs"),
            q("q2", "CS", "Graphs"),
            q("q3", "CS", "Graphs"),
            q("q4", "Math", "Probability") // only 1 question -> insufficient evidence (< 3)
        )
        val a1 = ExamAttempt(
            id = "att1",
            profileId = "p1",
            blueprintId = "bp1",
            title = "Attempt 1",
            testMode = TestMode.CUSTOM_COUNT,
            examProfileSnapshot = profile,
            questionSnapshots = qs1.mapIndexed { idx, qu -> AttemptQuestionSnapshot(idx, "Sec", qu) },
            responses = mapOf(
                "q1" to CandidateResponse("q1", selectedOptionLabels = listOf("B"), timeSpentMs = 10_000L), // wrong
                "q2" to CandidateResponse("q2", selectedOptionLabels = listOf("B"), timeSpentMs = 15_000L), // wrong
                "q3" to CandidateResponse("q3", selectedOptionLabels = listOf("B"), timeSpentMs = 120_000L), // wrong + slow
                "q4" to CandidateResponse("q4", selectedOptionLabels = listOf("A"), timeSpentMs = 12_000L) // right
            ),
            status = AttemptStatus.COMPLETED,
            startedAtEpochMs = 1000L,
            startedElapsedRealtimeMs = 10L,
            lastHeartbeatEpochMs = 157_000L,
            lastHeartbeatElapsedRealtimeMs = 157_000L,
            accumulatedActiveMs = 157_000L,
            totalDurationMs = 3600_000L
        ).let { it.copy(scoringSummary = ScoringEngine.evaluateAttempt(it)) }

        val a2 = a1.copy(
            id = "att2",
            title = "Attempt 2",
            startedAtEpochMs = 5000L,
            responses = mapOf(
                "q1" to CandidateResponse("q1", selectedOptionLabels = listOf("A"), timeSpentMs = 10_000L),
                "q2" to CandidateResponse("q2", selectedOptionLabels = listOf("A"), timeSpentMs = 12_000L),
                "q3" to CandidateResponse("q3", selectedOptionLabels = listOf("B"), timeSpentMs = 20_000L),
                "q4" to CandidateResponse("q4", selectedOptionLabels = listOf("A"), timeSpentMs = 10_000L)
            )
        ).let { it.copy(scoringSummary = ScoringEngine.evaluateAttempt(it)) }

        val snapshot = AnalyticsEngine.compute(listOf(a1, a2))
        assertEquals(2, snapshot.totalTestsAttempted)
        assertTrue(snapshot.hasSufficientOverallData)
        assertTrue(snapshot.weakTopics.any { it.topic == "Graphs" })
        assertTrue(snapshot.insufficientEvidenceTopics.any { it.topic == "Probability" })
        assertFalse(snapshot.strongTopics.any { it.topic == "Probability" })

        val cmp = AnalyticsEngine.compareAttempts(a1, a2)
        assertTrue(cmp.scoreDelta > 0.0)
        assertTrue(cmp.accuracyDelta > 0.0)

        val offlineAdvice = OfflineDeterministicAdvisor.generate(snapshot, listOf(a1, a2), 9999L)
        assertTrue(offlineAdvice.isOfflineFallback)
        assertTrue(offlineAdvice.revisionPriorities.isNotEmpty())
    }
}
