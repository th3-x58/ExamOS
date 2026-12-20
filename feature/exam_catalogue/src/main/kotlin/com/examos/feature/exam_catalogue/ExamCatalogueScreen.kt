package com.examos.feature.exam_catalogue

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.ExamOsResult
import com.examos.core.common.IdGenerator
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.design.VerificationStatusBadge
import com.examos.core.model.ExamCategory
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamSectionConfig
import com.examos.core.model.SectionNavigationRule
import com.examos.core.model.VerificationStatus
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import com.examos.domain.validation.ExamProfileValidator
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

data class ExamCatalogueUiState(
    val activeProfileId: String = "",
    val selectedTargetExamId: String? = null,
    val exams: List<ExamProfile> = emptyList(),
    val statusMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExamCatalogueViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val examProfileRepository: ExamProfileRepository
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ExamCatalogueUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(ExamCatalogueUiState())
            else combine(
                examProfileRepository.observeTargetExamId(pid),
                examProfileRepository.observeExamProfiles(pid),
                messageFlow
            ) { targetId, list, msg ->
                ExamCatalogueUiState(
                    activeProfileId = pid,
                    selectedTargetExamId = targetId,
                    exams = list,
                    statusMessage = msg
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ExamCatalogueUiState())

    fun selectTargetExam(examId: String, onSelected: () -> Unit) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            examProfileRepository.setTargetExamId(pid, examId)
            onSelected()
        }
    }

    fun saveExamProfile(profile: ExamProfile, asDuplicate: Boolean, selectAsTarget: Boolean = false, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            val errors = ExamProfileValidator.validate(profile)
            if (errors.isNotEmpty()) {
                messageFlow.value = errors.joinToString(" ")
                return@launch
            }
            val saved = examProfileRepository.saveEditedOrCustomProfile(pid, profile, asNewDuplicate = asDuplicate)
            if (selectAsTarget) {
                examProfileRepository.setTargetExamId(pid, saved.id)
            }
            messageFlow.value = if (asDuplicate) "Duplicated '${saved.name}'." else "Saved '${saved.name}'."
            onDone()
        }
    }

    fun deleteCustomProfile(id: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            examProfileRepository.deleteCustomProfile(id, pid)
            messageFlow.value = "Deleted custom exam pattern."
        }
    }

    fun exportJson(profile: ExamProfile): String = examProfileRepository.exportProfileJson(profile)

    fun importJson(raw: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            when (val res = examProfileRepository.importProfileJson(pid, raw)) {
                is ExamOsResult.Success -> messageFlow.value = "Imported '${res.data.name}'."
                is ExamOsResult.Error -> messageFlow.value = res.message
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetExamSelectionScreen(
    canNavigateBack: Boolean,
    onBack: () -> Unit,
    onTargetSelected: () -> Unit,
    viewModel: ExamCatalogueViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCustomizeDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Choose Target Exam") },
                navigationIcon = {
                    if (canNavigateBack) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            item {
                Text(
                    text = "Select your PG Medical examination or customize your own paper pattern.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(state.exams, key = { it.id }) { exam ->
                val isSelected = exam.id == state.selectedTargetExamId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectTargetExam(exam.id, onTargetSelected) },
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    ),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(exam.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                VerificationStatusBadge(status = exam.verificationStatus)
                                if (isSelected) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Text(
                            text = "${exam.paper} • ${exam.totalQuestions} Qs • ${exam.durationMinutes} min • +${exam.defaultPositiveMarks} / -${exam.defaultNegativeMarks}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${exam.sections.size} Section(s) • ${exam.navigationRule.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 4th Option: Customize Exam Pattern
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCustomizeDialog = true },
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Customize Exam Pattern",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Define custom sections, duration, positive/negative marks & section locking rules.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomizeDialog) {
        val baseCustom = ExamProfile(
            id = IdGenerator.newId(),
            ownerProfileId = state.activeProfileId,
            name = "Custom PG Medical Pattern",
            shortName = "Custom PG",
            category = ExamCategory.MEDICAL_ENTRANCE,
            year = 2026,
            stage = "Custom Pattern",
            paper = "Custom Paper",
            durationMinutes = 180,
            sectionalTimingEnabled = false,
            totalQuestions = 100,
            maxMarks = 400.0,
            defaultPositiveMarks = 4.0,
            defaultNegativeMarks = 1.0,
            sections = listOf(ExamSectionConfig("sec_1", "Section A", "Clinical & Pre-Clinical", 100, 180)),
            subjects = listOf("Anatomy", "Physiology", "Pathology", "Pharmacology", "Medicine", "Surgery", "OBG", "Pediatrics"),
            verificationStatus = VerificationStatus.USER_VERIFIED,
            verificationNote = "User-customized examination pattern.",
            isBuiltIn = false
        )
        EditExamProfileDialog(
            initial = baseCustom,
            isDuplicate = false,
            onDismiss = { showCustomizeDialog = false },
            onSave = { customized ->
                viewModel.saveExamProfile(customized, asDuplicate = false, selectAsTarget = true) {
                    showCustomizeDialog = false
                    onTargetSelected()
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamCatalogueScreen(
    onBack: () -> Unit,
    onTargetChanged: () -> Unit = {},
    viewModel: ExamCatalogueViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var inspectedExam by remember { mutableStateOf<ExamProfile?>(null) }
    var editingExam by remember { mutableStateOf<Pair<ExamProfile, Boolean>?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!text.isNullOrBlank()) viewModel.importJson(text)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PG Medical Exam Patterns") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }) {
                        Icon(Icons.Default.FileOpen, contentDescription = "Import Exam JSON")
                    }
                    IconButton(onClick = {
                        val custom = ExamProfile(
                            id = IdGenerator.newId(),
                            ownerProfileId = state.activeProfileId,
                            name = "Custom PG Medical Exam",
                            shortName = "Custom",
                            category = ExamCategory.MEDICAL_ENTRANCE,
                            durationMinutes = 180,
                            totalQuestions = 100,
                            maxMarks = 400.0,
                            defaultPositiveMarks = 4.0,
                            defaultNegativeMarks = 1.0,
                            sections = listOf(ExamSectionConfig("sec_1", "Section A", "Medical Sciences", 100, 180)),
                            subjects = listOf("Anatomy", "Pathology", "Pharmacology", "Medicine", "Surgery", "OBG"),
                            verificationStatus = VerificationStatus.USER_VERIFIED,
                            verificationNote = "User-created custom medical pattern.",
                            isBuiltIn = false
                        )
                        editingExam = custom to false
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Customize Exam Pattern")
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            state.statusMessage?.let { msg ->
                item {
                    StatusPill(
                        text = msg,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            items(state.exams, key = { it.id }) { exam ->
                val isTarget = exam.id == state.selectedTargetExamId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { inspectedExam = exam },
                    border = BorderStroke(
                        if (isTarget) 2.dp else 1.dp,
                        if (isTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    ),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${exam.name} (${exam.year})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            VerificationStatusBadge(status = exam.verificationStatus)
                        }
                        Text(
                            text = "${exam.paper} • ${exam.totalQuestions} Qs • ${exam.maxMarks} Marks • ${exam.durationMinutes} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Marking: +${exam.defaultPositiveMarks} / -${exam.defaultNegativeMarks} • ${if (isTarget) "Active Target Exam" else "Tap to inspect or set as target"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    inspectedExam?.let { exam ->
        AlertDialog(
            onDismissRequest = { inspectedExam = null },
            title = { Text("${exam.name} (${exam.year})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VerificationStatusBadge(status = exam.verificationStatus)
                    Text(exam.verificationNote, style = MaterialTheme.typography.bodySmall)
                    Text("Total Questions: ${exam.totalQuestions} | Max Marks: ${exam.maxMarks}")
                    Text("Duration: ${exam.durationMinutes} min | Sectional Timing: ${exam.sectionalTimingEnabled}")
                    Text("Navigation: ${exam.navigationRule.label}")
                    Text("Default Marking: +${exam.defaultPositiveMarks} / -${exam.defaultNegativeMarks}")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Sections (${exam.sections.size}):", fontWeight = FontWeight.Bold)
                    exam.sections.forEach { sec ->
                        Text(
                            "• ${sec.name} (${sec.subject}): ${sec.questionCount} Qs" +
                                (sec.durationMinutes?.let { ", ${it}m" } ?: ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            viewModel.selectTargetExam(exam.id) {
                                inspectedExam = null
                                onTargetChanged()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Set as Active Target Exam")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val json = viewModel.exportJson(exam)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_TEXT, json)
                                putExtra(Intent.EXTRA_SUBJECT, "${exam.shortName}_profile.json")
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Export Exam Profile JSON"))
                        }) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export")
                        }
                        OutlinedButton(onClick = {
                            inspectedExam = null
                            editingExam = exam to true
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Customize Copy")
                        }
                    }
                    if (!exam.isBuiltIn && exam.ownerProfileId == state.activeProfileId) {
                        TextButton(onClick = {
                            viewModel.deleteCustomProfile(exam.id)
                            inspectedExam = null
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = ExamOsColors.ErrorRed)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete Custom Exam", color = ExamOsColors.ErrorRed)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    inspectedExam = null
                    editingExam = exam to false
                }) {
                    Icon(Icons.Default.Edit, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectedExam = null }) { Text("Close") }
            }
        )
    }

    editingExam?.let { (exam, isDup) ->
        EditExamProfileDialog(
            initial = if (isDup) exam.copy(name = "${exam.name} (Custom)", shortName = "${exam.shortName} Custom", isBuiltIn = false) else exam,
            isDuplicate = isDup,
            onDismiss = { editingExam = null },
            onSave = { updated ->
                viewModel.saveExamProfile(updated, asDuplicate = isDup)
                editingExam = null
            }
        )
    }
}

@Composable
private fun EditExamProfileDialog(
    initial: ExamProfile,
    isDuplicate: Boolean,
    onDismiss: () -> Unit,
    onSave: (ExamProfile) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var stage by remember { mutableStateOf(initial.stage) }
    var sectionsCountStr by remember { mutableStateOf(initial.sections.size.coerceAtLeast(1).toString()) }
    var durationStr by remember { mutableStateOf(initial.durationMinutes.toString()) }
    var totalQStr by remember { mutableStateOf(initial.totalQuestions.toString()) }
    var posMarksStr by remember { mutableStateOf(initial.defaultPositiveMarks.toString()) }
    var negMarksStr by remember { mutableStateOf(initial.defaultNegativeMarks.toString()) }
    var sectionalTiming by remember { mutableStateOf(initial.sectionalTimingEnabled) }
    var navRule by remember { mutableStateOf(initial.navigationRule) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isDuplicate) "Customize Exam Copy" else "Customize Exam Pattern") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Examination Name") }, singleLine = true)
                OutlinedTextField(value = stage, onValueChange = { stage = it }, label = { Text("Stage / Paper Pattern") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sectionsCountStr,
                        onValueChange = { sectionsCountStr = it.filter(Char::isDigit) },
                        label = { Text("Sections (1-6)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = totalQStr,
                        onValueChange = { totalQStr = it.filter(Char::isDigit) },
                        label = { Text("Total Qs") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = durationStr,
                        onValueChange = { durationStr = it.filter(Char::isDigit) },
                        label = { Text("Duration (min)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = posMarksStr,
                        onValueChange = { posMarksStr = it },
                        label = { Text("+Marks") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = negMarksStr,
                        onValueChange = { negMarksStr = it },
                        label = { Text("-Marks") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sectionalTiming, onCheckedChange = { sectionalTiming = it })
                    Text("Enforce Sectional Timing")
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionNavigationRule.entries.forEach { rule ->
                        FilterChip(
                            selected = navRule == rule,
                            onClick = { navRule = rule },
                            label = { Text(rule.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val totQ = (totalQStr.toIntOrNull() ?: initial.totalQuestions).coerceAtLeast(1)
                val dur = (durationStr.toIntOrNull() ?: initial.durationMinutes).coerceAtLeast(1)
                val pos = (posMarksStr.toDoubleOrNull() ?: initial.defaultPositiveMarks).coerceAtLeast(0.5)
                val neg = (negMarksStr.toDoubleOrNull() ?: initial.defaultNegativeMarks).coerceAtLeast(0.0)
                val secCount = (sectionsCountStr.toIntOrNull() ?: initial.sections.size).coerceIn(1, 6)
                val qPerSec = (totQ / secCount).coerceAtLeast(1)
                val durPerSec = (dur / secCount).coerceAtLeast(1)
                val builtSections = (0 until secCount).map { idx ->
                    val existing = initial.sections.getOrNull(idx)
                    ExamSectionConfig(
                        id = existing?.id ?: "sec_${idx + 1}",
                        name = existing?.name ?: "Section ${('A' + idx)}",
                        subject = existing?.subject ?: "Medical Sciences",
                        questionCount = if (idx == secCount - 1) (totQ - qPerSec * (secCount - 1)).coerceAtLeast(1) else qPerSec,
                        durationMinutes = if (sectionalTiming) durPerSec else null,
                        navigationRule = navRule
                    )
                }
                val updated = initial.copy(
                    name = name.trim().ifEmpty { "Custom Medical Pattern" },
                    shortName = name.trim().take(16).ifEmpty { "Custom" },
                    stage = stage.trim(),
                    durationMinutes = dur,
                    totalQuestions = totQ,
                    maxMarks = totQ * pos,
                    defaultPositiveMarks = pos,
                    defaultNegativeMarks = neg,
                    sectionalTimingEnabled = sectionalTiming,
                    navigationRule = navRule,
                    sections = builtSections,
                    verificationStatus = VerificationStatus.USER_VERIFIED
                )
                onSave(updated)
            }) {
                Text("Save Pattern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
