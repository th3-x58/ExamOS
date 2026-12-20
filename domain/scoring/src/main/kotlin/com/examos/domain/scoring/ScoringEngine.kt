package com.examos.domain.scoring

import com.examos.core.model.AttemptQuestionSnapshot
import com.examos.core.model.AttemptScoringSummary
import com.examos.core.model.CandidateResponse
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamSectionConfig
import com.examos.core.model.MarkingRule
import com.examos.core.model.PartialMarkingType
import com.examos.core.model.Question
import com.examos.core.model.QuestionOutcome
import com.examos.core.model.QuestionResult
import com.examos.core.model.QuestionType
import com.examos.core.model.SectionResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

object ScoringEngine {

    fun resolveMarkingRule(
        question: Question,
        sectionConfig: ExamSectionConfig?,
        examProfile: ExamProfile
    ): MarkingRule {
        val baseRule = sectionConfig?.markingOverride
            ?: examProfile.questionTypeMarkingOverrides[question.questionType]
            ?: MarkingRule(
                positiveMarks = examProfile.defaultPositiveMarks,
                negativeMarks = examProfile.defaultNegativeMarks
            )

        val partialRule = question.partialMarkingRule
        return MarkingRule(
            positiveMarks = question.positiveMarks ?: partialRule?.positiveMarks ?: baseRule.positiveMarks,
            negativeMarks = question.negativeMarks ?: partialRule?.negativeMarks ?: baseRule.negativeMarks,
            partialMarkingType = partialRule?.partialMarkingType ?: baseRule.partialMarkingType,
            zeroMarksOnUnattempted = partialRule?.zeroMarksOnUnattempted ?: baseRule.zeroMarksOnUnattempted,
            numericalTolerance = partialRule?.numericalTolerance
                ?: question.correctAnswer?.numericalTolerance
                ?: baseRule.numericalTolerance
        )
    }

    fun evaluateQuestion(
        snapshot: AttemptQuestionSnapshot,
        response: CandidateResponse?,
        examProfile: ExamProfile
    ): QuestionResult {
        val question = snapshot.question
        val safeResponse = response ?: CandidateResponse(questionId = question.id)
        val sectionConfig = examProfile.sections.firstOrNull { it.name == snapshot.sectionName }
        val rule = resolveMarkingRule(question, sectionConfig, examProfile)

        if (!safeResponse.hasAnswer) {
            return QuestionResult(
                questionId = question.id,
                questionNumber = snapshot.orderIndex + 1,
                sectionName = snapshot.sectionName,
                questionSnapshot = question,
                candidateResponse = safeResponse,
                outcome = QuestionOutcome.UNATTEMPTED,
                marksAwarded = 0.0,
                marksDeducted = 0.0,
                maxPossibleMarks = rule.positiveMarks
            )
        }

        val answer = question.correctAnswer
        val (outcome, netMarks) = when (question.questionType) {
            QuestionType.SHORT_ANSWER,
            QuestionType.DESCRIPTIVE_ESSAY -> evaluateManualOrTextQuestion(safeResponse, answer, rule)

            QuestionType.NUMERICAL_ANSWER_TYPE -> evaluateNumericalQuestion(safeResponse, answer, rule)

            QuestionType.MULTIPLE_CHOICE_MCQ -> evaluateMultipleCorrectQuestion(safeResponse, answer, rule)

            QuestionType.SINGLE_CHOICE_MCQ,
            QuestionType.TRUE_FALSE,
            QuestionType.IMAGE_BASED,
            QuestionType.CASE_BASED,
            QuestionType.TABLE_DIAGRAM_MATH -> {
                if (answer != null && answer.selectedLabels.size > 1 && question.options.isNotEmpty()) {
                    evaluateMultipleCorrectQuestion(safeResponse, answer, rule)
                } else if (answer != null && answer.selectedLabels.isEmpty() &&
                    (answer.numericalValue != null || (answer.numericalMin != null && answer.numericalMax != null))
                ) {
                    evaluateNumericalQuestion(safeResponse, answer, rule)
                } else {
                    evaluateSingleChoiceQuestion(safeResponse, answer, rule)
                }
            }
        }

        val roundedNet = roundScore(netMarks)
        val awarded = if (roundedNet > 0.0) roundedNet else 0.0
        val deducted = if (roundedNet < 0.0) abs(roundedNet) else 0.0

        return QuestionResult(
            questionId = question.id,
            questionNumber = snapshot.orderIndex + 1,
            sectionName = snapshot.sectionName,
            questionSnapshot = question,
            candidateResponse = safeResponse,
            outcome = outcome,
            marksAwarded = awarded,
            marksDeducted = deducted,
            maxPossibleMarks = rule.positiveMarks
        )
    }

    private fun evaluateSingleChoiceQuestion(
        response: CandidateResponse,
        answer: CorrectAnswer?,
        rule: MarkingRule
    ): Pair<QuestionOutcome, Double> {
        if (answer == null || answer.selectedLabels.isEmpty()) {
            return QuestionOutcome.PENDING_MANUAL_GRADE to 0.0
        }
        val selected = response.selectedOptionLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()
        if (selected.isEmpty()) return QuestionOutcome.UNATTEMPTED to 0.0
        val expected = answer.selectedLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()
        return if (selected == expected) {
            QuestionOutcome.CORRECT to rule.positiveMarks
        } else {
            QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)
        }
    }

    private fun evaluateMultipleCorrectQuestion(
        response: CandidateResponse,
        answer: CorrectAnswer?,
        rule: MarkingRule
    ): Pair<QuestionOutcome, Double> {
        if (answer == null || answer.selectedLabels.isEmpty()) {
            return QuestionOutcome.PENDING_MANUAL_GRADE to 0.0
        }
        val selected = response.selectedOptionLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()
        if (selected.isEmpty()) return QuestionOutcome.UNATTEMPTED to 0.0
        val expected = answer.selectedLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()

        if (selected == expected) {
            return QuestionOutcome.CORRECT to rule.positiveMarks
        }

        val hasAnyWrong = (selected - expected).isNotEmpty()
        return when (rule.partialMarkingType) {
            PartialMarkingType.NONE -> QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)
            PartialMarkingType.PER_CORRECT_OPTION_NO_WRONG,
            PartialMarkingType.PROPORTIONAL -> {
                if (hasAnyWrong) {
                    QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)
                } else {
                    val ratio = selected.size.toDouble() / expected.size.toDouble()
                    val partial = roundScore(rule.positiveMarks * ratio)
                    QuestionOutcome.PARTIALLY_CORRECT to partial
                }
            }
        }
    }

    private fun evaluateNumericalQuestion(
        response: CandidateResponse,
        answer: CorrectAnswer?,
        rule: MarkingRule
    ): Pair<QuestionOutcome, Double> {
        if (answer == null) return QuestionOutcome.PENDING_MANUAL_GRADE to 0.0
        val raw = response.numericalInput?.trim() ?: return QuestionOutcome.UNATTEMPTED to 0.0
        if (raw.isEmpty()) return QuestionOutcome.UNATTEMPTED to 0.0
        val value = raw.toDoubleOrNull()
            ?: return QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)

        val minVal = answer.numericalMin
        val maxVal = answer.numericalMax
        if (minVal != null && maxVal != null) {
            val isMatch = value >= minVal - 1e-9 && value <= maxVal + 1e-9
            return if (isMatch) {
                QuestionOutcome.CORRECT to rule.positiveMarks
            } else {
                QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)
            }
        }

        val target = answer.numericalValue ?: return QuestionOutcome.PENDING_MANUAL_GRADE to 0.0
        val tolerance = max(abs(rule.numericalTolerance), abs(answer.numericalTolerance))
        return if (abs(value - target) <= tolerance + 1e-9) {
            QuestionOutcome.CORRECT to rule.positiveMarks
        } else {
            QuestionOutcome.INCORRECT to -abs(rule.negativeMarks)
        }
    }

    private fun evaluateManualOrTextQuestion(
        response: CandidateResponse,
        answer: CorrectAnswer?,
        rule: MarkingRule
    ): Pair<QuestionOutcome, Double> {
        val manual = response.manualAwardedMarks
        if (manual != null) {
            val clamped = manual.coerceIn(-abs(rule.negativeMarks), rule.positiveMarks)
            val outcome = when {
                clamped >= rule.positiveMarks - 1e-6 -> QuestionOutcome.CORRECT
                clamped > 0.0 -> QuestionOutcome.PARTIALLY_CORRECT
                else -> QuestionOutcome.INCORRECT
            }
            return outcome to clamped
        }
        // If ungraded manually, keep as pending manual grading rather than guessing
        return QuestionOutcome.PENDING_MANUAL_GRADE to 0.0
    }

    fun evaluateAttempt(attempt: ExamAttempt): AttemptScoringSummary {
        val orderedSnapshots = attempt.questionSnapshots.sortedBy { it.orderIndex }
        val questionResults = orderedSnapshots.map { snapshot ->
            evaluateQuestion(
                snapshot = snapshot,
                response = attempt.responses[snapshot.question.id],
                examProfile = attempt.examProfileSnapshot
            )
        }

        val sectionOrder = orderedSnapshots.map { it.sectionName }.distinct()
        val sectionResults = sectionOrder.map { secName ->
            val secItems = questionResults.filter { it.sectionName == secName }
            val attempted = secItems.count { it.outcome != QuestionOutcome.UNATTEMPTED }
            val correct = secItems.count { it.outcome == QuestionOutcome.CORRECT }
            val incorrect = secItems.count { it.outcome == QuestionOutcome.INCORRECT }
            val partial = secItems.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
            val unattempted = secItems.count { it.outcome == QuestionOutcome.UNATTEMPTED }
            val pending = secItems.count { it.outcome == QuestionOutcome.PENDING_MANUAL_GRADE }
            val gained = secItems.sumOf { it.marksAwarded }
            val deducted = secItems.sumOf { it.marksDeducted }
            val net = roundScore(gained - deducted)
            val maxM = roundScore(secItems.sumOf { it.maxPossibleMarks })
            val gradableAttempted = correct + incorrect + partial
            val accuracy = if (gradableAttempted > 0) roundScore((correct.toDouble() / gradableAttempted) * 100.0) else 0.0
            val secTime = secItems.sumOf { it.candidateResponse.timeSpentMs }
            SectionResult(
                sectionName = secName,
                totalQuestions = secItems.size,
                attempted = attempted,
                correct = correct,
                incorrect = incorrect,
                partiallyCorrect = partial,
                unattempted = unattempted,
                pendingManual = pending,
                marksObtained = net,
                maxMarks = maxM,
                accuracyPercent = accuracy,
                timeSpentMs = secTime
            )
        }

        val totalAttempted = questionResults.count { it.outcome != QuestionOutcome.UNATTEMPTED }
        val correctCount = questionResults.count { it.outcome == QuestionOutcome.CORRECT }
        val incorrectCount = questionResults.count { it.outcome == QuestionOutcome.INCORRECT }
        val partialCount = questionResults.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
        val unattemptedCount = questionResults.count { it.outcome == QuestionOutcome.UNATTEMPTED }
        val pendingCount = questionResults.count { it.outcome == QuestionOutcome.PENDING_MANUAL_GRADE }

        val marksGained = roundScore(questionResults.sumOf { it.marksAwarded })
        val marksDeducted = roundScore(questionResults.sumOf { it.marksDeducted })
        val marksObtained = roundScore(marksGained - marksDeducted)
        val maxMarks = roundScore(questionResults.sumOf { it.maxPossibleMarks })
        val percentage = if (maxMarks > 0.0) roundScore((marksObtained / maxMarks) * 100.0) else 0.0
        val gradableAttempted = correctCount + incorrectCount + partialCount
        val accuracy = if (gradableAttempted > 0) roundScore((correctCount.toDouble() / gradableAttempted) * 100.0) else 0.0
        val totalTime = questionResults.sumOf { it.candidateResponse.timeSpentMs }.takeIf { it > 0L }
            ?: attempt.accumulatedActiveMs

        return AttemptScoringSummary(
            totalQuestions = questionResults.size,
            attemptedCount = totalAttempted,
            correctCount = correctCount,
            incorrectCount = incorrectCount,
            partiallyCorrectCount = partialCount,
            unattemptedCount = unattemptedCount,
            pendingManualCount = pendingCount,
            marksObtained = marksObtained,
            marksGained = marksGained,
            marksDeducted = marksDeducted,
            maxMarks = maxMarks,
            percentage = percentage,
            accuracyPercent = accuracy,
            totalTimeSpentMs = totalTime,
            sectionResults = sectionResults,
            questionResults = questionResults
        )
    }

    private fun normalizeLabel(label: String): String = label.trim().uppercase()

    fun roundScore(value: Double): Double = round(value * 10000.0) / 10000.0
}
