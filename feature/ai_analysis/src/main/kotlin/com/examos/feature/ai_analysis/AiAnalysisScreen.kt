package com.examos.feature.ai_analysis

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.model.AiAnalysisConsentConfig
import com.examos.core.model.AiAnalysisResult
import com.examos.core.security.EncryptedApiKeyStore
import com.examos.data.repository.AiAnalysisRepository
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ProfileRepository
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
import javax.inject.Inject

data class AiAnalysisUiState(
    val activeProfileId: String = "",
    val hasApiKey: Boolean = false,
    val hasActiveExam: Boolean = false,
    val isRunning: Boolean = false,
    val result: AiAnalysisResult? = null,
    val notice: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AiAnalysisViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val aiRepository: AiAnalysisRepository,
    private val attemptRepository: ExamAttemptRepository
) : ViewModel() {

    private val keyRefreshFlow = MutableStateFlow(0)
    private val runningFlow = MutableStateFlow(false)
    private val resultFlow = MutableStateFlow<AiAnalysisResult?>(null)
    private val noticeFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AiAnalysisUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(AiAnalysisUiState())
            else combine(
                attemptRepository.observeActiveAttempt(pid),
                keyRefreshFlow,
                runningFlow,
                resultFlow,
                noticeFlow
            ) { activeAttempt, _, running, res, notice ->
                AiAnalysisUiState(
                    activeProfileId = pid,
                    hasApiKey = aiRepository.hasApiKey(pid),
                    hasActiveExam = activeAttempt != null,
                    isRunning = running,
                    result = res,
                    notice = notice
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiAnalysisUiState())

    fun saveApiKey(key: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            runCatching { aiRepository.saveApiKey(pid, key) }
                .onSuccess {
                    keyRefreshFlow.value++
                    noticeFlow.value = "API key encrypted with Android Keystore and saved locally."
                }
                .onFailure { noticeFlow.value = it.message }
        }
    }

    fun removeApiKey() {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            aiRepository.removeApiKey(pid)
            keyRefreshFlow.value++
            noticeFlow.value = "API key permanently removed from this profile."
        }
    }

    fun runAnalysis(consent: AiAnalysisConsentConfig, useRemoteAi: Boolean) {
        viewModelScope.launch {
            runningFlow.value = true
            noticeFlow.value = null
            try {
                val pid = profileRepository.getActiveProfile().id
                val res = aiRepository.runAnalysis(pid, consent, useRemoteAi)
                resultFlow.value = res
                res.rawNotice?.let { noticeFlow.value = it }
            } catch (e: Exception) {
                noticeFlow.value = e.message
            } finally {
                runningFlow.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAnalysisScreen(
    onBack: () -> Unit,
    viewModel: AiAnalysisViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var apiKeyInput by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(AiAnalysisConsentConfig()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Optional Performance Advisor") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            if (state.hasActiveExam) {
                item {
                    StatusPill(
                        text = "Disabled during active examination to preserve test integrity.",
                        containerColor = ExamOsColors.ErrorRedBg,
                        contentColor = ExamOsColors.ErrorRed
                    )
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Privacy & Security Notice", fontWeight = FontWeight.Bold)
                        Text(
                            text = "AI analysis is 100% optional. Question banks and documents are never uploaded automatically. " +
                                EncryptedApiKeyStore.CLIENT_SIDE_KEY_LIMITATION_NOTICE,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (state.hasApiKey) "Google Gemini API Key: Configured (Keystore Encrypted)" else "Google Gemini API Key (Optional)",
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("Paste your personal Gemini API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.saveApiKey(apiKeyInput)
                                    apiKeyInput = ""
                                },
                                enabled = apiKeyInput.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Key")
                            }
                            if (state.hasApiKey) {
                                OutlinedButton(
                                    onClick = { viewModel.removeApiKey() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Remove Key", color = ExamOsColors.ErrorRed)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Data Sharing Consent (For Optional Gemini API)", fontWeight = FontWeight.Bold)
                        ConsentRow("Share topic & subject accuracy stats", consent.shareTopicAccuracyStats) {
                            consent = consent.copy(shareTopicAccuracyStats = it)
                        }
                        ConsentRow("Share time-management metrics", consent.shareTimeManagementStats) {
                            consent = consent.copy(shareTimeManagementStats = it)
                        }
                        ConsentRow("Share question-type breakdown", consent.shareQuestionTypeStats) {
                            consent = consent.copy(shareQuestionTypeStats = it)
                        }
                        ConsentRow("Share incorrect question subject/topic tags", consent.shareIncorrectQuestionSummaries) {
                            consent = consent.copy(shareIncorrectQuestionSummaries = it)
                        }
                        ConsentRow("Include brief question text snippets (off by default)", consent.includeQuestionText) {
                            consent = consent.copy(includeQuestionText = it)
                        }
                        ConsentRow("I explicitly consent to sending the selected summary data", consent.userConsentConfirmed) {
                            consent = consent.copy(userConsentConfirmed = it)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (state.isRunning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        state.notice?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.runAnalysis(consent, useRemoteAi = false) },
                                enabled = !state.isRunning && !state.hasActiveExam,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Offline Fallback")
                            }
                            Button(
                                onClick = { viewModel.runAnalysis(consent, useRemoteAi = true) },
                                enabled = !state.isRunning && !state.hasActiveExam && state.hasApiKey && consent.userConsentConfirmed,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Analyze (Gemini)")
                            }
                        }
                    }
                }
            }

            state.result?.let { res ->
                item {
                    Card(border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(res.providerName, fontWeight = FontWeight.Bold)
                                StatusPill(
                                    text = if (res.isOfflineFallback) "Offline Deterministic" else "Remote AI",
                                    containerColor = ExamOsColors.IndigoContainer,
                                    contentColor = ExamOsColors.IndigoPrimary
                                )
                            }
                            Text(res.groundingNote, style = MaterialTheme.typography.labelSmall)
                            AnalysisSection("Conceptual Gaps", res.conceptualGaps)
                            AnalysisSection("Repeated Topic Mistakes", res.repeatedTopicMistakes)
                            AnalysisSection("Revision Priorities", res.revisionPriorities)
                            AnalysisSection("Time Management Advice", res.timeManagementAdvice)
                            AnalysisSection("Question-Type Weaknesses", res.questionTypeWeaknesses)
                            AnalysisSection("Attempt Comparison", res.attemptComparisonNotes)
                            if (res.suggestedPracticeDistribution.isNotEmpty()) {
                                Text("Suggested Practice Distribution", fontWeight = FontWeight.Bold)
                                res.suggestedPracticeDistribution.forEach { (subj, pct) ->
                                    Text("• $subj: $pct%", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            AnalysisSection("Actionable Next Steps", res.actionableNextSteps)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AnalysisSection(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    items.forEach { item ->
        Text("• $item", style = MaterialTheme.typography.bodySmall)
    }
}
