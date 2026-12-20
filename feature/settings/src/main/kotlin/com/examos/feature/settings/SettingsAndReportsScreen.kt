package com.examos.feature.settings

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.TimeFormatters
import com.examos.core.design.ExamOsColors
import com.examos.core.model.AttemptStatus
import com.examos.core.model.ExamAttempt
import com.examos.core.model.GeneratedReportRecord
import com.examos.core.model.UserProfile
import com.examos.data.importer.DocumentImportCoordinator
import com.examos.data.local.ExamOsPreferences
import com.examos.data.local.pdf.PdfExportHelper
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.ReportRepository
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

data class SettingsUiState(
    val activeProfile: UserProfile? = null,
    val darkModeOverride: String = "SYSTEM",
    val completedAttempts: List<ExamAttempt> = emptyList(),
    val reports: List<GeneratedReportRecord> = emptyList(),
    val statusMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val attemptRepository: ExamAttemptRepository,
    private val reportRepository: ReportRepository,
    private val preferences: ExamOsPreferences,
    private val importCoordinator: DocumentImportCoordinator
) : ViewModel() {

    private val msgFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(SettingsUiState())
            else combine(
                profileRepository.profilesFlow,
                preferences.darkModeOverride,
                attemptRepository.observeAttempts(pid),
                reportRepository.observeReports(pid),
                msgFlow
            ) { profiles, darkMode, attempts, reports, msg ->
                val completed = attempts.filter {
                    it.status == AttemptStatus.COMPLETED || it.status == AttemptStatus.AUTO_SUBMITTED
                }
                SettingsUiState(
                    activeProfile = profiles.firstOrNull { it.id == pid },
                    darkModeOverride = darkMode,
                    completedAttempts = completed,
                    reports = reports,
                    statusMessage = msg
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    fun setDarkMode(mode: String) {
        viewModelScope.launch { preferences.setDarkModeOverride(mode) }
    }

    fun updatePin(newPin: String?, biometric: Boolean) {
        val pid = uiState.value.activeProfile?.id ?: return
        viewModelScope.launch {
            profileRepository.setPin(pid, newPin, biometric)
            msgFlow.value = if (newPin.isNullOrBlank()) "Removed profile PIN lock." else "Updated profile PIN lock."
        }
    }

    fun cleanupTempFiles() {
        importCoordinator.cleanupStaleTempFiles(maxAgeMs = 0L)
        msgFlow.value = "Cleaned up all temporary import workspace files."
    }

    fun deleteReport(record: GeneratedReportRecord) {
        viewModelScope.launch {
            reportRepository.deleteReport(record)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsHistoryScreen(
    onBack: () -> Unit,
    onOpenAttemptAssessment: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reports & Attempt History") },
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
            item {
                Text("Completed Attempts (${state.completedAttempts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (state.completedAttempts.isEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Text(
                            "No completed test attempts yet. Complete a test from Build Test to view detailed question-wise evaluations and export PDFs.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(state.completedAttempts, key = { it.id }) { attempt ->
                    val sum = attempt.scoringSummary
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenAttemptAssessment(attempt.id) },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(attempt.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${attempt.examProfileSnapshot.shortName} • ${TimeFormatters.formatDateTime(attempt.startedAtEpochMs)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (sum != null) {
                                Text("${sum.marksObtained}/${sum.maxMarks} (${sum.percentage}%)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                Text("Generated PDF Reports (${state.reports.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (state.reports.isEmpty()) {
                item {
                    Text(
                        "No PDF reports saved yet. Open any completed attempt above to generate an Assessment or Performance Analysis PDF.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                items(state.reports, key = { it.id }) { rep ->
                    Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rep.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${rep.reportType.label} • ${TimeFormatters.formatDateTime(rep.createdAtEpochMs)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(onClick = {
                                val file = File(rep.filePath)
                                if (file.exists()) {
                                    val intent = PdfExportHelper.createShareIntent(context, file, rep.title)
                                    context.startActivity(Intent.createChooser(intent, "Share PDF Report"))
                                }
                            }) {
                                Icon(Icons.Default.Share, contentDescription = "Share PDF")
                            }
                            IconButton(onClick = { viewModel.deleteReport(rep) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Report", tint = ExamOsColors.ErrorRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndReportsScreen(
    onBack: () -> Unit,
    onOpenAiAdvisor: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var pinInput by remember { mutableStateOf("") }
    var bioEnabled by remember(state.activeProfile?.id) {
        mutableStateOf(state.activeProfile?.biometricEnabled ?: false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings & AI") },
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
            state.statusMessage?.let { msg ->
                item {
                    Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
            }

            // Optional AI Advisor Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAiAdvisor),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Optional AI Performance Advisor", fontWeight = FontWeight.Bold)
                            Text(
                                "Configure personal Keystore-encrypted Gemini API key or run offline deterministic analysis.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // Theme
            item {
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Appearance", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("SYSTEM", "LIGHT", "DARK").forEach { mode ->
                                FilterChip(
                                    selected = state.darkModeOverride == mode,
                                    onClick = { viewModel.setDarkMode(mode) },
                                    label = { Text(mode) }
                                )
                            }
                        }
                    }
                }
            }

            // Profile PIN & Biometrics
            item {
                Card(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Profile Security (${state.activeProfile?.displayName ?: ""})", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinInput = it },
                            label = { Text("Set / Change 4-6 Digit PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = bioEnabled, onCheckedChange = { bioEnabled = it })
                            Text("Allow Biometric Unlock when PIN is set")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.updatePin(pinInput, bioEnabled)
                                    pinInput = ""
                                },
                                enabled = pinInput.length >= 4,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save PIN")
                            }
                            if (state.activeProfile?.hasPin == true) {
                                OutlinedButton(
                                    onClick = { viewModel.updatePin(null, false) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Clear PIN", color = ExamOsColors.ErrorRed)
                                }
                            }
                        }
                    }
                }
            }

            // Storage & Encryption Info
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Local Storage & Privacy Architecture", fontWeight = FontWeight.Bold)
                        Text(
                            "• Encrypted SQLite database via SQLCipher + Android Keystore AES-256-GCM wrapped passphrase.\n" +
                                "• Profile data strictly isolated in Room & app-private internal directories.\n" +
                                "• Documents imported safely via Storage Access Framework with automatic temporary-file cleanup.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(onClick = { viewModel.cleanupTempFiles() }) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clean Up Temporary Import Files")
                        }
                    }
                }
            }
        }
    }
}
