package com.examos.feature.assessment

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.TimeFormatters
import com.examos.core.design.ExamOsColors
import com.examos.core.design.MetricSummaryCard
import com.examos.core.design.StatusPill
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.ExamAttempt
import com.examos.core.model.QuestionOutcome
import com.examos.core.model.QuestionResult
import com.examos.data.local.pdf.PdfExportHelper
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.ReportRepository
import com.examos.domain.scoring.ScoringEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class AssessmentUiState(
    val attempt: ExamAttempt? = null,
    val isGeneratingPdf: Boolean = false,
    val lastGeneratedPdfPath: String? = null,
    val statusMessage: String? = null
)

@HiltViewModel
class AssessmentViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val attemptRepository: ExamAttemptRepository,
    private val reportRepository: ReportRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AssessmentUiState())
    val uiState: StateFlow<AssessmentUiState> = _uiState.asStateFlow()

    fun loadAttempt(attemptId: String) {
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile()
            val attempt = attemptRepository.getAttempt(attemptId, profile.id)
            _uiState.value = _uiState.value.copy(attempt = attempt)
        }
    }

    fun saveManualGrade(questionId: String, awardedMarks: Double, feedback: String?) {
        val current = _uiState.value.attempt ?: return
        viewModelScope.launch {
            val prevResp = current.responses[questionId] ?: CandidateResponse(questionId = questionId)
            val updatedMap = current.responses.toMutableMap().apply {
                put(questionId, prevResp.copy(manualAwardedMarks = awardedMarks, manualFeedback = feedback))
            }
            val rescored = attemptRepository.updateManualGrades(current, updatedMap)
            _uiState.value = _uiState.value.copy(
                attempt = rescored,
                statusMessage = "Updated manual grade and recalculated deterministic score."
            )
        }
    }

    fun generateAssessmentPdf(onReadyToShare: (File, String) -> Unit) {
        val current = _uiState.value.attempt ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isGeneratingPdf = true, statusMessage = null)
            try {
                val profile = profileRepository.getActiveProfile()
                val rec = reportRepository.generateAssessmentReport(profile, current)
                val file = File(rec.filePath)
                _uiState.value = _uiState.value.copy(
                    isGeneratingPdf = false,
                    lastGeneratedPdfPath = rec.filePath,
                    statusMessage = "Generated Assessment PDF (${file.name})"
                )
                onReadyToShare(file, rec.title)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isGeneratingPdf = false,
                    statusMessage = "PDF generation failed: ${e.message}"
                )
            }
        }
    }

    fun generatePerformancePdf(onReadyToShare: (File, String) -> Unit) {
        val current = _uiState.value.attempt ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isGeneratingPdf = true, statusMessage = null)
            try {
                val profile = profileRepository.getActiveProfile()
                val allCompleted = attemptRepository.observeAttempts(profile.id).first()
                    .filter { it.status == AttemptStatus.COMPLETED || it.status == AttemptStatus.AUTO_SUBMITTED }
                val rec = reportRepository.generatePerformanceReport(profile, allCompleted, focusAttempt = current)
                val file = File(rec.filePath)
                _uiState.value = _uiState.value.copy(
                    isGeneratingPdf = false,
                    lastGeneratedPdfPath = rec.filePath,
                    statusMessage = "Generated Performance Analysis PDF (${file.name})"
                )
                onReadyToShare(file, rec.title)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isGeneratingPdf = false,
                    statusMessage = "PDF generation failed: ${e.message}"
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessmentScreen(
    attemptId: String,
    onBack: () -> Unit,
    viewModel: AssessmentViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var manualGradeTarget by remember { mutableStateOf<QuestionResult?>(null) }

    LaunchedEffect(attemptId) {
        viewModel.loadAttempt(attemptId)
    }

    val attempt = state.attempt
    val summary = remember(attempt) { attempt?.let { it.scoringSummary ?: ScoringEngine.evaluateAttempt(it) } }

    fun sharePdf(file: File, title: String) {
        val intent = PdfExportHelper.createShareIntent(context, file, title)
        context.startActivity(Intent.createChooser(intent, "Share or Open PDF Report"))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(attempt?.title ?: "Assessment Report") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (attempt == null || summary == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Loading assessment...")
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricSummaryCard(
                        title = "Score",
                        value = "${summary.marksObtained} / ${summary.maxMarks}",
                        subtitle = "${summary.percentage}% overall",
                        modifier = Modifier.weight(1f)
                    )
                    MetricSummaryCard(
                        title = "Accuracy",
                        value = "${summary.accuracyPercent}%",
                        subtitle = "${summary.correctCount}✓ • ${summary.incorrectCount}✗ • ${summary.unattemptedCount}–",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${attempt.examProfileSnapshot.name} (${attempt.examProfileSnapshot.year}, ${attempt.examProfileSnapshot.stage})",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Gained: +${summary.marksGained}  |  Deducted: -${summary.marksDeducted}  |  Time: ${TimeFormatters.formatDurationHuman(summary.totalTimeSpentMs)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (state.isGeneratingPdf) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        state.statusMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.generateAssessmentPdf(::sharePdf) },
                                enabled = !state.isGeneratingPdf,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Assessment PDF")
                            }
                            OutlinedButton(
                                onClick = { viewModel.generatePerformancePdf(::sharePdf) },
                                enabled = !state.isGeneratingPdf,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Performance PDF")
                            }
                        }
                    }
                }
            }

            item {
                Text("Section-Wise Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            items(summary.sectionResults, key = { it.sectionName }) { sec ->
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sec.sectionName, fontWeight = FontWeight.Bold)
                            Text(
                                "Correct ${sec.correct} | Incorrect ${sec.incorrect} | Unattempted ${sec.unattempted}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${sec.marksObtained}/${sec.maxMarks}", fontWeight = FontWeight.Bold)
                            Text("${sec.accuracyPercent}% acc", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            item {
                Text("Question-Wise Evaluation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            items(summary.questionResults, key = { it.questionId }) { qr ->
                val q = qr.questionSnapshot
                val resp = qr.candidateResponse
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Q${qr.questionNumber} • ${qr.sectionName}", fontWeight = FontWeight.Bold)
                            val (bg, fg) = when (qr.outcome) {
                                QuestionOutcome.CORRECT -> ExamOsColors.VerifiedGreenBg to ExamOsColors.VerifiedGreen
                                QuestionOutcome.INCORRECT -> ExamOsColors.ErrorRedBg to ExamOsColors.ErrorRed
                                QuestionOutcome.PARTIALLY_CORRECT -> ExamOsColors.ReviewAmberBg to ExamOsColors.ReviewAmber
                                QuestionOutcome.UNATTEMPTED -> ExamOsColors.CandidateGreyBg to ExamOsColors.CandidateGrey
                                QuestionOutcome.PENDING_MANUAL_GRADE -> ExamOsColors.IndigoContainer to ExamOsColors.IndigoPrimary
                            }
                            StatusPill("${qr.outcome.label} (${if (qr.marksAwarded > 0) "+${qr.marksAwarded}" else if (qr.marksDeducted > 0) "-${qr.marksDeducted}" else "0"})", bg, fg)
                        }

                        Text(q.questionText, style = MaterialTheme.typography.bodyMedium)
                        q.options.forEach { opt ->
                            Text("${opt.label}. ${opt.text}", style = MaterialTheme.typography.bodySmall)
                        }

                        val candText = when {
                            !resp.hasAnswer -> "Unattempted"
                            resp.selectedOptionLabels.isNotEmpty() -> resp.selectedOptionLabels.joinToString()
                            !resp.numericalInput.isNullOrBlank() -> resp.numericalInput!!
                            else -> resp.textInput.orEmpty()
                        }
                        val corrText = q.correctAnswer?.let {
                            when {
                                it.selectedLabels.isNotEmpty() -> it.selectedLabels.joinToString()
                                it.numericalMin != null && it.numericalMax != null -> "${it.numericalMin}..${it.numericalMax}"
                                it.numericalValue != null -> "${it.numericalValue} (±${it.numericalTolerance})"
                                !it.textAnswer.isNullOrBlank() -> it.textAnswer!!
                                else -> "Not provided"
                            }
                        } ?: "Not provided"

                        // Candidate answer GREY
                        StatusPill(
                            text = "Candidate's answer: $candText",
                            containerColor = ExamOsColors.CandidateGreyBg,
                            contentColor = ExamOsColors.CandidateGrey
                        )
                        // Correct answer GREEN
                        StatusPill(
                            text = "Correct answer: $corrText",
                            containerColor = ExamOsColors.VerifiedGreenBg,
                            contentColor = ExamOsColors.VerifiedGreen
                        )

                        if (!q.explanation.isNullOrBlank()) {
                            Text("Explanation: ${q.explanation}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            text = "Time: ${TimeFormatters.formatDurationHuman(resp.timeSpentMs)} • Source: ${q.sourceDocument ?: "Manual"} (p.${q.sourcePageNumber ?: "?"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!q.questionType.isAutoGradable) {
                            OutlinedButton(onClick = { manualGradeTarget = qr }) {
                                Text(if (qr.outcome == QuestionOutcome.PENDING_MANUAL_GRADE) "Grade Descriptive Answer" else "Update Manual Grade")
                            }
                        }
                    }
                }
            }
        }
    }

    manualGradeTarget?.let { target ->
        var marksStr by remember { mutableStateOf((target.candidateResponse.manualAwardedMarks ?: 0.0).toString()) }
        var feedback by remember { mutableStateOf(target.candidateResponse.manualFeedback.orEmpty()) }
        AlertDialog(
            onDismissRequest = { manualGradeTarget = null },
            title = { Text("Manual Grading — Q${target.questionNumber} (Max ${target.maxPossibleMarks})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Candidate Response: ${target.candidateResponse.textInput ?: "Unattempted"}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = marksStr,
                        onValueChange = { marksStr = it },
                        label = { Text("Awarded Marks (0..${target.maxPossibleMarks})") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = feedback,
                        onValueChange = { feedback = it },
                        label = { Text("Feedback (optional)") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = marksStr.toDoubleOrNull() ?: 0.0
                    viewModel.saveManualGrade(target.questionId, m, feedback.takeIf { it.isNotBlank() })
                    manualGradeTarget = null
                }) { Text("Save Grade") }
            },
            dismissButton = {
                TextButton(onClick = { manualGradeTarget = null }) { Text("Cancel") }
            }
        )
    }
}
