package com.examos.feature.exam_builder

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.IdGenerator
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.model.DifficultyLevel
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamTestBlueprint
import com.examos.core.model.Question
import com.examos.core.model.QuestionBank
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import com.examos.core.model.SectionNavigationRule
import com.examos.core.model.TestMode
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.QuestionBankRepository
import com.examos.domain.validation.ImportPublishGuard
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

data class ExamBuilderUiState(
    val activeProfileId: String = "",
    val targetExamId: String? = null,
    val examProfiles: List<ExamProfile> = emptyList(),
    val banks: List<QuestionBank> = emptyList(),
    val allQuestions: List<Question> = emptyList(),
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExamBuilderViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    examProfileRepository: ExamProfileRepository,
    bankRepository: QuestionBankRepository,
    private val attemptRepository: ExamAttemptRepository
) : ViewModel() {

    private val errorFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ExamBuilderUiState> = profileRepository.activeProfileIdFlow
        .flatMapLatest { pid ->
            if (pid.isNullOrBlank()) flowOf(ExamBuilderUiState())
            else combine(
                examProfileRepository.observeTargetExamId(pid),
                examProfileRepository.observeExamProfiles(pid),
                bankRepository.observeBanks(pid),
                bankRepository.observeAllQuestions(pid),
                errorFlow
            ) { targetId, exams, banks, qs, err ->
                ExamBuilderUiState(
                    activeProfileId = pid,
                    targetExamId = targetId,
                    examProfiles = exams,
                    banks = banks,
                    allQuestions = qs,
                    error = err
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ExamBuilderUiState())

    fun startTest(
        title: String,
        examProfile: ExamProfile,
        testMode: TestMode,
        selectedQuestions: List<Question>,
        durationMinutes: Int,
        negativeMarksOverride: Double?,
        sectionalTiming: Boolean,
        navRule: SectionNavigationRule,
        randomizeQuestions: Boolean,
        randomizeOptions: Boolean,
        includeUnverified: Boolean,
        onStarted: (String) -> Unit
    ) {
        if (selectedQuestions.isEmpty()) {
            errorFlow.value = "No matching questions available. Upload questions or include unverified items for practice."
            return
        }
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            val ordered = if (randomizeQuestions) selectedQuestions.shuffled() else selectedQuestions
            val snapshotProfile = examProfile.copy(
                defaultNegativeMarks = negativeMarksOverride ?: examProfile.defaultNegativeMarks,
                sectionalTimingEnabled = sectionalTiming,
                navigationRule = navRule,
                durationMinutes = durationMinutes
            )

            val sectionNames = snapshotProfile.sections.map { it.name }
            val assigned = ordered.mapIndexed { idx, q ->
                val secName = snapshotProfile.sections.firstOrNull {
                    it.subject.equals(q.subject, ignoreCase = true)
                }?.name ?: sectionNames.getOrNull(idx % sectionNames.size.coerceAtLeast(1)) ?: "General"
                secName to q
            }

            val totalMarks = assigned.sumOf { (_, q) -> q.positiveMarks ?: snapshotProfile.defaultPositiveMarks }
            val blueprint = ExamTestBlueprint(
                id = IdGenerator.newId(),
                profileId = pid,
                title = title.ifBlank { "${examProfile.shortName} ${testMode.displayName}" },
                testMode = testMode,
                examProfileId = examProfile.id,
                examProfileSnapshot = snapshotProfile,
                questionIds = ordered.map { it.id },
                questionCount = ordered.size,
                maxMarks = totalMarks,
                durationMinutes = durationMinutes,
                sectionalTimingEnabled = sectionalTiming,
                navigationRule = navRule,
                negativeMarkingOverride = negativeMarksOverride,
                randomizeQuestions = randomizeQuestions,
                randomizeOptions = randomizeOptions,
                includeUnverifiedQuestions = includeUnverified,
                createdAtEpochMs = System.currentTimeMillis()
            )
            val attempt = attemptRepository.startNewAttempt(blueprint, assigned)
            onStarted(attempt.id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamBuilderScreen(
    onBack: () -> Unit,
    onOpenUploadBank: () -> Unit,
    onTestStarted: (String) -> Unit,
    viewModel: ExamBuilderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var selectedExamId by remember(state.targetExamId, state.examProfiles) {
        mutableStateOf(state.targetExamId ?: state.examProfiles.firstOrNull()?.id)
    }
    val selectedExam = state.examProfiles.firstOrNull { it.id == selectedExamId } ?: state.examProfiles.firstOrNull()

    var selectedBankId by remember { mutableStateOf<String?>(null) }
    var selectedMode by remember { mutableStateOf(TestMode.FULL_LENGTH_MOCK) }
    var testTitle by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf<String?>(null) }
    var selectedTopic by remember { mutableStateOf<String?>(null) }
    var selectedDifficulty by remember { mutableStateOf<DifficultyLevel?>(null) }
    var selectedQType by remember { mutableStateOf<QuestionType?>(null) }
    var customCountStr by remember(selectedExam?.id) {
        mutableStateOf((selectedExam?.totalQuestions ?: 50).toString())
    }
    var durationStr by remember(selectedExam?.id) {
        mutableStateOf((selectedExam?.durationMinutes ?: 180).toString())
    }
    var negOverrideStr by remember { mutableStateOf("") }
    var sectionalTiming by remember(selectedExam?.id) { mutableStateOf(selectedExam?.sectionalTimingEnabled ?: false) }
    var navRule by remember(selectedExam?.id) { mutableStateOf(selectedExam?.navigationRule ?: SectionNavigationRule.FREE) }
    var randomizeQ by remember { mutableStateOf(false) }
    var randomizeOpts by remember { mutableStateOf(false) }
    var includeUnverified by remember { mutableStateOf(false) }

    val availablePool = remember(
        state.allQuestions, selectedBankId, selectedSubject, selectedTopic, selectedDifficulty, selectedQType, includeUnverified
    ) {
        val bankFiltered = state.allQuestions.filter { q ->
            (selectedBankId == null || q.bankId == selectedBankId) &&
                (selectedSubject == null || q.subject.equals(selectedSubject, ignoreCase = true)) &&
                (selectedTopic == null || q.topic.equals(selectedTopic, ignoreCase = true)) &&
                (selectedDifficulty == null || q.difficulty == selectedDifficulty) &&
                (selectedQType == null || q.questionType == selectedQType)
        }
        ImportPublishGuard.filterPublishableQuestions(bankFiltered, includeUnverified)
            .distinctBy { it.id }
    }

    val unverifiedCountInProfile = remember(state.allQuestions) {
        state.allQuestions.count {
            it.validationStatus != QuestionValidationStatus.VERIFIED &&
                it.validationStatus != QuestionValidationStatus.PARSING_FAILED
        }
    }

    val targetCount = (customCountStr.toIntOrNull() ?: availablePool.size).coerceAtLeast(1)
    val chosenQuestions = availablePool.take(targetCount)

    val subjects = remember(state.allQuestions) { state.allQuestions.map { it.subject }.distinct().sorted() }
    val topics = remember(state.allQuestions, selectedSubject) {
        state.allQuestions.filter { selectedSubject == null || it.subject == selectedSubject }.map { it.topic }.distinct().sorted()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Build Test") },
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
            state.error?.let { err ->
                item {
                    StatusPill(err, ExamOsColors.ErrorRedBg, ExamOsColors.ErrorRed)
                }
            }

            item {
                OutlinedTextField(
                    value = testTitle,
                    onValueChange = { testTitle = it },
                    label = { Text("Test Title (optional)") },
                    placeholder = { Text("${selectedExam?.shortName ?: "Mock"} ${selectedMode.displayName}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Text("1. Examination Pattern", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.examProfiles.forEach { exam ->
                        FilterChip(
                            selected = selectedExam?.id == exam.id,
                            onClick = { selectedExamId = exam.id },
                            label = { Text(exam.shortName) }
                        )
                    }
                }
            }

            item {
                Text("2. Test Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TestMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = {
                                selectedMode = mode
                                if (mode == TestMode.RANDOMIZED_PRACTICE) randomizeQ = true
                            },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
            }

            item {
                Text("3. Question Bank Source", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedBankId == null,
                        onClick = { selectedBankId = null },
                        label = { Text("All Profile Banks (${state.allQuestions.size})") }
                    )
                    state.banks.forEach { bank ->
                        FilterChip(
                            selected = selectedBankId == bank.id,
                            onClick = { selectedBankId = bank.id },
                            label = { Text(bank.name) }
                        )
                    }
                }
            }

            if (subjects.isNotEmpty()) {
                item {
                    Text("4. Subject / Topic / Difficulty Filters", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = selectedSubject == null, onClick = { selectedSubject = null }, label = { Text("All Subjects") })
                        subjects.forEach { s ->
                            FilterChip(selected = selectedSubject == s, onClick = { selectedSubject = if (selectedSubject == s) null else s }, label = { Text(s) })
                        }
                    }
                    if (topics.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(selected = selectedTopic == null, onClick = { selectedTopic = null }, label = { Text("All Topics") })
                            topics.forEach { t ->
                                FilterChip(selected = selectedTopic == t, onClick = { selectedTopic = if (selectedTopic == t) null else t }, label = { Text(t) })
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = selectedDifficulty == null, onClick = { selectedDifficulty = null }, label = { Text("Any Difficulty") })
                        DifficultyLevel.entries.forEach { d ->
                            FilterChip(selected = selectedDifficulty == d, onClick = { selectedDifficulty = if (selectedDifficulty == d) null else d }, label = { Text(d.label) })
                        }
                    }
                }
            }

            item {
                Text("5. Timing, Marking & Rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customCountStr,
                        onValueChange = { customCountStr = it.filter(Char::isDigit) },
                        label = { Text("Max Qs") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = durationStr,
                        onValueChange = { durationStr = it.filter(Char::isDigit) },
                        label = { Text("Duration (min)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = negOverrideStr,
                        onValueChange = { negOverrideStr = it },
                        label = { Text("-Mark Override") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionNavigationRule.entries.forEach { r ->
                        FilterChip(selected = navRule == r, onClick = { navRule = r }, label = { Text(r.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sectionalTiming, onCheckedChange = { sectionalTiming = it })
                    Text("Enforce Sectional Timing")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = randomizeQ, onCheckedChange = { randomizeQ = it })
                    Text("Randomize Question Order")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = randomizeOpts, onCheckedChange = { randomizeOpts = it })
                    Text("Randomize Option Order")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeUnverified, onCheckedChange = { includeUnverified = it })
                    Text("Include Unverified Questions (practice only)")
                }
            }

            item {
                // Pre-start Preview Card with actionable diagnostics when 0 questions match
                Card(
                    border = BorderStroke(1.5.dp, if (chosenQuestions.isNotEmpty()) MaterialTheme.colorScheme.primary else ExamOsColors.ReviewAmber),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Pre-Start Preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Exam Pattern: ${selectedExam?.name ?: "None"} (${selectedExam?.verificationStatus?.label ?: ""})")
                        Text("Matching Available Questions: ${availablePool.size} | Selected for Test: ${chosenQuestions.size}")
                        val estMarks = chosenQuestions.sumOf { it.positiveMarks ?: selectedExam?.defaultPositiveMarks ?: 1.0 }
                        Text("Estimated Max Marks: $estMarks | Duration: ${durationStr.toIntOrNull() ?: 180} min")

                        if (chosenQuestions.isEmpty()) {
                            Card(colors = CardDefaults.cardColors(containerColor = ExamOsColors.ReviewAmberBg)) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    when {
                                        state.allQuestions.isEmpty() -> {
                                            Text(
                                                "Your question bank is currently empty. Upload a PDF, DOCX, scanned paper (OCR), or paste questions first.",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Button(onClick = onOpenUploadBank, modifier = Modifier.fillMaxWidth()) {
                                                Icon(Icons.Default.LibraryBooks, contentDescription = null)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Go to Upload Question Bank")
                                            }
                                        }
                                        !includeUnverified && unverifiedCountInProfile > 0 -> {
                                            Text(
                                                "Found $unverifiedCountInProfile unverified question(s), and 'Include Unverified Questions' is off by default.",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            OutlinedButton(
                                                onClick = { includeUnverified = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("Include $unverifiedCountInProfile Unverified Questions for Practice")
                                            }
                                        }
                                        else -> {
                                            Text(
                                                "No questions matched your active subject/topic/difficulty filters.",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    selectedBankId = null
                                                    selectedSubject = null
                                                    selectedTopic = null
                                                    selectedDifficulty = null
                                                    selectedQType = null
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("Reset All Filters")
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Snapshot guarantee: Questions and exam rules are snapshotted at test start so future bank edits never alter this attempt's results.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Button(
                            onClick = {
                                val exam = selectedExam ?: return@Button
                                viewModel.startTest(
                                    title = testTitle,
                                    examProfile = exam,
                                    testMode = selectedMode,
                                    selectedQuestions = chosenQuestions,
                                    durationMinutes = (durationStr.toIntOrNull() ?: exam.durationMinutes).coerceAtLeast(1),
                                    negativeMarksOverride = negOverrideStr.toDoubleOrNull(),
                                    sectionalTiming = sectionalTiming,
                                    navRule = navRule,
                                    randomizeQuestions = randomizeQ,
                                    randomizeOptions = randomizeOpts,
                                    includeUnverified = includeUnverified,
                                    onStarted = onTestStarted
                                )
                            },
                            enabled = chosenQuestions.isNotEmpty() && selectedExam != null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Examination (${chosenQuestions.size} Questions)")
                        }
                    }
                }
            }
        }
    }
}
