package com.examos.data.local.pdf

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import com.examos.core.common.TimeFormatters
import com.examos.core.model.ExamAttempt
import com.examos.core.model.PaletteState
import com.examos.core.model.QuestionOutcome
import com.examos.core.model.QuestionResult
import com.examos.core.model.UserProfile
import com.examos.domain.scoring.ScoringEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AssessmentPdfGenerator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 17f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        textSize = 10.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val sectionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E3A8A")
        textSize = 12f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bodyBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 10f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        textSize = 9.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 8.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    suspend fun generate(
        profile: UserProfile,
        attempt: ExamAttempt
    ): File = withContext(Dispatchers.IO) {
        val summary = attempt.scoringSummary ?: ScoringEngine.evaluateAttempt(attempt)

        // Pass 1: dry-run to calculate exact total pages
        val dryCanvas = PdfPagedCanvas(
            document = null,
            headerTitle = "EXAMINATION ASSESSMENT REPORT — ${attempt.examProfileSnapshot.shortName}"
        )
        renderContent(dryCanvas, profile, attempt, summary)
        val totalPages = dryCanvas.pageIndex.coerceAtLeast(1)

        // Pass 2: actual PDF drawing with exact "Page X of Y"
        val doc = PdfDocument()
        val realCanvas = PdfPagedCanvas(
            document = doc,
            headerTitle = "EXAMINATION ASSESSMENT REPORT — ${attempt.examProfileSnapshot.shortName}",
            totalPagesKnown = totalPages
        )
        renderContent(realCanvas, profile, attempt, summary)
        realCanvas.finishDocument()

        val outDir = PdfExportHelper.getReportsDir(context, profile.id)
        val safeTitle = attempt.examProfileSnapshot.shortName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(outDir, "Assessment_${safeTitle}_${attempt.id.take(8)}.pdf")
        PdfExportHelper.writePdfDocument(doc, outFile)
    }

    private fun renderContent(
        c: PdfPagedCanvas,
        profile: UserProfile,
        attempt: ExamAttempt,
        summary: com.examos.core.model.AttemptScoringSummary
    ) {
        c.startFirstPage()

        // Report Title
        c.drawWrappedText("EXAMINATION ASSESSMENT REPORT", titlePaint)
        c.y += 4f
        c.drawWrappedText(
            "${attempt.title} • ${attempt.examProfileSnapshot.name} (${attempt.examProfileSnapshot.year}, ${attempt.examProfileSnapshot.stage})",
            subtitlePaint
        )
        c.drawDivider(6f, 8f)

        // 1-12 Summary Metadata Grid
        val metaTop = c.y
        c.drawWrappedText("Candidate Profile: ${profile.displayName}", bodyBoldPaint)
        c.y += 2f
        c.drawWrappedText(
            "Examination: ${attempt.examProfileSnapshot.name} | Year: ${attempt.examProfileSnapshot.year} | Stage: ${attempt.examProfileSnapshot.stage} (${attempt.examProfileSnapshot.paper})",
            bodyPaint
        )
        c.y += 2f
        c.drawWrappedText(
            "Attempt Date: ${TimeFormatters.formatDateTime(attempt.startedAtEpochMs)} | Duration Allowed: ${TimeFormatters.formatDurationHuman(attempt.totalDurationMs)} | Time Taken: ${TimeFormatters.formatDurationHuman(summary.totalTimeSpentMs)}",
            bodyPaint
        )
        c.y += 8f

        c.drawWrappedText("SCORE SUMMARY", sectionHeaderPaint)
        c.y += 4f
        c.drawWrappedText(
            "Marks Obtained: ${summary.marksObtained} / ${summary.maxMarks}   |   Percentage: ${summary.percentage}%   |   Accuracy: ${summary.accuracyPercent}%",
            bodyBoldPaint
        )
        c.y += 3f
        c.drawWrappedText(
            "Correct: ${summary.correctCount}   |   Incorrect: ${summary.incorrectCount}   |   Partially Correct: ${summary.partiallyCorrectCount}   |   Unattempted: ${summary.unattemptedCount}   |   Pending Manual: ${summary.pendingManualCount}",
            bodyPaint
        )
        c.y += 2f
        c.drawWrappedText(
            "Marks Gained: +${summary.marksGained}   |   Marks Deducted: -${summary.marksDeducted}",
            bodyPaint
        )
        val _ignoredTop = metaTop
        c.drawDivider(8f, 10f)

        // 13. Section-wise performance table
        c.drawWrappedText("SECTION-WISE PERFORMANCE", sectionHeaderPaint)
        c.y += 4f
        for (sec in summary.sectionResults) {
            c.ensureSpace(28f)
            c.drawWrappedText(
                "${sec.sectionName}: ${sec.marksObtained}/${sec.maxMarks} marks | Attempted ${sec.attempted}/${sec.totalQuestions} | Correct ${sec.correct} | Incorrect ${sec.incorrect} | Unattempted ${sec.unattempted} | Accuracy ${sec.accuracyPercent}% | Time ${TimeFormatters.formatDurationHuman(sec.timeSpentMs)}",
                bodyPaint
            )
            c.y += 3f
        }

        c.drawDivider(6f, 10f)

        // Color legend
        c.ensureSpace(24f)
        c.drawWrappedText("QUESTION-WISE EVALUATION", sectionHeaderPaint)
        c.y += 4f
        val legendY = c.y
        c.drawPill("Candidate's Answer", c.margin, legendY, Color.parseColor("#E5E7EB"), Color.parseColor("#374151"), Color.parseColor("#9CA3AF"), 8f)
        c.drawPill("Correct Answer", c.margin + 102f, legendY, Color.parseColor("#DCFCE7"), Color.parseColor("#15803D"), Color.parseColor("#22C55E"), 8f)
        c.drawPill("Incorrect Selection", c.margin + 190f, legendY, Color.parseColor("#FEE2E2"), Color.parseColor("#B91C1C"), Color.parseColor("#EF4444"), 8f)
        c.y += 24f

        // 14. Question-wise evaluation
        for (qr in summary.questionResults) {
            renderQuestionBlock(c, qr)
        }
    }

    private fun renderQuestionBlock(c: PdfPagedCanvas, qr: QuestionResult) {
        val q = qr.questionSnapshot
        val resp = qr.candidateResponse

        c.ensureSpace(72f)
        c.drawWrappedText("Question ${qr.questionNumber} [${qr.sectionName} • ${q.questionType.shortCode} • ${q.subject}]", bodyBoldPaint)
        c.y += 3f

        if (!q.casePassageText.isNullOrBlank()) {
            c.drawWrappedText("Passage: ${q.casePassageText}", mutedPaint)
            c.y += 3f
        }

        c.drawWrappedText(q.questionText, bodyPaint)
        c.y += 4f

        if (!q.tableMarkdown.isNullOrBlank()) {
            c.drawWrappedText(q.tableMarkdown!!, mutedPaint)
            c.y += 3f
        }

        for (img in q.imagePaths) {
            c.drawBitmapIfExists(img, maxDisplayWidth = 240f, maxDisplayHeight = 120f)
        }

        val candidateLabels = resp.selectedOptionLabels.map { it.trim().uppercase() }.toSet()
        val correctLabels = q.correctAnswer?.selectedLabels?.map { it.trim().uppercase() }?.toSet().orEmpty()

        // Options list
        for (opt in q.options) {
            c.ensureSpace(16f)
            val norm = opt.label.trim().uppercase()
            val isCandidate = norm in candidateLabels
            val isCorrect = norm in correctLabels
            val marker = buildString {
                if (isCandidate && isCorrect) append(" [Candidate + Correct]")
                else if (isCandidate) append(" [Candidate]")
                else if (isCorrect) append(" [Correct]")
            }
            c.drawWrappedText("${opt.label}. ${opt.text}$marker", bodyPaint, x = c.margin + 10f, maxWidth = c.contentWidth - 10f)
            c.y += 2f
        }

        // Visual rules: Candidate Answer (GREY), Correct Answer (GREEN), Incorrect distinguishable
        c.ensureSpace(44f)
        c.y += 3f
        val candidateAnswerText = when {
            !resp.hasAnswer -> "Unattempted"
            resp.selectedOptionLabels.isNotEmpty() -> resp.selectedOptionLabels.joinToString(", ") { lbl ->
                val optText = q.options.firstOrNull { it.label.equals(lbl, true) }?.text
                if (optText != null) "$lbl. $optText" else lbl
            }
            !resp.numericalInput.isNullOrBlank() -> resp.numericalInput!!
            !resp.textInput.isNullOrBlank() -> resp.textInput!!
            else -> "Unattempted"
        }

        val correctAnswerText = q.correctAnswer?.let { ans ->
            when {
                ans.selectedLabels.isNotEmpty() -> ans.selectedLabels.joinToString(", ") { lbl ->
                    val optText = q.options.firstOrNull { it.label.equals(lbl, true) }?.text
                    if (optText != null) "$lbl. $optText" else lbl
                }
                ans.numericalMin != null && ans.numericalMax != null -> "${ans.numericalMin} to ${ans.numericalMax}"
                ans.numericalValue != null -> "${ans.numericalValue} (±${ans.numericalTolerance})"
                !ans.textAnswer.isNullOrBlank() -> ans.textAnswer!!
                else -> "Not provided in source"
            }
        } ?: "Not provided in source"

        // Candidate answer GREY pill
        val pillY1 = c.y
        val candPillText = "Candidate's answer: $candidateAnswerText"
        val h1 = c.drawPill(
            text = candPillText.take(88),
            x = c.margin,
            topY = pillY1,
            bgColor = Color.parseColor("#E5E7EB"), // GREY
            textColor = Color.parseColor("#374151"),
            borderColor = Color.parseColor("#9CA3AF"),
            textSizeSp = 8.5f
        )
        c.y += h1 + 3f

        // Correct answer GREEN pill
        c.ensureSpace(22f)
        val pillY2 = c.y
        val h2 = c.drawPill(
            text = "Correct answer: $correctAnswerText".take(88),
            x = c.margin,
            topY = pillY2,
            bgColor = Color.parseColor("#DCFCE7"), // GREEN
            textColor = Color.parseColor("#15803D"),
            borderColor = Color.parseColor("#22C55E"),
            textSizeSp = 8.5f
        )
        c.y += h2 + 4f

        // Result status pill & marks
        c.ensureSpace(22f)
        val (resBg, resFg, resBorder) = when (qr.outcome) {
            QuestionOutcome.CORRECT -> Triple(Color.parseColor("#DCFCE7"), Color.parseColor("#15803D"), Color.parseColor("#22C55E"))
            QuestionOutcome.INCORRECT -> Triple(Color.parseColor("#FEE2E2"), Color.parseColor("#B91C1C"), Color.parseColor("#EF4444"))
            QuestionOutcome.PARTIALLY_CORRECT -> Triple(Color.parseColor("#FEF3C7"), Color.parseColor("#B45309"), Color.parseColor("#F59E0B"))
            QuestionOutcome.UNATTEMPTED -> Triple(Color.parseColor("#F1F5F9"), Color.parseColor("#475569"), Color.parseColor("#CBD5E1"))
            QuestionOutcome.PENDING_MANUAL_GRADE -> Triple(Color.parseColor("#DBEAFE"), Color.parseColor("#1D4ED8"), Color.parseColor("#60A5FA"))
        }
        val marksStr = when {
            qr.marksAwarded > 0 -> "+${qr.marksAwarded}"
            qr.marksDeducted > 0 -> "-${qr.marksDeducted}"
            else -> "0.0"
        }
        val h3 = c.drawPill(
            text = "Result: ${qr.outcome.label}  |  Marks: $marksStr (Awarded: ${qr.marksAwarded}, Deducted: ${qr.marksDeducted})",
            x = c.margin,
            topY = c.y,
            bgColor = resBg,
            textColor = resFg,
            borderColor = resBorder,
            textSizeSp = 8.5f
        )
        c.y += h3 + 4f

        val reviewStr = when (resp.paletteState) {
            PaletteState.MARKED_FOR_REVIEW -> "Marked for Review"
            PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW -> "Answered & Marked for Review"
            PaletteState.ANSWERED -> "Answered"
            PaletteState.VISITED_UNANSWERED -> "Visited Unanswered"
            PaletteState.NOT_VISITED -> "Not Visited"
        }
        val srcDoc = q.sourceDocument ?: "Manual / Local Bank"
        val srcPage = q.sourcePageNumber?.let { "p.$it" } ?: "N/A"
        c.drawWrappedText(
            "Time Spent: ${TimeFormatters.formatDurationHuman(resp.timeSpentMs)}  |  Review Status: $reviewStr  |  Source: $srcDoc ($srcPage)",
            mutedPaint
        )
        c.y += 2f

        if (!q.explanation.isNullOrBlank()) {
            c.drawWrappedText("Explanation: ${q.explanation}", bodyPaint)
            c.y += 2f
        }

        c.drawDivider(4f, 8f)
    }
}
