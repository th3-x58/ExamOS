package com.examos.domain.analytics

import com.examos.core.model.AiAnalysisResult
import com.examos.core.model.AnalyticsFilter
import com.examos.core.model.AnalyticsSnapshot
import com.examos.core.model.AttemptComparison
import com.examos.core.model.AttemptStatus
import com.examos.core.model.AttemptTrendPoint
import com.examos.core.model.DifficultyLevel
import com.examos.core.model.DifficultyMetric
import com.examos.core.model.ExamAttempt
import com.examos.core.model.QuestionOutcome
import com.examos.core.model.QuestionResult
import com.examos.core.model.QuestionTimeEntry
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionTypeMetric
import com.examos.core.model.SubjectPerformanceMetric
import com.examos.core.model.TimeManagementMetrics
import com.examos.core.model.TopicPerformanceMetric
import com.examos.domain.scoring.ScoringEngine
import kotlin.math.round

object AnalyticsEngine {

    const val MIN_QUESTIONS_FOR_TOPIC_EVIDENCE = 3
    const val MIN_QUESTIONS_FOR_OVERALL_EVIDENCE = 5

    fun compute(
        attempts: List<ExamAttempt>,
        filter: AnalyticsFilter = AnalyticsFilter()
    ): AnalyticsSnapshot {
        val fromMs = filter.fromEpochMs
        val toMs = filter.toEpochMs
        val completed = attempts
            .filter { it.status == AttemptStatus.COMPLETED || it.status == AttemptStatus.AUTO_SUBMITTED }
            .filter { attempt ->
                (filter.examName == null || attempt.examProfileSnapshot.name.equals(filter.examName, ignoreCase = true)) &&
                    (filter.examYear == null || attempt.examProfileSnapshot.year == filter.examYear) &&
                    (filter.testMode == null || attempt.testMode == filter.testMode) &&
                    (fromMs == null || attempt.startedAtEpochMs >= fromMs) &&
                    (toMs == null || attempt.startedAtEpochMs <= toMs)
            }
            .sortedBy { it.startedAtEpochMs }

        val evaluatedSummaries = completed.map { it to (it.scoringSummary ?: ScoringEngine.evaluateAttempt(it)) }

        val filteredQuestions = mutableListOf<Pair<ExamAttempt, QuestionResult>>()
        for ((attempt, summary) in evaluatedSummaries) {
            for (qr in summary.questionResults) {
                val subjMatch = filter.subject == null || qr.questionSnapshot.subject.equals(filter.subject, ignoreCase = true)
                val topicMatch = filter.topic == null || qr.questionSnapshot.topic.equals(filter.topic, ignoreCase = true)
                if (subjMatch && topicMatch) {
                    filteredQuestions += attempt to qr
                }
            }
        }

        val totalTests = completed.size
        val totalSeen = filteredQuestions.size
        val totalAttempted = filteredQuestions.count { it.second.outcome != QuestionOutcome.UNATTEMPTED }
        val totalCorrect = filteredQuestions.count { it.second.outcome == QuestionOutcome.CORRECT }
        val totalIncorrect = filteredQuestions.count { it.second.outcome == QuestionOutcome.INCORRECT }
        val totalPartial = filteredQuestions.count { it.second.outcome == QuestionOutcome.PARTIALLY_CORRECT }
        val totalUnattempted = filteredQuestions.count { it.second.outcome == QuestionOutcome.UNATTEMPTED }
        val totalNegLoss = round2(filteredQuestions.sumOf { it.second.marksDeducted })
        val totalTestTimeMs = completed.sumOf { it.scoringSummary?.totalTimeSpentMs ?: it.accumulatedActiveMs }

        val scores = evaluatedSummaries.map { it.second.marksObtained }
        val percentages = evaluatedSummaries.map { it.second.percentage }
        val avgScore = if (scores.isNotEmpty()) round2(scores.average()) else 0.0
        val bestScore = scores.maxOrNull()?.let { round2(it) } ?: 0.0
        val avgPercentage = if (percentages.isNotEmpty()) round2(percentages.average()) else 0.0
        val gradable = totalCorrect + totalIncorrect + totalPartial
        val avgAccuracy = if (gradable > 0) round2((totalCorrect.toDouble() / gradable) * 100.0) else 0.0

        val subjectMetrics = filteredQuestions
            .groupBy { it.second.questionSnapshot.subject.ifBlank { "General" } }
            .map { (subj, entries) ->
                val qrs = entries.map { it.second }
                val att = qrs.count { it.outcome != QuestionOutcome.UNATTEMPTED }
                val cor = qrs.count { it.outcome == QuestionOutcome.CORRECT }
                val inc = qrs.count { it.outcome == QuestionOutcome.INCORRECT }
                val par = qrs.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
                val obtained = round2(qrs.sumOf { it.marksAwarded - it.marksDeducted })
                val maxM = round2(qrs.sumOf { it.maxPossibleMarks })
                val grad = cor + inc + par
                val acc = if (grad > 0) round2((cor.toDouble() / grad) * 100.0) else 0.0
                val rate = if (qrs.isNotEmpty()) round2((att.toDouble() / qrs.size) * 100.0) else 0.0
                val avgT = if (qrs.isNotEmpty()) qrs.sumOf { it.candidateResponse.timeSpentMs } / qrs.size else 0L
                SubjectPerformanceMetric(
                    subject = subj,
                    totalQuestions = qrs.size,
                    attempted = att,
                    correct = cor,
                    incorrect = inc,
                    marksObtained = obtained,
                    maxMarks = maxM,
                    accuracyPercent = acc,
                    attemptRatePercent = rate,
                    averageTimeMs = avgT
                )
            }
            .sortedByDescending { it.accuracyPercent }

        val topicMetrics = filteredQuestions
            .groupBy {
                val q = it.second.questionSnapshot
                q.subject.ifBlank { "General" } to q.topic.ifBlank { "General" }
            }
            .map { (key, entries) ->
                val qrs = entries.map { it.second }
                val att = qrs.count { it.outcome != QuestionOutcome.UNATTEMPTED }
                val cor = qrs.count { it.outcome == QuestionOutcome.CORRECT }
                val inc = qrs.count { it.outcome == QuestionOutcome.INCORRECT }
                val par = qrs.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
                val grad = cor + inc + par
                val acc = if (grad > 0) round2((cor.toDouble() / grad) * 100.0) else 0.0
                val repeatedMistakes = qrs.filter { it.outcome == QuestionOutcome.INCORRECT }
                    .groupBy { it.questionId }
                    .values
                    .count { it.size > 1 } + if (inc >= 2) inc - 1 else 0
                val sufficient = grad >= MIN_QUESTIONS_FOR_TOPIC_EVIDENCE
                TopicPerformanceMetric(
                    subject = key.first,
                    topic = key.second,
                    totalQuestions = qrs.size,
                    attempted = att,
                    correct = cor,
                    incorrect = inc,
                    repeatedMistakeCount = repeatedMistakes,
                    accuracyPercent = acc,
                    hasSufficientEvidence = sufficient,
                    questionIds = qrs.map { it.questionId }.distinct()
                )
            }

        val sufficientTopics = topicMetrics.filter { it.hasSufficientEvidence }
        val strongTopics = sufficientTopics.filter { it.accuracyPercent >= 70.0 }.sortedByDescending { it.accuracyPercent }
        val weakTopics = sufficientTopics.filter { it.accuracyPercent < 60.0 }.sortedBy { it.accuracyPercent }
        val insufficientTopics = topicMetrics.filter { !it.hasSufficientEvidence }

        // Persistent weak topics: weak across >= 2 separate attempts
        val persistentWeak = weakTopics.filter { topicMetric ->
            val attemptsWithMistake = filteredQuestions.filter { (_, qr) ->
                qr.questionSnapshot.subject.ifBlank { "General" } == topicMetric.subject &&
                    qr.questionSnapshot.topic.ifBlank { "General" } == topicMetric.topic &&
                    qr.outcome == QuestionOutcome.INCORRECT
            }.map { it.first.id }.distinct().size
            attemptsWithMistake >= 2
        }

        val qTypeMetrics = filteredQuestions
            .groupBy { it.second.questionSnapshot.questionType }
            .map { (type, entries) ->
                val qrs = entries.map { it.second }
                val att = qrs.count { it.outcome != QuestionOutcome.UNATTEMPTED }
                val cor = qrs.count { it.outcome == QuestionOutcome.CORRECT }
                val inc = qrs.count { it.outcome == QuestionOutcome.INCORRECT }
                val par = qrs.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
                val grad = cor + inc + par
                QuestionTypeMetric(
                    questionType = type,
                    totalQuestions = qrs.size,
                    attempted = att,
                    correct = cor,
                    incorrect = inc,
                    partiallyCorrect = par,
                    marksObtained = round2(qrs.sumOf { it.marksAwarded - it.marksDeducted }),
                    accuracyPercent = if (grad > 0) round2((cor.toDouble() / grad) * 100.0) else 0.0
                )
            }

        val diffMetrics = DifficultyLevel.entries.mapNotNull { level ->
            val qrs = filteredQuestions.filter { it.second.questionSnapshot.difficulty == level }.map { it.second }
            if (qrs.isEmpty()) return@mapNotNull null
            val att = qrs.count { it.outcome != QuestionOutcome.UNATTEMPTED }
            val cor = qrs.count { it.outcome == QuestionOutcome.CORRECT }
            val inc = qrs.count { it.outcome == QuestionOutcome.INCORRECT }
            val par = qrs.count { it.outcome == QuestionOutcome.PARTIALLY_CORRECT }
            val grad = cor + inc + par
            DifficultyMetric(
                difficulty = level,
                totalQuestions = qrs.size,
                attempted = att,
                correct = cor,
                incorrect = inc,
                marksObtained = round2(qrs.sumOf { it.marksAwarded - it.marksDeducted }),
                accuracyPercent = if (grad > 0) round2((cor.toDouble() / grad) * 100.0) else 0.0
            )
        }

        val timeEntries = filteredQuestions
            .filter { it.second.candidateResponse.timeSpentMs > 0L }
            .map { (attempt, qr) ->
                QuestionTimeEntry(
                    attemptId = attempt.id,
                    questionId = qr.questionId,
                    questionNumber = qr.questionNumber,
                    subject = qr.questionSnapshot.subject,
                    topic = qr.questionSnapshot.topic,
                    timeSpentMs = qr.candidateResponse.timeSpentMs,
                    outcome = qr.outcome
                )
            }
        val avgQTime = if (timeEntries.isNotEmpty()) timeEntries.sumOf { it.timeSpentMs } / timeEntries.size else 0L
        val slowThreshold = maxOf(avgQTime * 2L, 90_000L)
        val sectionTimeMap = mutableMapOf<String, Long>()
        for ((_, summary) in evaluatedSummaries) {
            for (sec in summary.sectionResults) {
                sectionTimeMap[sec.sectionName] = (sectionTimeMap[sec.sectionName] ?: 0L) + sec.timeSpentMs
            }
        }

        val timeMetrics = TimeManagementMetrics(
            totalTimeSpentMs = totalTestTimeMs,
            averageTimePerQuestionMs = avgQTime,
            fastestQuestions = timeEntries.sortedBy { it.timeSpentMs }.take(5),
            slowestQuestions = timeEntries.sortedByDescending { it.timeSpentMs }.take(5),
            disproportionatelySlowQuestions = timeEntries.filter { it.timeSpentMs > slowThreshold }
                .sortedByDescending { it.timeSpentMs }
                .take(10),
            sectionTimeMs = sectionTimeMap
        )

        val trends = evaluatedSummaries.map { (attempt, summary) ->
            AttemptTrendPoint(
                attemptId = attempt.id,
                title = attempt.title,
                examName = attempt.examProfileSnapshot.name,
                timestampEpochMs = attempt.startedAtEpochMs,
                percentage = summary.percentage,
                accuracyPercent = summary.accuracyPercent,
                marksObtained = summary.marksObtained,
                maxMarks = summary.maxMarks
            )
        }

        return AnalyticsSnapshot(
            totalTestsAttempted = totalTests,
            totalQuestionsAttempted = totalAttempted,
            totalQuestionsSeen = totalSeen,
            averageScore = avgScore,
            bestScore = bestScore,
            averagePercentage = avgPercentage,
            averageAccuracy = avgAccuracy,
            totalTestTimeMs = totalTestTimeMs,
            totalNegativeMarkingLoss = totalNegLoss,
            unattemptedOpportunityCount = totalUnattempted,
            hasSufficientOverallData = totalAttempted >= MIN_QUESTIONS_FOR_OVERALL_EVIDENCE,
            subjectMetrics = subjectMetrics,
            topicMetrics = topicMetrics,
            strongTopics = strongTopics,
            weakTopics = weakTopics,
            insufficientEvidenceTopics = insufficientTopics,
            questionTypeMetrics = qTypeMetrics,
            difficultyMetrics = diffMetrics,
            timeMetrics = timeMetrics,
            trendPoints = trends,
            persistentWeakTopics = persistentWeak
        )
    }

    fun compareAttempts(baseline: ExamAttempt, target: ExamAttempt): AttemptComparison {
        val baseSum = baseline.scoringSummary ?: ScoringEngine.evaluateAttempt(baseline)
        val tgtSum = target.scoringSummary ?: ScoringEngine.evaluateAttempt(target)

        val baseSubj = baseSum.questionResults.groupBy { it.questionSnapshot.subject }
            .mapValues { (_, list) ->
                val cor = list.count { it.outcome == QuestionOutcome.CORRECT }
                val grad = list.count { it.outcome != QuestionOutcome.UNATTEMPTED && it.outcome != QuestionOutcome.PENDING_MANUAL_GRADE }
                if (grad > 0) (cor.toDouble() / grad) * 100.0 else 0.0
            }
        val tgtSubj = tgtSum.questionResults.groupBy { it.questionSnapshot.subject }
            .mapValues { (_, list) ->
                val cor = list.count { it.outcome == QuestionOutcome.CORRECT }
                val grad = list.count { it.outcome != QuestionOutcome.UNATTEMPTED && it.outcome != QuestionOutcome.PENDING_MANUAL_GRADE }
                if (grad > 0) (cor.toDouble() / grad) * 100.0 else 0.0
            }
        val allSubjects = baseSubj.keys union tgtSubj.keys
        val deltas = allSubjects.associateWith { s ->
            round2((tgtSubj[s] ?: 0.0) - (baseSubj[s] ?: 0.0))
        }

        return AttemptComparison(
            baselineAttempt = AttemptTrendPoint(
                attemptId = baseline.id,
                title = baseline.title,
                examName = baseline.examProfileSnapshot.name,
                timestampEpochMs = baseline.startedAtEpochMs,
                percentage = baseSum.percentage,
                accuracyPercent = baseSum.accuracyPercent,
                marksObtained = baseSum.marksObtained,
                maxMarks = baseSum.maxMarks
            ),
            targetAttempt = AttemptTrendPoint(
                attemptId = target.id,
                title = target.title,
                examName = target.examProfileSnapshot.name,
                timestampEpochMs = target.startedAtEpochMs,
                percentage = tgtSum.percentage,
                accuracyPercent = tgtSum.accuracyPercent,
                marksObtained = tgtSum.marksObtained,
                maxMarks = tgtSum.maxMarks
            ),
            scoreDelta = round2(tgtSum.marksObtained - baseSum.marksObtained),
            percentageDelta = round2(tgtSum.percentage - baseSum.percentage),
            accuracyDelta = round2(tgtSum.accuracyPercent - baseSum.accuracyPercent),
            subjectDeltas = deltas
        )
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}

object OfflineDeterministicAdvisor {
    fun generate(
        snapshot: AnalyticsSnapshot,
        recentAttempts: List<ExamAttempt>,
        nowEpochMs: Long
    ): AiAnalysisResult {
        if (!snapshot.hasSufficientOverallData) {
            return AiAnalysisResult(
                providerName = "Offline Deterministic Analyzer",
                isOfflineFallback = true,
                generatedAtEpochMs = nowEpochMs,
                conceptualGaps = listOf("Insufficient attempt data (${snapshot.totalQuestionsAttempted} questions attempted; need at least ${AnalyticsEngine.MIN_QUESTIONS_FOR_OVERALL_EVIDENCE} for reliable diagnosis)."),
                repeatedTopicMistakes = emptyList(),
                revisionPriorities = listOf("Complete at least one verified practice test or mock test to unlock grounded topic priorities."),
                timeManagementAdvice = emptyList(),
                questionTypeWeaknesses = emptyList(),
                attemptComparisonNotes = emptyList(),
                suggestedPracticeDistribution = emptyMap(),
                actionableNextSteps = listOf("Build and complete a 10+ question test from your verified question banks."),
                groundingNote = "Generated strictly from observed local attempt counts without external AI."
            )
        }

        val gaps = snapshot.weakTopics.take(5).map {
            "${it.subject} -> ${it.topic}: ${it.accuracyPercent}% accuracy (${it.incorrect} incorrect out of ${it.attempted} attempted)."
        }.ifEmpty {
            listOf("No topic below 60% accuracy with >= ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} graded questions.")
        }

        val repeated = snapshot.persistentWeakTopics.map {
            "Repeated errors in ${it.subject} / ${it.topic} across multiple attempts (${it.incorrect} total incorrect)."
        }

        val priorities = (snapshot.weakTopics + snapshot.subjectMetrics
            .filter { it.accuracyPercent < 65.0 }
            .map {
                TopicPerformanceMetric(
                    subject = it.subject,
                    topic = "Overall ${it.subject}",
                    totalQuestions = it.totalQuestions,
                    attempted = it.attempted,
                    correct = it.correct,
                    incorrect = it.incorrect,
                    repeatedMistakeCount = 0,
                    accuracyPercent = it.accuracyPercent,
                    hasSufficientEvidence = true
                )
            })
            .distinctBy { "${it.subject}:${it.topic}" }
            .sortedBy { it.accuracyPercent }
            .take(5)
            .mapIndexed { idx, t -> "${idx + 1}. Revise ${t.subject} — ${t.topic} (${t.accuracyPercent}% observed accuracy)" }

        val timeAdvice = buildList {
            val avgSec = snapshot.timeMetrics.averageTimePerQuestionMs / 1000L
            if (avgSec > 0) {
                add("Observed average time per timed question is ${avgSec}s.")
            }
            if (snapshot.timeMetrics.disproportionatelySlowQuestions.isNotEmpty()) {
                val slowIncorrect = snapshot.timeMetrics.disproportionatelySlowQuestions.count { it.outcome == QuestionOutcome.INCORRECT }
                add("${snapshot.timeMetrics.disproportionatelySlowQuestions.size} questions took more than 2x your average time ($slowIncorrect resulted in incorrect responses).")
            }
            if (snapshot.totalNegativeMarkingLoss > 0.0) {
                add("Negative marking reduced your score by ${snapshot.totalNegativeMarkingLoss} marks across evaluated attempts.")
            }
        }

        val qTypeWeak = snapshot.questionTypeMetrics
            .filter { it.attempted >= 2 && it.accuracyPercent < 65.0 }
            .map { "${it.questionType.displayName}: ${it.accuracyPercent}% accuracy (${it.incorrect} incorrect of ${it.attempted} attempted)." }

        val compNotes = if (recentAttempts.size >= 2) {
            val sorted = recentAttempts.sortedBy { it.startedAtEpochMs }
            val comp = AnalyticsEngine.compareAttempts(sorted[sorted.size - 2], sorted.last())
            val dir = if (comp.percentageDelta >= 0) "improved by +${comp.percentageDelta}%" else "decreased by ${comp.percentageDelta}%"
            listOf("Latest attempt (${comp.targetAttempt.title}) $dir compared to ${comp.baselineAttempt.title}.")
        } else {
            emptyList()
        }

        // Practice distribution inversely weighted by subject accuracy
        val totalWeakWeight = snapshot.subjectMetrics.sumOf { (105.0 - it.accuracyPercent).coerceAtLeast(5.0) }
        val distribution = if (totalWeakWeight > 0.0) {
            snapshot.subjectMetrics.associate {
                val w = (105.0 - it.accuracyPercent).coerceAtLeast(5.0)
                it.subject to ((w / totalWeakWeight) * 100.0).toInt().coerceAtLeast(5)
            }
        } else emptyMap()

        val nextSteps = buildList {
            if (snapshot.weakTopics.isNotEmpty()) {
                add("Create a Topic-Wise practice set targeting ${snapshot.weakTopics.first().topic}.")
            }
            if (snapshot.totalNegativeMarkingLoss > 0.0) {
                add("Review all incorrect responses in your latest Assessment Report to separate reading errors from concept gaps.")
            }
            if (snapshot.insufficientEvidenceTopics.isNotEmpty()) {
                add("Attempt more questions in ${snapshot.insufficientEvidenceTopics.take(2).joinToString { it.topic }} to gather >= ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} samples.")
            }
        }

        return AiAnalysisResult(
            providerName = "Offline Deterministic Analyzer",
            isOfflineFallback = true,
            generatedAtEpochMs = nowEpochMs,
            conceptualGaps = gaps,
            repeatedTopicMistakes = repeated,
            revisionPriorities = priorities,
            timeManagementAdvice = timeAdvice,
            questionTypeWeaknesses = qTypeWeak,
            attemptComparisonNotes = compNotes,
            suggestedPracticeDistribution = distribution,
            actionableNextSteps = nextSteps,
            groundingNote = "100% deterministic local analysis grounded in ${snapshot.totalTestsAttempted} completed attempt(s) and ${snapshot.totalQuestionsAttempted} attempted questions."
        )
    }
}
