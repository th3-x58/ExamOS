package com.examos.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.TimeFormatters
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.model.AttemptStatus
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamProfile
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.UserProfile
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.QuestionBankRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class DashboardUiState(
    val activeProfile: UserProfile? = null,
    val targetExam: ExamProfile? = null,
    val bankCount: Int = 0,
    val totalQuestions: Int = 0,
    val verifiedQuestions: Int = 0,
    val activeAttempt: ExamAttempt? = null,
    val activeRemainingMs: Long = 0L,
    val completedAttemptCount: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    profileRepository: ProfileRepository,
    examProfileRepository: ExamProfileRepository,
    bankRepository: QuestionBankRepository,
    private val attemptRepository: ExamAttemptRepository
) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(DashboardUiState())
            } else {
                val baseFlow = combine(
                    profileRepository.profilesFlow,
                    examProfileRepository.observeTargetExamId(profileId),
                    examProfileRepository.observeExamProfiles(profileId)
                ) { profiles, targetId, exams ->
                    val p = profiles.firstOrNull { it.id == profileId }
                    val target = exams.firstOrNull { it.id == targetId } ?: exams.firstOrNull()
                    p to target
                }
                combine(
                    baseFlow,
                    bankRepository.observeBanks(profileId),
                    bankRepository.observeAllQuestions(profileId),
                    attemptRepository.observeAttempts(profileId)
                ) { (profile, targetExam), banks, questions, attempts ->
                    val active = attempts.firstOrNull { it.status == AttemptStatus.IN_PROGRESS }
                    val rem = active?.let { attemptRepository.computeReconciledTiming(it).second } ?: 0L
                    val completedCount = attempts.count {
                        it.status == AttemptStatus.COMPLETED || it.status == AttemptStatus.AUTO_SUBMITTED
                    }
                    DashboardUiState(
                        activeProfile = profile,
                        targetExam = targetExam,
                        bankCount = banks.size,
                        totalQuestions = questions.size,
                        verifiedQuestions = questions.count { it.validationStatus == QuestionValidationStatus.VERIFIED },
                        activeAttempt = active,
                        activeRemainingMs = rem,
                        completedAttemptCount = completedCount
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardUiState())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onSwitchProfile: () -> Unit,
    onChangeTargetExam: () -> Unit,
    onOpenUploadQuestionBank: () -> Unit,
    onOpenBuildTest: () -> Unit,
    onOpenExamPattern: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenReportsHistory: () -> Unit,
    onOpenSettingsAndAi: () -> Unit,
    onResumeExam: (String) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ExamOS", fontWeight = FontWeight.Bold)
                        Text(
                            text = state.activeProfile?.displayName ?: "Candidate",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    OutlinedButton(onClick = onSwitchProfile) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Profile")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Active Exam Recovery Card (only when an attempt is in progress)
            state.activeAttempt?.let { active ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ExamOsColors.ReviewAmberBg),
                        border = BorderStroke(1.5.dp, ExamOsColors.ReviewAmber)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            StatusPill(
                                text = "Examination In Progress (Saved)",
                                containerColor = ExamOsColors.ReviewAmber,
                                contentColor = Color.White
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(active.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Remaining: ${TimeFormatters.formatCountdown(state.activeRemainingMs)} • ${active.questionSnapshots.size} Qs",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = { onResumeExam(active.id) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume Examination")
                            }
                        }
                    }
                }
            }

            // Clean Target Exam Header Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onChangeTargetExam),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Target Examination", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = state.targetExam?.name ?: "Choose Target Exam",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            state.targetExam?.let { ex ->
                                Text(
                                    text = "${ex.totalQuestions} Qs • ${ex.durationMinutes} min • +${ex.defaultPositiveMarks}/-${ex.defaultNegativeMarks}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(onClick = onChangeTargetExam) {
                            Text("Switch")
                        }
                    }
                }
            }

            // ONLY 6 Key Tabs
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyTabCard(
                            title = "Upload Question Bank",
                            subtitle = "${state.verifiedQuestions} verified / ${state.totalQuestions} total",
                            icon = Icons.Default.UploadFile,
                            highlighted = state.totalQuestions == 0,
                            onClick = onOpenUploadQuestionBank,
                            modifier = Modifier.weight(1f)
                        )
                        KeyTabCard(
                            title = "Build Test",
                            subtitle = "Mock, sectional & practice",
                            icon = Icons.Default.Build,
                            highlighted = state.totalQuestions > 0,
                            onClick = onOpenBuildTest,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyTabCard(
                            title = "Exam Pattern",
                            subtitle = "NEET PG, INI-CET, FMGE & Custom",
                            icon = Icons.Default.Tune,
                            onClick = onOpenExamPattern,
                            modifier = Modifier.weight(1f)
                        )
                        KeyTabCard(
                            title = "Analytics",
                            subtitle = "Subject, topic & trends",
                            icon = Icons.Default.Analytics,
                            onClick = onOpenAnalytics,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        KeyTabCard(
                            title = "Reports & History",
                            subtitle = "${state.completedAttemptCount} attempt(s) & PDFs",
                            icon = Icons.Default.Description,
                            onClick = onOpenReportsHistory,
                            modifier = Modifier.weight(1f)
                        )
                        KeyTabCard(
                            title = "Settings & AI",
                            subtitle = "PIN, privacy & AI advisor",
                            icon = Icons.Default.Settings,
                            onClick = onOpenSettingsAndAi,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyTabCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(126.dp)
            .clickable(onClick = onClick),
        border = BorderStroke(
            width = if (highlighted) 1.5.dp else 1.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}
