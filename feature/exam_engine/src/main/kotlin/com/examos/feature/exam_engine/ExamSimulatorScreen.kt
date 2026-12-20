package com.examos.feature.exam_engine

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.examos.core.common.TimeFormatters
import com.examos.core.design.ExamOsColors
import com.examos.core.design.PaletteQuestionTile
import com.examos.core.design.StatusPill
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.ExamAttempt
import com.examos.core.model.PaletteState
import com.examos.core.model.QuestionType
import com.examos.core.model.SectionNavigationRule
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ProfileRepository
import com.examos.domain.scoring.ScoringEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ExamSimulatorUiState(
    val isLoading: Boolean = true,
    val attempt: ExamAttempt? = null,
    val remainingTotalMs: Long = 0L,
    val remainingSectionMs: Long? = null,
    val completedAttemptId: String? = null,
    val navigationNotice: String? = null
)

@HiltViewModel
class ExamSimulatorViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val attemptRepository: ExamAttemptRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExamSimulatorUiState())
    val uiState: StateFlow<ExamSimulatorUiState> = _uiState.asStateFlow()

    private var loadedAttemptId: String? = null
    private var tickCounter = 0

    fun loadAttempt(attemptId: String) {
        if (loadedAttemptId == attemptId && _uiState.value.attempt != null) return
        loadedAttemptId = attemptId
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            val attempt = attemptRepository.getAttempt(attemptId, pid)
            if (attempt == null) {
                _uiState.value = ExamSimulatorUiState(isLoading = false)
                return@launch
            }
            if (attempt.status != AttemptStatus.IN_PROGRESS) {
                _uiState.value = ExamSimulatorUiState(
                    isLoading = false,
                    attempt = attempt,
                    completedAttemptId = attempt.id
                )
                return@launch
            }
            val (accumulated, remaining) = attemptRepository.computeReconciledTiming(attempt)
            if (remaining <= 0L) {
                val submitted = attemptRepository.submitAttempt(attempt, autoSubmitted = true)
                _uiState.value = ExamSimulatorUiState(
                    isLoading = false,
                    attempt = submitted,
                    remainingTotalMs = 0L,
                    completedAttemptId = submitted.id
                )
                return@launch
            }
            val nowEpoch = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val synced = attempt.copy(
                accumulatedActiveMs = accumulated,
                lastHeartbeatEpochMs = nowEpoch,
                lastHeartbeatElapsedRealtimeMs = nowElapsed
            )
            attemptRepository.saveAttemptDirect(synced)
            val currentSecName = synced.questionSnapshots.getOrNull(synced.currentQuestionIndex)?.sectionName
            _uiState.value = ExamSimulatorUiState(
                isLoading = false,
                attempt = synced,
                remainingTotalMs = remaining,
                remainingSectionMs = currentSecName?.let { synced.sectionRemainingMs[it] }
            )
        }
    }

    fun onTimerTick() {
        val current = _uiState.value.attempt ?: return
        if (current.status != AttemptStatus.IN_PROGRESS) return

        val (_, remaining) = attemptRepository.computeReconciledTiming(current)
        if (remaining <= 0L) {
            submitExam(autoSubmitted = true)
            return
        }

        // Track 1s active time spent on current question
        val snap = current.questionSnapshots.getOrNull(current.currentQuestionIndex)
        var updated = current
        var secRem: Long? = null
        if (snap != null) {
            val prevResp = current.responses[snap.question.id] ?: CandidateResponse(questionId = snap.question.id)
            val newResp = prevResp.copy(timeSpentMs = prevResp.timeSpentMs + 1000L)
            val newMap = current.responses.toMutableMap().apply { put(snap.question.id, newResp) }

            val newSecTimers = current.sectionRemainingMs.toMutableMap()
            val curSecTimer = newSecTimers[snap.sectionName]
            if (curSecTimer != null) {
                val dec = (curSecTimer - 1000L).coerceAtLeast(0L)
                newSecTimers[snap.sectionName] = dec
                secRem = dec
            }
            updated = current.copy(responses = newMap, sectionRemainingMs = newSecTimers)
        }

        _uiState.value = _uiState.value.copy(
            attempt = updated,
            remainingTotalMs = remaining,
            remainingSectionMs = secRem
        )

        tickCounter++
        if (tickCounter % 10 == 0) {
            persistHeartbeat()
        }
    }

    fun persistHeartbeat() {
        val current = _uiState.value.attempt ?: return
        if (current.status != AttemptStatus.IN_PROGRESS) return
        viewModelScope.launch {
            attemptRepository.saveHeartbeatAndState(current)
        }
    }

    fun selectSingleOption(questionId: String, label: String) {
        updateResponse(questionId) { prev ->
            val nextState = if (prev.paletteState == PaletteState.MARKED_FOR_REVIEW ||
                prev.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            ) PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW else PaletteState.ANSWERED
            prev.copy(
                selectedOptionLabels = listOf(label),
                paletteState = nextState,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    fun toggleMultipleOption(questionId: String, label: String) {
        updateResponse(questionId) { prev ->
            val currentList = prev.selectedOptionLabels.toMutableList()
            if (label in currentList) currentList.remove(label) else currentList.add(label)
            val hasAns = currentList.isNotEmpty()
            val isMarked = prev.paletteState == PaletteState.MARKED_FOR_REVIEW ||
                prev.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            val nextState = when {
                hasAns && isMarked -> PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
                hasAns -> PaletteState.ANSWERED
                isMarked -> PaletteState.MARKED_FOR_REVIEW
                else -> PaletteState.VISITED_UNANSWERED
            }
            prev.copy(
                selectedOptionLabels = currentList.sorted(),
                paletteState = nextState,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    fun updateNumericalInput(questionId: String, value: String) {
        updateResponse(questionId) { prev ->
            val hasAns = value.isNotBlank()
            val isMarked = prev.paletteState == PaletteState.MARKED_FOR_REVIEW ||
                prev.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            val nextState = when {
                hasAns && isMarked -> PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
                hasAns -> PaletteState.ANSWERED
                isMarked -> PaletteState.MARKED_FOR_REVIEW
                else -> PaletteState.VISITED_UNANSWERED
            }
            prev.copy(
                numericalInput = value,
                paletteState = nextState,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    fun updateTextInput(questionId: String, value: String) {
        updateResponse(questionId) { prev ->
            val hasAns = value.isNotBlank()
            val isMarked = prev.paletteState == PaletteState.MARKED_FOR_REVIEW ||
                prev.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            val nextState = when {
                hasAns && isMarked -> PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
                hasAns -> PaletteState.ANSWERED
                isMarked -> PaletteState.MARKED_FOR_REVIEW
                else -> PaletteState.VISITED_UNANSWERED
            }
            prev.copy(
                textInput = value,
                paletteState = nextState,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    fun clearResponse(questionId: String) {
        updateResponse(questionId) { prev ->
            val isMarked = prev.paletteState == PaletteState.MARKED_FOR_REVIEW ||
                prev.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            prev.copy(
                selectedOptionLabels = emptyList(),
                numericalInput = null,
                textInput = null,
                paletteState = if (isMarked) PaletteState.MARKED_FOR_REVIEW else PaletteState.VISITED_UNANSWERED,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    fun markForReviewAndNext(questionId: String) {
        updateResponse(questionId) { prev ->
            val nextState = if (prev.hasAnswer) PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
            else PaletteState.MARKED_FOR_REVIEW
            prev.copy(paletteState = nextState, updatedAtEpochMs = System.currentTimeMillis())
        }
        val cur = _uiState.value.attempt ?: return
        if (cur.currentQuestionIndex + 1 < cur.questionSnapshots.size) {
            navigateToQuestion(cur.currentQuestionIndex + 1)
        }
    }

    fun navigateToQuestion(targetIndex: Int) {
        val current = _uiState.value.attempt ?: return
        if (targetIndex !in current.questionSnapshots.indices) return
        val currentSnap = current.questionSnapshots[current.currentQuestionIndex]
        val targetSnap = current.questionSnapshots[targetIndex]

        val navRule = current.examProfileSnapshot.navigationRule
        val sectionsOrder = current.questionSnapshots.map { it.sectionName }.distinct()
        val currentSecIdx = sectionsOrder.indexOf(currentSnap.sectionName)
        val targetSecIdx = sectionsOrder.indexOf(targetSnap.sectionName)

        if (targetSnap.sectionName in current.lockedSections) {
            _uiState.value = _uiState.value.copy(navigationNotice = "Section '${targetSnap.sectionName}' is locked after exit.")
            return
        }
        if (navRule == SectionNavigationRule.SEQUENTIAL_ONLY && targetSecIdx < currentSecIdx) {
            _uiState.value = _uiState.value.copy(navigationNotice = "Sequential navigation rule prevents returning to an earlier section.")
            return
        }
        val locked = current.lockedSections.toMutableSet()
        if (navRule == SectionNavigationRule.LOCKED_AFTER_EXIT && targetSnap.sectionName != currentSnap.sectionName) {
            locked += currentSnap.sectionName
        }

        val targetResp = current.responses[targetSnap.question.id] ?: CandidateResponse(questionId = targetSnap.question.id)
        val updatedTargetResp = if (targetResp.paletteState == PaletteState.NOT_VISITED) {
            targetResp.copy(
                paletteState = PaletteState.VISITED_UNANSWERED,
                visitCount = targetResp.visitCount + 1
            )
        } else {
            targetResp.copy(visitCount = targetResp.visitCount + 1)
        }

        val newMap = current.responses.toMutableMap().apply {
            put(targetSnap.question.id, updatedTargetResp)
        }
        val updatedAttempt = current.copy(
            currentQuestionIndex = targetIndex,
            currentSectionIndex = targetSecIdx.coerceAtLeast(0),
            lockedSections = locked,
            responses = newMap
        )
        _uiState.value = _uiState.value.copy(
            attempt = updatedAttempt,
            navigationNotice = null,
            remainingSectionMs = updatedAttempt.sectionRemainingMs[targetSnap.sectionName]
        )
        viewModelScope.launch { attemptRepository.saveHeartbeatAndState(updatedAttempt) }
    }

    private fun updateResponse(questionId: String, transform: (CandidateResponse) -> CandidateResponse) {
        val current = _uiState.value.attempt ?: return
        if (current.status != AttemptStatus.IN_PROGRESS) return
        val prev = current.responses[questionId] ?: CandidateResponse(questionId = questionId)
        val next = transform(prev)
        val newMap = current.responses.toMutableMap().apply { put(questionId, next) }
        val updated = current.copy(responses = newMap)
        _uiState.value = _uiState.value.copy(attempt = updated, navigationNotice = null)
        viewModelScope.launch { attemptRepository.saveHeartbeatAndState(updated) }
    }

    fun submitExam(autoSubmitted: Boolean) {
        val current = _uiState.value.attempt ?: return
        if (current.status != AttemptStatus.IN_PROGRESS) return
        viewModelScope.launch {
            val finalized = attemptRepository.submitAttempt(current, autoSubmitted)
            _uiState.value = _uiState.value.copy(
                attempt = finalized,
                completedAttemptId = finalized.id
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExamSimulatorScreen(
    attemptId: String,
    onCompleted: (String) -> Unit,
    onExitToDashboard: () -> Unit,
    viewModel: ExamSimulatorViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showPaletteSheet by remember { mutableStateOf(false) }
    var showSubmitConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(attemptId) {
        viewModel.loadAttempt(attemptId)
    }

    LaunchedEffect(state.completedAttemptId) {
        state.completedAttemptId?.let { doneId -> onCompleted(doneId) }
    }

    LaunchedEffect(state.attempt?.id, state.attempt?.status) {
        while (state.attempt?.status == AttemptStatus.IN_PROGRESS) {
            delay(1000L)
            viewModel.onTimerTick()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.persistHeartbeat()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.persistHeartbeat()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    if (state.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val attempt = state.attempt
    if (attempt == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Examination session not found.")
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onExitToDashboard) { Text("Back to Dashboard") }
            }
        }
        return
    }

    val currentSnap = attempt.questionSnapshots.getOrNull(attempt.currentQuestionIndex) ?: return
    val question = currentSnap.question
    val response = attempt.responses[question.id] ?: CandidateResponse(questionId = question.id)
    val sectionConfig = attempt.examProfileSnapshot.sections.firstOrNull { it.name == currentSnap.sectionName }
    val rule = ScoringEngine.resolveMarkingRule(question, sectionConfig, attempt.examProfileSnapshot)

    val sections = remember(attempt.id) { attempt.questionSnapshots.map { it.sectionName }.distinct() }
    val answeredCount = attempt.responses.values.count {
        it.paletteState == PaletteState.ANSWERED || it.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
    }
    val markedCount = attempt.responses.values.count {
        it.paletteState == PaletteState.MARKED_FOR_REVIEW || it.paletteState == PaletteState.ANSWERED_AND_MARKED_FOR_REVIEW
    }
    val unansweredCount = attempt.questionSnapshots.size - answeredCount

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(attempt.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                            Text(
                                text = TimeFormatters.formatCountdown(state.remainingTotalMs),
                                fontWeight = FontWeight.Bold,
                                color = if (state.remainingTotalMs < 5 * 60_000L) ExamOsColors.ErrorRed else MaterialTheme.colorScheme.primary
                            )
                            state.remainingSectionMs?.let { sMs ->
                                Text(
                                    text = "  (Sec: ${TimeFormatters.formatCountdown(sMs)})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showPaletteSheet = true }) {
                        Icon(Icons.Default.GridView, contentDescription = "Question Palette")
                    }
                    TextButton(onClick = { showSubmitConfirm = true }) {
                        Text("Submit", fontWeight = FontWeight.Bold, color = ExamOsColors.ErrorRed)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            // Section Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sections.forEach { secName ->
                    val firstIdx = attempt.questionSnapshots.indexOfFirst { it.sectionName == secName }
                    val secDone = attempt.questionSnapshots.count {
                        it.sectionName == secName &&
                            (attempt.responses[it.question.id]?.hasAnswer == true)
                    }
                    val secTotal = attempt.questionSnapshots.count { it.sectionName == secName }
                    FilterChip(
                        selected = currentSnap.sectionName == secName,
                        onClick = { if (firstIdx >= 0) viewModel.navigateToQuestion(firstIdx) },
                        label = { Text("$secName ($secDone/$secTotal)") }
                    )
                }
            }

            // Live Counts Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Answered: $answeredCount", style = MaterialTheme.typography.labelSmall, color = ExamOsColors.PaletteAnswered)
                Text("Unanswered: $unansweredCount", style = MaterialTheme.typography.labelSmall, color = ExamOsColors.PaletteVisitedUnanswered)
                Text("Marked: $markedCount", style = MaterialTheme.typography.labelSmall, color = ExamOsColors.PaletteMarked)
            }

            state.navigationNotice?.let { notice ->
                StatusPill(notice, ExamOsColors.ReviewAmberBg, ExamOsColors.ReviewAmber)
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Question Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Question ${attempt.currentQuestionIndex + 1} of ${attempt.questionSnapshots.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    StatusPill(
                        text = "${question.questionType.shortCode}  +${rule.positiveMarks} / -${rule.negativeMarks}",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                if (!question.casePassageText.isNullOrBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Case / Passage", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(question.casePassageText!!, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Text(text = question.questionText, style = MaterialTheme.typography.bodyLarge)

                if (!question.tableMarkdown.isNullOrBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Text(
                            text = question.tableMarkdown!!,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                question.imagePaths.forEach { path ->
                    val file = File(path)
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = "Question Diagram",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                        )
                    }
                }

                // Answer Controls by Question Type
                when (question.questionType) {
                    QuestionType.MULTIPLE_CHOICE_MCQ -> {
                        question.options.forEach { opt ->
                            val checked = opt.label in response.selectedOptionLabels
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleMultipleOption(question.id, opt.label) },
                                border = BorderStroke(
                                    width = if (checked) 2.dp else 1.dp,
                                    color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { viewModel.toggleMultipleOption(question.id, opt.label) }
                                    )
                                    Text("${opt.label}. ${opt.text}", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }

                    QuestionType.NUMERICAL_ANSWER_TYPE -> {
                        OutlinedTextField(
                            value = response.numericalInput.orEmpty(),
                            onValueChange = { viewModel.updateNumericalInput(question.id, it) },
                            label = { Text("Enter Numerical Answer") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    QuestionType.SHORT_ANSWER,
                    QuestionType.DESCRIPTIVE_ESSAY -> {
                        OutlinedTextField(
                            value = response.textInput.orEmpty(),
                            onValueChange = { viewModel.updateTextInput(question.id, it) },
                            label = { Text("Enter Written Response") },
                            minLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    else -> {
                        question.options.forEach { opt ->
                            val selected = opt.label in response.selectedOptionLabels
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectSingleOption(question.id, opt.label) },
                                border = BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { viewModel.selectSingleOption(question.id, opt.label) }
                                    )
                                    Text("${opt.label}. ${opt.text}", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }

            // CBT Action Bar
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.clearResponse(question.id) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear")
                    }
                    OutlinedButton(
                        onClick = { viewModel.markForReviewAndNext(question.id) },
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Icon(Icons.Default.Bookmark, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Review & Next")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.navigateToQuestion(attempt.currentQuestionIndex - 1) },
                        enabled = attempt.currentQuestionIndex > 0,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Previous")
                    }
                    Button(
                        onClick = {
                            if (attempt.currentQuestionIndex + 1 < attempt.questionSnapshots.size) {
                                viewModel.navigateToQuestion(attempt.currentQuestionIndex + 1)
                            } else {
                                showSubmitConfirm = true
                            }
                        },
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Text(
                            if (attempt.currentQuestionIndex + 1 < attempt.questionSnapshots.size) "Save & Next"
                            else "Review & Submit"
                        )
                    }
                }
            }
        }
    }

    if (showPaletteSheet) {
        ModalBottomSheet(onDismissRequest = { showPaletteSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Question Palette", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Grey: Not Visited • Red: Visited Unanswered • Green: Answered • Purple: Marked • Blue: Answered & Marked",
                    style = MaterialTheme.typography.labelSmall
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    attempt.questionSnapshots.forEachIndexed { idx, snap ->
                        val pState = attempt.responses[snap.question.id]?.paletteState ?: PaletteState.NOT_VISITED
                        PaletteQuestionTile(
                            number = idx + 1,
                            state = pState,
                            isCurrent = idx == attempt.currentQuestionIndex,
                            onClick = {
                                viewModel.navigateToQuestion(idx)
                                showPaletteSheet = false
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showSubmitConfirm) {
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            title = { Text("Submit Examination?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Total Questions: ${attempt.questionSnapshots.size}")
                    Text("Answered: $answeredCount")
                    Text("Unanswered: $unansweredCount")
                    Text("Marked for Review: $markedCount")
                    Text("Remaining Time: ${TimeFormatters.formatCountdown(state.remainingTotalMs)}")
                }
            },
            confirmButton = {
                Button(onClick = {
                    showSubmitConfirm = false
                    viewModel.submitExam(autoSubmitted = false)
                }) {
                    Text("Confirm Submit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) { Text("Continue Test") }
            }
        )
    }
}
