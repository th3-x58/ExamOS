package com.examos.feature.analytics

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.examos.core.model.AnalyticsFilter
import com.examos.core.model.AnalyticsSnapshot
import com.examos.core.model.AttemptStatus
import com.examos.core.model.ExamAttempt
import com.examos.core.model.QuestionResult
import com.examos.core.model.TestMode
import com.examos.core.model.TopicPerformanceMetric
import com.examos.data.local.pdf.PdfExportHelper
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.ReportRepository
import com.examos.domain.analytics.AnalyticsEngine
import com.examos.domain.scoring.ScoringEngine
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.column.columnChart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.m3.style.m3ChartStyle
import com.patrykandpatrick.vico.compose.style.ProvideChartStyle
import com.patrykandpatrick.vico.core.entry.entryModelOf
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class AnalyticsUiState(
    val completedAttempts: List<ExamAttempt> = emptyList(),
    val filter: AnalyticsFilter = AnalyticsFilter(),
    val snapshot: AnalyticsSnapshot = AnalyticsEngine.compute(emptyList()),
    val statusMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val attemptRepository: ExamAttemptRepository,
    private val reportRepository: ReportRepository
) : ViewModel() {

    private val filterFlow = MutableStateFlow(AnalyticsFilter())
    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AnalyticsUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(AnalyticsUiState())
            else combine(attemptRepository.observeAttempts(pid), filterFlow, messageFlow) { attempts, filter, msg ->
                val completed = attempts.filter { it.status == AttemptStatus.COMPLETED || it.status == AttemptStatus.AUTO_SUBMITTED }
                val snapshot = AnalyticsEngine.compute(completed, filter)
                AnalyticsUiState(
                    completedAttempts = completed,
                    filter = filter,
                    snapshot = snapshot,
                    statusMessage = msg
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AnalyticsUiState())

    fun updateFilter(transform: (AnalyticsFilter) -> AnalyticsFilter) {
        filterFlow.value = transform(filterFlow.value)
    }

    fun exportOverallPerformancePdf(onReady: (File, String) -> Unit) {
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile()
            val completed = uiState.value.completedAttempts
            val rec = reportRepository.generatePerformanceReport(profile, completed, focusAttempt = null)
            onReady(File(rec.filePath), rec.title)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsDashboardScreen(
    onBack: () -> Unit,
    onOpenAttempt: (String) -> Unit,
    viewModel: AnalyticsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snap = state.snapshot

    var inspectTopic by remember { mutableStateOf<TopicPerformanceMetric?>(null) }
    var compareBaselineId by remember { mutableStateOf<String?>(null) }
    var compareTargetId by remember { mutableStateOf<String?>(null) }

    val availableExams = remember(state.completedAttempts) {
        state.completedAttempts.map { it.examProfileSnapshot.name }.distinct().sorted()
    }
    val availableYears = remember(state.completedAttempts) {
        state.completedAttempts.map { it.examProfileSnapshot.year }.distinct().sortedDescending()
    }
    val availableSubjects = remember(state.completedAttempts) {
        state.completedAttempts.flatMap { it.questionSnapshots.map { q -> q.question.subject } }.distinct().sorted()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Analytics Dashboard") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.completedAttempts.isNotEmpty()) {
                        IconButton(onClick = {
                            viewModel.exportOverallPerformancePdf { file, title ->
                                val intent = PdfExportHelper.createShareIntent(context, file, title)
                                context.startActivity(Intent.createChooser(intent, "Share Performance Report PDF"))
                            }
                        }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Export Performance PDF")
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Filters
            item {
                Text("Filters", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.filter.examName == null,
                        onClick = { viewModel.updateFilter { it.copy(examName = null) } },
                        label = { Text("All Exams") }
                    )
                    availableExams.forEach { ex ->
                        FilterChip(
                            selected = state.filter.examName == ex,
                            onClick = { viewModel.updateFilter { it.copy(examName = if (it.examName == ex) null else ex) } },
                            label = { Text(ex) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.filter.examYear == null,
                        onClick = { viewModel.updateFilter { it.copy(examYear = null) } },
                        label = { Text("All Years") }
                    )
                    availableYears.forEach { yr ->
                        FilterChip(
                            selected = state.filter.examYear == yr,
                            onClick = { viewModel.updateFilter { it.copy(examYear = if (it.examYear == yr) null else yr) } },
                            label = { Text("$yr") }
                        )
                    }
                    FilterChip(
                        selected = state.filter.subject == null,
                        onClick = { viewModel.updateFilter { it.copy(subject = null) } },
                        label = { Text("All Subjects") }
                    )
                    availableSubjects.forEach { subj ->
                        FilterChip(
                            selected = state.filter.subject == subj,
                            onClick = { viewModel.updateFilter { it.copy(subject = if (it.subject == subj) null else subj) } },
                            label = { Text(subj) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.filter.testMode == null,
                        onClick = { viewModel.updateFilter { it.copy(testMode = null) } },
                        label = { Text("All Attempt Types") }
                    )
                    TestMode.entries.forEach { tm ->
                        FilterChip(
                            selected = state.filter.testMode == tm,
                            onClick = { viewModel.updateFilter { it.copy(testMode = if (it.testMode == tm) null else tm) } },
                            label = { Text(tm.displayName) }
                        )
                    }
                }
            }

            if (!snap.hasSufficientOverallData) {
                item {
                    StatusPill(
                        text = "Insufficient data for deep statistical conclusions (${snap.totalQuestionsAttempted} attempted; need >= ${AnalyticsEngine.MIN_QUESTIONS_FOR_OVERALL_EVIDENCE}).",
                        containerColor = ExamOsColors.ReviewAmberBg,
                        contentColor = ExamOsColors.ReviewAmber
                    )
                }
            }

            // KPI Cards
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricSummaryCard("Tests Attempted", "${snap.totalTestsAttempted}", "${snap.totalQuestionsAttempted} Qs attempted", Modifier.weight(1f))
                        MetricSummaryCard("Avg Accuracy", "${snap.averageAccuracy}%", "Avg Score ${snap.averageScore}", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricSummaryCard("Best Score", "${snap.bestScore}", "Avg ${snap.averagePercentage}%", Modifier.weight(1f))
                        MetricSummaryCard("Test Time", TimeFormatters.formatDurationHuman(snap.totalTestTimeMs), "Neg Loss: -${snap.totalNegativeMarkingLoss} | Unatt: ${snap.unattemptedOpportunityCount}", Modifier.weight(1f))
                    }
                }
            }

            // Vico Score Progression Chart
            if (snap.trendPoints.size >= 2) {
                item {
                    Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Score Progression (%)", fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            val entries = snap.trendPoints.map { it.percentage.toFloat().coerceIn(0f, 100f) }.toTypedArray()
                            ProvideChartStyle(m3ChartStyle()) {
                                Chart(
                                    chart = lineChart(),
                                    model = entryModelOf(*entries),
                                    startAxis = rememberStartAxis(),
                                    bottomAxis = rememberBottomAxis(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Vico Subject Accuracy Chart
            if (snap.subjectMetrics.isNotEmpty()) {
                item {
                    Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Subject Accuracy (%)", fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            val entries = snap.subjectMetrics.map { it.accuracyPercent.toFloat() }.toTypedArray()
                            ProvideChartStyle(m3ChartStyle()) {
                                Chart(
                                    chart = columnChart(),
                                    model = entryModelOf(*entries),
                                    startAxis = rememberStartAxis(),
                                    bottomAxis = rememberBottomAxis(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            snap.subjectMetrics.forEach { sm ->
                                Text(
                                    "• ${sm.subject}: ${sm.accuracyPercent}% acc (${sm.correct}/${sm.attempted}) • Marks ${sm.marksObtained}/${sm.maxMarks}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Weak & Strong Topics (tap to inspect underlying questions)
            item {
                Text("Topic Performance (Tap to Inspect Questions)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            if (snap.weakTopics.isNotEmpty()) {
                items(snap.weakTopics, key = { "weak_${it.subject}_${it.topic}" }) { tp ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { inspectTopic = tp },
                        colors = CardDefaults.cardColors(containerColor = ExamOsColors.ErrorRedBg.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Weak: ${tp.subject} — ${tp.topic}", fontWeight = FontWeight.Bold, color = ExamOsColors.ErrorRed)
                            Text("${tp.accuracyPercent}% accuracy • ${tp.incorrect} incorrect of ${tp.attempted} attempted", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (snap.strongTopics.isNotEmpty()) {
                items(snap.strongTopics, key = { "strong_${it.subject}_${it.topic}" }) { tp ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { inspectTopic = tp },
                        colors = CardDefaults.cardColors(containerColor = ExamOsColors.VerifiedGreenBg.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Strong: ${tp.subject} — ${tp.topic}", fontWeight = FontWeight.Bold, color = ExamOsColors.VerifiedGreen)
                            Text("${tp.accuracyPercent}% accuracy • ${tp.correct}/${tp.attempted} correct", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (snap.insufficientEvidenceTopics.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Insufficient Evidence (< ${AnalyticsEngine.MIN_QUESTIONS_FOR_TOPIC_EVIDENCE} graded Qs)", fontWeight = FontWeight.Bold)
                            snap.insufficientEvidenceTopics.take(6).forEach { it ->
                                Text(
                                    "• ${it.subject}/${it.topic}: ${it.correct}/${it.attempted} (${it.totalQuestions} seen)",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.clickable { inspectTopic = it }
                                )
                            }
                        }
                    }
                }
            }

            // Attempt Comparison
            if (state.completedAttempts.size >= 2) {
                item {
                    Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Compare Two Attempts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Baseline Attempt:", style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.completedAttempts.forEach { att ->
                                    FilterChip(
                                        selected = compareBaselineId == att.id,
                                        onClick = { compareBaselineId = att.id },
                                        label = { Text(att.title.take(18)) }
                                    )
                                }
                            }
                            Text("Target Attempt:", style = MaterialTheme.typography.labelMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.completedAttempts.forEach { att ->
                                    FilterChip(
                                        selected = compareTargetId == att.id,
                                        onClick = { compareTargetId = att.id },
                                        label = { Text(att.title.take(18)) }
                                    )
                                }
                            }
                            val base = state.completedAttempts.firstOrNull { it.id == compareBaselineId }
                            val tgt = state.completedAttempts.firstOrNull { it.id == compareTargetId }
                            if (base != null && tgt != null) {
                                val cmp = AnalyticsEngine.compareAttempts(base, tgt)
                                Text(
                                    "Score Δ: ${cmp.scoreDelta}  |  Percentage Δ: ${cmp.percentageDelta}%  |  Accuracy Δ: ${cmp.accuracyDelta}%",
                                    fontWeight = FontWeight.Bold,
                                    color = if (cmp.percentageDelta >= 0) ExamOsColors.VerifiedGreen else ExamOsColors.ErrorRed
                                )
                                cmp.subjectDeltas.forEach { (s, d) ->
                                    Text("• $s accuracy change: ${if (d >= 0) "+$d" else "$d"}%", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            // Recent Attempts Drilldown
            items(state.completedAttempts.take(10), key = { "att_${it.id}" }) { att ->
                val sum = att.scoringSummary ?: ScoringEngine.evaluateAttempt(att)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAttempt(att.id) },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(att.title, fontWeight = FontWeight.SemiBold)
                            Text(TimeFormatters.formatDateTime(att.startedAtEpochMs), style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${sum.marksObtained}/${sum.maxMarks} (${sum.percentage}%)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    inspectTopic?.let { tp ->
        val matchingResults: List<Pair<String, QuestionResult>> = state.completedAttempts.flatMap { att ->
            val sum = att.scoringSummary ?: ScoringEngine.evaluateAttempt(att)
            sum.questionResults.filter {
                it.questionSnapshot.subject.equals(tp.subject, true) &&
                    it.questionSnapshot.topic.equals(tp.topic, true)
            }.map { att.title to it }
        }
        AlertDialog(
            onDismissRequest = { inspectTopic = null },
            title = { Text("${tp.subject} — ${tp.topic}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("${tp.accuracyPercent}% accuracy across ${tp.attempted} attempted question(s).", fontWeight = FontWeight.SemiBold)
                    matchingResults.forEach { (attTitle, qr) ->
                        Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("$attTitle • Q${qr.questionNumber} (${qr.outcome.label})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(qr.questionSnapshot.questionText, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectTopic = null }) { Text("Close") }
            }
        )
    }
}
