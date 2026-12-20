package com.examos.data.local.pdf

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import com.examos.core.common.TimeFormatters
import com.examos.core.model.AnalyticsSnapshot
import com.examos.core.model.ExamAttempt
import com.examos.core.model.UserProfile
import com.examos.domain.analytics.AnalyticsEngine
import com.examos.domain.scoring.ScoringEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PerformanceAnalysisPdfGenerator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 17f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        textSize = 10f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val sectionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E3A8A")
        textSize = 11.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bodyBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 9.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        textSize = 9.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 8.6f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    suspend fun generate(
        profile: UserProfile,
        allCompletedAttempts: List<ExamAttempt>,
        focusAttempt: ExamAttempt? = null
    ): File = withContext(Dispatchers.IO) {
        val snapshot = AnalyticsEngine.compute(allCompletedAttempts)

        val dry = PdfPagedCanvas(null, "EXAMINATION PERFORMANCE ANALYSIS REPORT")
        render(dry, profile, snapshot, allCompletedAttempts, focusAttempt)
        val totalPages = dry.pageIndex.coerceAtLeast(1)

        val doc = PdfDocument()
        val real = PdfPagedCanvas(doc, "EXAMINATION PERFORMANCE ANALYSIS REPORT", totalPages)
        render(real, profile, snapshot, allCompletedAttempts, focusAttempt)
        real.finishDocument()

        val outDir = PdfExportHelper.getReportsDir(context, profile.id)
        val suffix = focusAttempt?.id?.take(8) ?: "overall_${System.currentTimeMillis()}"
        val outFile = File(outDir, "PerformanceAnalysis_${suffix}.pdf")
        PdfExportHelper.writePdfDocument(doc, outFile)
    }

    private fun render(
        c: PdfPagedCanvas,
        profile: UserProfile,
        snapshot: AnalyticsSnapshot,
        attempts: List<ExamAttempt>,
        focusAttempt: ExamAttempt?
    ) {
        c.startFirstPage()

        c.drawWrappedText("EXAMINATION PERFORMANCE ANALYSIS REPORT", titlePaint)
        c.y += 4f
        c.drawWrappedText(
            "Candidate: ${profile.displayName}  |  Generated: ${TimeFormatters.formatDateTime(System.currentTimeMillis())}",
            subtitlePaint
        )
        c.y += 3f
        c.drawWrappedText(
            "Evidence Basis: Observed metrics are strictly computed from ${snapshot.totalTestsAttempted} completed attempt(s) and ${snapshot.totalQuestionsSeen} question(s). Topics with < ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} graded questions are explicitly marked as insufficient evidence.",
            mutedPaint
        )
        c.drawDivider(6f, 10f)

        // 1. Overall Performance
        c.drawWrappedText("1. OVERALL PERFORMANCE (OBSERVED FACTS)", sectionHeaderPaint)
        c.y += 4f
        if (focusAttempt != null) {
            val s = focusAttempt.scoringSummary ?: ScoringEngine.evaluateAttempt(focusAttempt)
            c.drawWrappedText("Focused Attempt: ${focusAttempt.title} (${focusAttempt.examProfileSnapshot.name})", bodyBoldPaint)
            c.y += 2f
            c.drawWrappedText(
                "Total Score: ${s.marksObtained}/${s.maxMarks} (${s.percentage}%)  |  Accuracy: ${s.accuracyPercent}%  |  Correct: ${s.correctCount}  |  Incorrect: ${s.incorrectCount}  |  Unattempted: ${s.unattemptedCount}",
                bodyPaint
            )
            c.y += 2f
            c.drawWrappedText(
                "Marks Gained: +${s.marksGained}  |  Marks Deducted: -${s.marksDeducted}  |  Time Spent: ${TimeFormatters.formatDurationHuman(s.totalTimeSpentMs)}",
                bodyPaint
            )
            c.y += 6f
        }
        c.drawWrappedText(
            "Cumulative Profile Summary: Tests Attempted: ${snapshot.totalTestsAttempted}  |  Questions Attempted: ${snapshot.totalQuestionsAttempted}/${snapshot.totalQuestionsSeen}  |  Avg Score: ${snapshot.averageScore}  |  Best Score: ${snapshot.bestScore}  |  Avg Accuracy: ${snapshot.averageAccuracy}%  |  Negative Marking Losses: -${snapshot.totalNegativeMarkingLoss}  |  Total Time: ${TimeFormatters.formatDurationHuman(snapshot.totalTestTimeMs)}",
            bodyPaint
        )
        c.drawDivider(6f, 10f)

        // 2. Subject Analysis + Bar Chart
        c.drawWrappedText("2. SUBJECT ANALYSIS", sectionHeaderPaint)
        c.y += 4f
        if (snapshot.subjectMetrics.isEmpty()) {
            c.drawWrappedText("No subject data recorded yet.", mutedPaint)
        } else {
            val strongest = snapshot.subjectMetrics.first()
            val weakest = snapshot.subjectMetrics.last()
            c.drawWrappedText(
                "Strongest Subject (observed): ${strongest.subject} (${strongest.accuracyPercent}%)  |  Weakest Subject: ${weakest.subject} (${weakest.accuracyPercent}%)",
                bodyBoldPaint
            )
            c.y += 4f
            for (sm in snapshot.subjectMetrics) {
                c.ensureSpace(16f)
                c.drawWrappedText(
                    "• ${sm.subject}: Marks ${sm.marksObtained}/${sm.maxMarks} | Accuracy ${sm.accuracyPercent}% | Attempt Rate ${sm.attemptRatePercent}% | Avg Time ${TimeFormatters.formatDurationHuman(sm.averageTimeMs)}",
                    bodyPaint
                )
                c.y += 2f
            }
            // Bar chart for subject accuracy
            drawSubjectAccuracyBarChart(c, snapshot)
        }
        c.drawDivider(6f, 10f)

        // 3. Topic Analysis
        c.drawWrappedText("3. TOPIC ANALYSIS & REVISION PRIORITIES", sectionHeaderPaint)
        c.y += 4f
        if (snapshot.weakTopics.isNotEmpty()) {
            c.drawWrappedText("Areas Needing Revision (< 60% accuracy with >= ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} graded questions):", bodyBoldPaint)
            c.y += 2f
            for (wt in snapshot.weakTopics) {
                c.ensureSpace(16f)
                c.drawWrappedText(
                    "• ${wt.subject} — ${wt.topic}: ${wt.accuracyPercent}% accuracy (${wt.incorrect} incorrect / ${wt.attempted} attempted; repeated mistakes: ${wt.repeatedMistakeCount})",
                    bodyPaint
                )
                c.y += 2f
            }
        } else {
            c.drawWrappedText("No topics currently fall below 60% accuracy with sufficient sample size.", mutedPaint)
        }
        c.y += 3f
        if (snapshot.insufficientEvidenceTopics.isNotEmpty()) {
            c.drawWrappedText("Topics with Insufficient Evidence (< ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} graded questions — avoid over-interpreting):", bodyBoldPaint)
            c.y += 2f
            for (it in snapshot.insufficientEvidenceTopics.take(12)) {
                c.ensureSpace(14f)
                c.drawWrappedText(
                    "• ${it.subject} — ${it.topic}: ${it.correct}/${it.attempted} correct (${it.totalQuestions} seen)",
                    mutedPaint
                )
                c.y += 1f
            }
        }
        c.drawDivider(6f, 10f)

        // 4. Question-Type & Difficulty Analysis
        c.drawWrappedText("4. QUESTION-TYPE & DIFFICULTY ANALYSIS", sectionHeaderPaint)
        c.y += 4f
        for (qt in snapshot.questionTypeMetrics) {
            c.ensureSpace(15f)
            c.drawWrappedText(
                "• ${qt.questionType.displayName}: ${qt.correct}/${qt.attempted} correct (${qt.accuracyPercent}% accuracy, ${qt.marksObtained} marks)",
                bodyPaint
            )
            c.y += 2f
        }
        c.y += 4f
        for (df in snapshot.difficultyMetrics) {
            c.ensureSpace(15f)
            c.drawWrappedText(
                "• Difficulty [${df.difficulty.label}]: ${df.correct}/${df.attempted} correct (${df.accuracyPercent}% accuracy, ${df.marksObtained} marks)",
                bodyPaint
            )
            c.y += 2f
        }
        c.drawDivider(6f, 10f)

        // 5. Time Management
        c.drawWrappedText("5. TIME MANAGEMENT (OBSERVED)", sectionHeaderPaint)
        c.y += 4f
        val tm = snapshot.timeMetrics
        c.drawWrappedText(
            "Average Time per Timed Question: ${TimeFormatters.formatDurationHuman(tm.averageTimePerQuestionMs)}",
            bodyPaint
        )
        c.y += 2f
        if (tm.sectionTimeMs.isNotEmpty()) {
            c.drawWrappedText(
                "Time by Section: " + tm.sectionTimeMs.entries.joinToString(" | ") { "${it.key}: ${TimeFormatters.formatDurationHuman(it.value)}" },
                bodyPaint
            )
            c.y += 2f
        }
        if (tm.fastestQuestions.isNotEmpty()) {
            c.drawWrappedText(
                "Fastest Questions: " + tm.fastestQuestions.take(3).joinToString(", ") { "Q${it.questionNumber} (${it.subject}, ${TimeFormatters.formatDurationHuman(it.timeSpentMs)})" },
                bodyPaint
            )
            c.y += 2f
        }
        if (tm.slowestQuestions.isNotEmpty()) {
            c.drawWrappedText(
                "Slowest Questions: " + tm.slowestQuestions.take(3).joinToString(", ") { "Q${it.questionNumber} (${it.subject}, ${TimeFormatters.formatDurationHuman(it.timeSpentMs)})" },
                bodyPaint
            )
            c.y += 2f
        }
        if (tm.disproportionatelySlowQuestions.isNotEmpty()) {
            c.drawWrappedText(
                "Disproportionately Slow (> 2x avg): " + tm.disproportionatelySlowQuestions.take(5).joinToString(", ") { "Q${it.questionNumber} (${TimeFormatters.formatDurationHuman(it.timeSpentMs)}, ${it.outcome.label})" },
                bodyPaint
            )
            c.y += 2f
        }
        c.drawDivider(6f, 10f)

        // 6. Historical Performance
        c.drawWrappedText("6. HISTORICAL PERFORMANCE & PROGRESSION", sectionHeaderPaint)
        c.y += 4f
        if (snapshot.trendPoints.isEmpty()) {
            c.drawWrappedText("No completed attempts available for historical comparison.", mutedPaint)
        } else {
            for (tp in snapshot.trendPoints.takeLast(10)) {
                c.ensureSpace(15f)
                c.drawWrappedText(
                    "• ${TimeFormatters.formatDateShort(tp.timestampEpochMs)} — ${tp.title} (${tp.examName}): ${tp.marksObtained}/${tp.maxMarks} (${tp.percentage}%, Acc ${tp.accuracyPercent}%)",
                    bodyPaint
                )
                c.y += 2f
            }
            if (attempts.size >= 2) {
                val sorted = attempts.sortedBy { it.startedAtEpochMs }
                val cmp = AnalyticsEngine.compareAttempts(sorted[sorted.size - 2], sorted.last())
                c.y += 3f
                c.drawWrappedText(
                    "Latest Comparison (${cmp.baselineAttempt.title} -> ${cmp.targetAttempt.title}): Score Δ ${cmp.scoreDelta}, Percentage Δ ${cmp.percentageDelta}%, Accuracy Δ ${cmp.accuracyDelta}%",
                    bodyBoldPaint
                )
            }
            if (snapshot.persistentWeakTopics.isNotEmpty()) {
                c.y += 3f
                c.drawWrappedText(
                    "Persistent Weak Areas (>= 2 attempts): " + snapshot.persistentWeakTopics.joinToString(", ") { "${it.subject}/${it.topic} (${it.accuracyPercent}%)" },
                    bodyPaint
                )
            }
            drawTrendLineChart(c, snapshot)
        }
    }

    private fun drawSubjectAccuracyBarChart(c: PdfPagedCanvas, snapshot: AnalyticsSnapshot) {
        val items = snapshot.subjectMetrics.take(6)
        if (items.isEmpty()) return
        val chartH = 22f + items.size * 18f
        c.drawCustom(chartH + 10f) { canvas, startX, startY ->
            val labelW = 130f
            val barMaxW = c.contentWidth - labelW - 50f
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8") }
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E2E8F0") }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 8.5f
            }
            canvas.drawText("Subject Accuracy Chart (%)", startX, startY + 10f, textPaint)
            var cy = startY + 18f
            for (item in items) {
                canvas.drawText(item.subject.take(20), startX, cy + 9f, textPaint)
                val barX = startX + labelW
                canvas.drawRoundRect(RectF(barX, cy, barX + barMaxW, cy + 11f), 3f, 3f, trackPaint)
                val fillW = (barMaxW * (item.accuracyPercent.toFloat() / 100f)).coerceIn(2f, barMaxW)
                canvas.drawRoundRect(RectF(barX, cy, barX + fillW, cy + 11f), 3f, 3f, barPaint)
                canvas.drawText("${item.accuracyPercent}%", barX + barMaxW + 6f, cy + 9f, textPaint)
                cy += 18f
            }
        }
    }

    private fun drawTrendLineChart(c: PdfPagedCanvas, snapshot: AnalyticsSnapshot) {
        val pts = snapshot.trendPoints.takeLast(8)
        if (pts.size < 2) return
        c.drawCustom(105f) { canvas, startX, startY ->
            val boxW = c.contentWidth
            val boxH = 78f
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#94A3B8")
                strokeWidth = 1f
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F766E")
                strokeWidth = 2f
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8") }
            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#334155")
                textSize = 8f
            }

            canvas.drawText("Score Percentage Progression (%)", startX, startY + 10f, lblPaint)
            val chartTop = startY + 16f
            val chartBottom = chartTop + boxH
            canvas.drawLine(startX, chartBottom, startX + boxW, chartBottom, axisPaint)
            canvas.drawLine(startX, chartTop, startX, chartBottom, axisPaint)

            val stepX = (boxW - 30f) / (pts.size - 1).coerceAtLeast(1)
            var prevX = 0f
            var prevY = 0f
            pts.forEachIndexed { idx, p ->
                val x = startX + 15f + idx * stepX
                val clampedPct = p.percentage.toFloat().coerceIn(0f, 100f)
                val y = chartBottom - (clampedPct / 100f) * boxH
                if (idx > 0) {
                    canvas.drawLine(prevX, prevY, x, y, linePaint)
                }
                canvas.drawCircle(x, y, 3.2f, dotPaint)
                canvas.drawText("${p.percentage.toInt()}%", x - 8f, (y - 6f).coerceAtLeast(chartTop + 8f), lblPaint)
                prevX = x
                prevY = y
            }
        }
    }
}
