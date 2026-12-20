package com.examos.feature.question_banks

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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.examos.core.common.IdGenerator
import com.examos.core.design.DestructiveConfirmDialog
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.design.ValidationStatusBadge
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.DifficultyLevel
import com.examos.core.model.ExtractedQuestionDraft
import com.examos.core.model.Question
import com.examos.core.model.QuestionBank
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionType
import com.examos.core.model.QuestionValidationStatus
import com.examos.data.importer.DocumentImportCoordinator
import com.examos.data.importer.DocumentInspectionResult
import com.examos.data.repository.ProfileRepository
import com.examos.data.repository.QuestionBankRepository
import com.examos.domain.parsing.ExtractedPageContent
import com.examos.domain.parsing.QuestionExtractionEngine
import com.examos.domain.validation.QuestionValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

data class QuestionBankUiState(
    val activeProfileId: String = "",
    val banks: List<QuestionBank> = emptyList(),
    val selectedBankId: String? = null,
    val questionsInSelectedBank: List<Question> = emptyList(),
    val isImporting: Boolean = false,
    val ocrProgressText: String? = null,
    val inspectionResult: DocumentInspectionResult? = null,
    val pendingSourceUri: Uri? = null,
    val answerKeyText: String? = null,
    val drafts: List<ExtractedQuestionDraft> = emptyList(),
    val importMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class QuestionBanksViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val bankRepository: QuestionBankRepository,
    private val importCoordinator: DocumentImportCoordinator
) : ViewModel() {

    private val selectedBankIdFlow = MutableStateFlow<String?>(null)
    private val importWorkingFlow = MutableStateFlow(false)
    private val ocrProgressFlow = MutableStateFlow<String?>(null)
    private val inspectionFlow = MutableStateFlow<DocumentInspectionResult?>(null)
    private val pendingUriFlow = MutableStateFlow<Uri?>(null)
    private val answerKeyTextFlow = MutableStateFlow<String?>(null)
    private val draftsFlow = MutableStateFlow<List<ExtractedQuestionDraft>>(emptyList())
    private val messageFlow = MutableStateFlow<String?>(null)
    private var activeImportJob: Job? = null

    private val baseFlow = profileRepository.activeProfileIdFlow.flatMapLatest { pid ->
        if (pid.isNullOrBlank()) flowOf(Triple("", emptyList<QuestionBank>(), emptyList<Question>()))
        else combine(
            bankRepository.observeBanks(pid),
            selectedBankIdFlow.flatMapLatest { bankId ->
                if (bankId == null) flowOf(emptyList())
                else bankRepository.observeQuestionsInBank(bankId, pid)
            }
        ) { banks, qs -> Triple(pid, banks, qs) }
    }

    private val importSessionFlow = combine(
        importWorkingFlow,
        ocrProgressFlow,
        inspectionFlow,
        pendingUriFlow,
        answerKeyTextFlow
    ) { working, ocrProg, insp, uri, ansKey ->
        ImportSessionMeta(working, ocrProg, insp, uri, ansKey)
    }

    private data class ImportSessionMeta(
        val isImporting: Boolean,
        val ocrProgressText: String?,
        val inspectionResult: DocumentInspectionResult?,
        val pendingSourceUri: Uri?,
        val answerKeyText: String?
    )

    val uiState: StateFlow<QuestionBankUiState> = combine(
        baseFlow,
        selectedBankIdFlow,
        importSessionFlow,
        draftsFlow,
        messageFlow
    ) { base, selBankId, meta, drafts, msg ->
        QuestionBankUiState(
            activeProfileId = base.first,
            banks = base.second,
            selectedBankId = selBankId,
            questionsInSelectedBank = base.third,
            isImporting = meta.isImporting,
            ocrProgressText = meta.ocrProgressText,
            inspectionResult = meta.inspectionResult,
            pendingSourceUri = meta.pendingSourceUri,
            answerKeyText = meta.answerKeyText,
            drafts = drafts,
            importMessage = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QuestionBankUiState())

    fun selectBank(bankId: String?) {
        selectedBankIdFlow.value = bankId
        clearImportSession()
    }

    fun createBank(name: String, subject: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            val created = bankRepository.createBank(pid, name, subject = subject.takeIf { it.isNotBlank() })
            selectedBankIdFlow.value = created.id
        }
    }

    fun deleteBank(bankId: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            bankRepository.deleteBank(bankId, pid)
            if (selectedBankIdFlow.value == bankId) selectedBankIdFlow.value = null
        }
    }

    fun saveManualOrEditedQuestion(question: Question) {
        viewModelScope.launch {
            bankRepository.saveQuestion(question)
        }
    }

    fun deleteQuestion(questionId: String) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            bankRepository.deleteQuestion(questionId, pid)
        }
    }

    fun cancelImportOrOcr() {
        activeImportJob?.cancel()
        activeImportJob = null
        importWorkingFlow.value = false
        ocrProgressFlow.value = null
        messageFlow.value = "Import / OCR cancelled."
    }

    fun inspectDocumentUri(uri: Uri, bankId: String) {
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            importWorkingFlow.value = true
            messageFlow.value = null
            try {
                val pid = profileRepository.getActiveProfile().id
                pendingUriFlow.value = uri
                val result = importCoordinator.inspectAndExtractDocument(uri, pid, bankId) { status ->
                    ocrProgressFlow.value = status
                }
                inspectionFlow.value = result
                if (!result.likelyScanned) {
                    runExtractionOnPages(result.displayName, result.extractedPages, bankId)
                } else {
                    messageFlow.value = "Scanned PDF detected (${result.pageCount} pages). Select pages (e.g. 1-5) and tap Run OCR."
                }
            } catch (_: CancellationException) {
                messageFlow.value = "Import cancelled."
            } catch (e: Exception) {
                messageFlow.value = "Import failed: ${e.message}"
            } finally {
                ocrProgressFlow.value = null
                importWorkingFlow.value = false
            }
        }
    }

    fun attachAnswerKeyUri(uri: Uri) {
        viewModelScope.launch {
            importWorkingFlow.value = true
            try {
                val keyText = importCoordinator.extractAnswerKeyText(uri)
                answerKeyTextFlow.value = keyText
                val insp = inspectionFlow.value
                val bankId = selectedBankIdFlow.value
                if (insp != null && bankId != null) {
                    runExtractionOnPages(insp.displayName, insp.extractedPages, bankId)
                }
                messageFlow.value = "Answer key file attached and matched against extracted questions."
            } catch (e: Exception) {
                messageFlow.value = "Could not read answer key file: ${e.message}"
            } finally {
                importWorkingFlow.value = false
            }
        }
    }

    fun runOcrForPages(pagesSpec: String, bankId: String) {
        val uri = pendingUriFlow.value ?: return
        val insp = inspectionFlow.value ?: return
        val pageList = parsePageSpec(pagesSpec, insp.pageCount)
        if (pageList.isEmpty()) {
            messageFlow.value = "No valid page numbers specified (1..${insp.pageCount})."
            return
        }
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            importWorkingFlow.value = true
            try {
                val ocrPages = importCoordinator.runOnDeviceOcrOnPdfPages(uri, pageList) { cur, tot, pageNo ->
                    ocrProgressFlow.value = "Scanning page $pageNo ($cur of $tot)..."
                }
                val updatedInspection = insp.copy(extractedPages = ocrPages)
                inspectionFlow.value = updatedInspection
                runExtractionOnPages(insp.displayName, ocrPages, bankId)
                messageFlow.value = "OCR completed for ${ocrPages.size} page(s). Review extracted questions or edit raw OCR text."
            } catch (_: CancellationException) {
                messageFlow.value = "OCR scanning cancelled."
            } catch (e: Exception) {
                messageFlow.value = "OCR error: ${e.message}"
            } finally {
                ocrProgressFlow.value = null
                importWorkingFlow.value = false
            }
        }
    }

    fun updateOcrPageTextAndReparse(pageNumber: Int, editedText: String, bankId: String) {
        val insp = inspectionFlow.value ?: return
        val updatedPages = insp.extractedPages.map {
            if (it.pageNumber == pageNumber) it.copy(text = editedText) else it
        }
        inspectionFlow.value = insp.copy(extractedPages = updatedPages)
        viewModelScope.launch {
            runExtractionOnPages(insp.displayName, updatedPages, bankId)
        }
    }

    fun importRawText(sourceName: String, rawText: String, separateKeyText: String?, bankId: String) {
        viewModelScope.launch {
            answerKeyTextFlow.value = separateKeyText
            val pages = listOf(ExtractedPageContent(pageNumber = 1, text = rawText))
            inspectionFlow.value = DocumentInspectionResult(
                displayName = sourceName.ifBlank { "Pasted Text" },
                kind = com.examos.data.importer.ImportFileKind.PLAIN_TEXT,
                pageCount = 1,
                extractedPages = pages,
                likelyScanned = false
            )
            runExtractionOnPages(sourceName.ifBlank { "Pasted Text" }, pages, bankId)
        }
    }

    private suspend fun runExtractionOnPages(
        docName: String,
        pages: List<ExtractedPageContent>,
        bankId: String
    ) {
        val pid = profileRepository.getActiveProfile().id
        val existing = bankRepository.getQuestionsByBank(bankId, pid)
        val report = QuestionExtractionEngine.extract(
            sourceDocumentName = docName,
            pages = pages,
            separateAnswerKeyText = answerKeyTextFlow.value,
            existingBankQuestions = existing
        )
        draftsFlow.value = report.drafts
        val warn = if (report.warnings.isNotEmpty()) " (${report.warnings.joinToString("; ")})" else ""
        messageFlow.value = "Extracted ${report.drafts.size} candidate(s); ${report.matchedAnswerCount} matched from key$warn"
    }

    fun updateDraft(updated: ExtractedQuestionDraft) {
        draftsFlow.value = draftsFlow.value.map { if (it.tempId == updated.tempId) updated else it }
    }

    fun removeDraft(tempId: String) {
        draftsFlow.value = draftsFlow.value.filterNot { it.tempId == tempId }
    }

    fun commitDraftsToBank(bankId: String, draftsToSave: List<ExtractedQuestionDraft>) {
        viewModelScope.launch {
            val pid = profileRepository.getActiveProfile().id
            val now = System.currentTimeMillis()
            val entities = draftsToSave.map { d ->
                Question(
                    id = IdGenerator.newId(),
                    bankId = bankId,
                    profileId = pid,
                    questionNumberInSource = d.questionNumber,
                    questionText = d.questionText,
                    questionType = d.questionType,
                    options = d.options,
                    correctAnswer = d.effectiveAnswer,
                    explanation = d.explanation,
                    subject = d.subject,
                    topic = d.topic,
                    difficulty = d.difficulty,
                    sourceDocument = d.sourceDocumentName,
                    sourcePageNumber = d.sourcePageNumber,
                    imagePaths = d.imagePaths,
                    tableMarkdown = d.tableMarkdown,
                    validationStatus = d.validationStatus,
                    extractionConfidence = d.extractionConfidence,
                    isAmbiguousFlagged = d.extractionNotes.isNotEmpty(),
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            }
            bankRepository.saveQuestions(entities)
            clearImportSession()
            messageFlow.value = "Saved ${entities.size} question(s) to bank."
        }
    }

    fun clearImportSession() {
        inspectionFlow.value = null
        pendingUriFlow.value = null
        answerKeyTextFlow.value = null
        draftsFlow.value = emptyList()
        ocrProgressFlow.value = null
    }

    private fun parsePageSpec(spec: String, maxPage: Int): List<Int> {
        if (spec.isBlank() || spec.trim().equals("all", ignoreCase = true)) {
            return (1..maxPage).toList()
        }
        val out = mutableSetOf<Int>()
        for (part in spec.split(',')) {
            val trimmed = part.trim()
            if (trimmed.contains('-')) {
                val bounds = trimmed.split('-').mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size == 2) {
                    val s = bounds[0].coerceIn(1, maxPage)
                    val e = bounds[1].coerceIn(1, maxPage)
                    if (s <= e) out.addAll(s..e)
                }
            } else {
                trimmed.toIntOrNull()?.takeIf { it in 1..maxPage }?.let { out.add(it) }
            }
        }
        return out.sorted()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuestionBanksScreen(
    onBack: () -> Unit,
    viewModel: QuestionBanksViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedBank = state.banks.firstOrNull { it.id == state.selectedBankId }

    var showCreateBankDialog by remember { mutableStateOf(false) }
    var bankToDelete by remember { mutableStateOf<QuestionBank?>(null) }
    var editingQuestion by remember { mutableStateOf<Question?>(null) }
    var showRawTextImportDialog by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<ExtractedQuestionDraft?>(null) }
    var statusFilter by remember { mutableStateOf<QuestionValidationStatus?>(null) }
    var pageRangeText by remember(state.inspectionResult?.displayName) {
        val count = state.inspectionResult?.pageCount ?: 0
        mutableStateOf(if (count > 5) "1-5" else "all")
    }
    var showOcrTextEditor by remember { mutableStateOf(false) }

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val bankId = state.selectedBankId ?: return@rememberLauncherForActivityResult
        if (uri != null) viewModel.inspectDocumentUri(uri, bankId)
    }

    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.attachAnswerKeyUri(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(selectedBank?.name ?: "Question Banks") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectedBank != null) viewModel.selectBank(null) else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedBank == null) {
                        IconButton(onClick = { showCreateBankDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Create Question Bank")
                        }
                    } else {
                        IconButton(onClick = {
                            val now = System.currentTimeMillis()
                            editingQuestion = Question(
                                id = IdGenerator.newId(),
                                bankId = selectedBank.id,
                                profileId = state.activeProfileId,
                                questionText = "",
                                questionType = QuestionType.SINGLE_CHOICE_MCQ,
                                options = listOf(
                                    QuestionOption("A", ""),
                                    QuestionOption("B", ""),
                                    QuestionOption("C", ""),
                                    QuestionOption("D", "")
                                ),
                                validationStatus = QuestionValidationStatus.VERIFIED,
                                createdAtEpochMs = now,
                                updatedAtEpochMs = now
                            )
                        }) {
                            Icon(Icons.Default.Add, contentDescription = "Add Question Manually")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (selectedBank == null) {
            // Bank list
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Button(
                        onClick = { showCreateBankDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create New Question Bank")
                    }
                }
                if (state.banks.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Text(
                                text = "No question banks in this profile yet. Create one to import PDFs, DOCX files, scanned papers (OCR), or add questions manually.",
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(state.banks, key = { it.id }) { bank ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectBank(bank.id) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bank.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = bank.subject ?: "Multi-subject bank",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { bankToDelete = bank }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete bank", tint = ExamOsColors.ErrorRed)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Inside selected bank: Import tools + Verification queue + Saved Questions
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Import Questions (PDF / DOCX / OCR / Text)", fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        docPicker.launch(
                                            arrayOf(
                                                "application/pdf",
                                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                                "text/plain"
                                            )
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    enabled = !state.isImporting
                                ) {
                                    Icon(Icons.Default.FileUpload, contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pick File")
                                }
                                OutlinedButton(
                                    onClick = { showRawTextImportDialog = true },
                                    modifier = Modifier.weight(1f),
                                    enabled = !state.isImporting
                                ) {
                                    Text("Paste Text")
                                }
                            }
                            if (state.inspectionResult != null) {
                                OutlinedButton(
                                    onClick = {
                                        keyPicker.launch(
                                            arrayOf(
                                                "application/pdf",
                                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                                "text/plain"
                                            )
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (state.answerKeyText == null) "Attach Separate Answer Key File" else "Replace Answer Key File")
                                }
                            }
                            if (state.isImporting) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        state.ocrProgressText ?: "Processing document...",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { viewModel.cancelImportOrOcr() }) {
                                        Text("Cancel", color = ExamOsColors.ErrorRed)
                                    }
                                }
                            }
                            state.importMessage?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                // Scanned PDF OCR page selector
                state.inspectionResult?.let { insp ->
                    if (insp.kind == com.examos.data.importer.ImportFileKind.PDF) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (insp.likelyScanned) "Scanned PDF Detected (${insp.pageCount} pages) — On-Device OCR"
                                        else "PDF Loaded (${insp.pageCount} pages) — Optional Page OCR",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val presets = buildList {
                                            if (insp.pageCount > 5) add("1-5")
                                            if (insp.pageCount > 10) add("6-10")
                                            add("all")
                                        }
                                        presets.forEach { preset ->
                                            FilterChip(
                                                selected = pageRangeText.equals(preset, ignoreCase = true),
                                                onClick = { pageRangeText = preset },
                                                label = { Text(if (preset == "all") "All (${insp.pageCount})" else "Pages $preset") }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = pageRangeText,
                                            onValueChange = { pageRangeText = it },
                                            label = { Text("Pages (e.g. 1-5, 8)") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = { viewModel.runOcrForPages(pageRangeText, selectedBank.id) },
                                            enabled = !state.isImporting
                                        ) {
                                            Text("Run OCR")
                                        }
                                    }
                                    if (insp.extractedPages.any { it.text.isNotBlank() }) {
                                        OutlinedButton(
                                            onClick = { showOcrTextEditor = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Inspect / Edit Extracted OCR Text (${insp.extractedPages.count { it.text.isNotBlank() }} pages)")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Verification interface for extracted drafts
                if (state.drafts.isNotEmpty()) {
                    item {
                        Card(
                            border = BorderStroke(1.5.dp, ExamOsColors.ReviewAmber),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Extracted Verification Queue (${state.drafts.size} items)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Extraction confidence is an indicator only, never proof of correctness. Review and verify items before saving.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val verifiedOnly = state.drafts.filter { it.validationStatus == QuestionValidationStatus.VERIFIED }
                                            viewModel.commitDraftsToBank(selectedBank.id, verifiedOnly)
                                        },
                                        enabled = state.drafts.any { it.validationStatus == QuestionValidationStatus.VERIFIED },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Save Verified (${state.drafts.count { it.validationStatus == QuestionValidationStatus.VERIFIED }})")
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.commitDraftsToBank(selectedBank.id, state.drafts) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Save All (${state.drafts.size})")
                                    }
                                }
                                TextButton(onClick = { viewModel.clearImportSession() }) {
                                    Text("Discard Import Batch")
                                }
                            }
                        }
                    }

                    items(state.drafts, key = { it.tempId }) { draft ->
                        Card(
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ValidationStatusBadge(status = draft.validationStatus)
                                    Text(
                                        text = "Confidence indicator: ${(draft.extractionConfidence * 100).toInt()}% • p.${draft.sourcePageNumber ?: "?"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${draft.questionNumber?.let { "Q$it. " } ?: ""}${draft.questionText}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                draft.options.forEach { opt ->
                                    Text("${opt.label}. ${opt.text}", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    text = "Answer: ${draft.effectiveAnswer?.let { it.selectedLabels.joinToString().ifEmpty { it.numericalValue?.toString() ?: it.textAnswer ?: "Missing" } } ?: "Missing"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (draft.effectiveAnswer != null) ExamOsColors.VerifiedGreen else ExamOsColors.ErrorRed
                                )
                                if (draft.extractionNotes.isNotEmpty()) {
                                    Text(
                                        text = "Notes: ${draft.extractionNotes.joinToString(" • ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ExamOsColors.ReviewAmber
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { editingDraft = draft }) {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Edit")
                                    }
                                    Button(onClick = {
                                        val newStatus = QuestionValidator.evaluateDraft(draft, explicitlyVerifiedByUser = true)
                                        viewModel.updateDraft(draft.copy(validationStatus = newStatus))
                                    }) {
                                        Icon(Icons.Default.Check, contentDescription = null)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Verify")
                                    }
                                    IconButton(onClick = { viewModel.removeDraft(draft.tempId) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete draft", tint = ExamOsColors.ErrorRed)
                                    }
                                }
                            }
                        }
                    }
                }

                // Saved Questions Filter Bar
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = statusFilter == null,
                            onClick = { statusFilter = null },
                            label = { Text("Saved (${state.questionsInSelectedBank.size})") }
                        )
                        QuestionValidationStatus.entries.forEach { st ->
                            val count = state.questionsInSelectedBank.count { it.validationStatus == st }
                            if (count > 0) {
                                FilterChip(
                                    selected = statusFilter == st,
                                    onClick = { statusFilter = if (statusFilter == st) null else st },
                                    label = { Text("${st.label} ($count)") }
                                )
                            }
                        }
                    }
                }

                val savedFiltered = state.questionsInSelectedBank.filter {
                    statusFilter == null || it.validationStatus == statusFilter
                }
                items(savedFiltered, key = { it.id }) { q ->
                    Card(
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ValidationStatusBadge(status = q.validationStatus)
                                    StatusPill(
                                        text = q.questionType.shortCode,
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                Row {
                                    IconButton(onClick = { editingQuestion = q }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit Question")
                                    }
                                    IconButton(onClick = { viewModel.deleteQuestion(q.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete Question", tint = ExamOsColors.ErrorRed)
                                    }
                                }
                            }
                            Text(q.questionText, style = MaterialTheme.typography.bodyMedium)
                            q.imagePaths.firstOrNull()?.let { img ->
                                val f = File(img)
                                if (f.exists()) {
                                    AsyncImage(
                                        model = f,
                                        contentDescription = "Question Diagram",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(140.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${q.subject} / ${q.topic} • ${q.difficulty.label}" +
                                    (q.sourceDocument?.let { " • Source: $it (p.${q.sourcePageNumber ?: "?"})" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateBankDialog) {
        CreateBankDialog(
            onDismiss = { showCreateBankDialog = false },
            onCreate = { name, subj ->
                viewModel.createBank(name, subj)
                showCreateBankDialog = false
            }
        )
    }

    bankToDelete?.let { bank ->
        DestructiveConfirmDialog(
            title = "Delete '${bank.name}'?",
            message = "All questions inside '${bank.name}' will be permanently deleted from this profile.",
            confirmText = "Delete Bank",
            onConfirm = {
                viewModel.deleteBank(bank.id)
                bankToDelete = null
            },
            onDismiss = { bankToDelete = null }
        )
    }

    if (showRawTextImportDialog && selectedBank != null) {
        PasteTextImportDialog(
            onDismiss = { showRawTextImportDialog = false },
            onParse = { name, body, key ->
                viewModel.importRawText(name, body, key, selectedBank.id)
                showRawTextImportDialog = false
            }
        )
    }

    editingQuestion?.let { q ->
        QuestionEditorDialog(
            initial = q,
            onDismiss = { editingQuestion = null },
            onSave = { updated ->
                viewModel.saveManualOrEditedQuestion(updated)
                editingQuestion = null
            }
        )
    }

    editingDraft?.let { draft ->
        val asQuestion = Question(
            id = draft.tempId,
            bankId = state.selectedBankId.orEmpty(),
            profileId = state.activeProfileId,
            questionText = draft.questionText,
            questionType = draft.questionType,
            options = draft.options,
            correctAnswer = draft.effectiveAnswer,
            explanation = draft.explanation,
            subject = draft.subject,
            topic = draft.topic,
            difficulty = draft.difficulty,
            validationStatus = draft.validationStatus,
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L
        )
        QuestionEditorDialog(
            initial = asQuestion,
            onDismiss = { editingDraft = null },
            onSave = { edited ->
                viewModel.updateDraft(
                    draft.copy(
                        questionText = edited.questionText,
                        questionType = edited.questionType,
                        options = edited.options,
                        matchedAnswerKey = edited.correctAnswer,
                        explanation = edited.explanation,
                        subject = edited.subject,
                        topic = edited.topic,
                        difficulty = edited.difficulty,
                        validationStatus = edited.validationStatus
                    )
                )
                editingDraft = null
            }
        )
    }

    if (showOcrTextEditor && selectedBank != null) {
        val pages = state.inspectionResult?.extractedPages?.filter { it.text.isNotBlank() }.orEmpty()
        var selectedPageNum by remember(pages) { mutableStateOf(pages.firstOrNull()?.pageNumber ?: 1) }
        val activePage = pages.firstOrNull { it.pageNumber == selectedPageNum } ?: pages.firstOrNull()
        var editedText by remember(activePage?.pageNumber, activePage?.text) {
            mutableStateOf(activePage?.text.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { showOcrTextEditor = false },
            title = { Text("Edit Extracted OCR Text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pages.forEach { p ->
                            FilterChip(
                                selected = p.pageNumber == activePage?.pageNumber,
                                onClick = { selectedPageNum = p.pageNumber },
                                label = { Text("Page ${p.pageNumber}") }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = editedText,
                        onValueChange = { editedText = it },
                        label = { Text("OCR Text (Page ${activePage?.pageNumber ?: 1})") },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    activePage?.let { viewModel.updateOcrPageTextAndReparse(it.pageNumber, editedText, selectedBank.id) }
                    showOcrTextEditor = false
                }) { Text("Re-parse Page") }
            },
            dismissButton = {
                TextButton(onClick = { showOcrTextEditor = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun CreateBankDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Question Bank") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Bank Name") }, singleLine = true)
                OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Primary Subject (optional)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(name, subject) }, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PasteTextImportDialog(
    onDismiss: () -> Unit,
    onParse: (name: String, text: String, answerKey: String?) -> Unit
) {
    var sourceName by remember { mutableStateOf("Practice Sheet") }
    var textBody by remember { mutableStateOf("") }
    var keyBody by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Text Question Bank") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = sourceName, onValueChange = { sourceName = it }, label = { Text("Source Label") }, singleLine = true)
                OutlinedTextField(
                    value = textBody,
                    onValueChange = { textBody = it },
                    label = { Text("Questions Text (e.g. 1. Question... (A)...)") },
                    minLines = 5,
                    maxLines = 9
                )
                OutlinedTextField(
                    value = keyBody,
                    onValueChange = { keyBody = it },
                    label = { Text("Optional Separate Answer Key (e.g. 1. B)") },
                    minLines = 2,
                    maxLines = 5
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onParse(sourceName, textBody, keyBody.takeIf { it.isNotBlank() }) },
                enabled = textBody.isNotBlank()
            ) { Text("Extract Questions") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun QuestionEditorDialog(
    initial: Question,
    onDismiss: () -> Unit,
    onSave: (Question) -> Unit
) {
    var text by remember { mutableStateOf(initial.questionText) }
    var qType by remember { mutableStateOf(initial.questionType) }
    var optA by remember { mutableStateOf(initial.options.getOrNull(0)?.text.orEmpty()) }
    var optB by remember { mutableStateOf(initial.options.getOrNull(1)?.text.orEmpty()) }
    var optC by remember { mutableStateOf(initial.options.getOrNull(2)?.text.orEmpty()) }
    var optD by remember { mutableStateOf(initial.options.getOrNull(3)?.text.orEmpty()) }
    var answerLabels by remember { mutableStateOf(initial.correctAnswer?.selectedLabels?.joinToString(",").orEmpty()) }
    var numAnswer by remember { mutableStateOf(initial.correctAnswer?.numericalValue?.toString().orEmpty()) }
    var numTol by remember { mutableStateOf((initial.correctAnswer?.numericalTolerance ?: 0.01).toString()) }
    var textAnswer by remember { mutableStateOf(initial.correctAnswer?.textAnswer.orEmpty()) }
    var explanation by remember { mutableStateOf(initial.explanation.orEmpty()) }
    var subject by remember { mutableStateOf(initial.subject) }
    var topic by remember { mutableStateOf(initial.topic) }
    var difficulty by remember { mutableStateOf(initial.difficulty) }
    var markVerified by remember { mutableStateOf(initial.validationStatus == QuestionValidationStatus.VERIFIED) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Question Editor") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Question Type", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuestionType.entries.forEach { t ->
                        FilterChip(
                            selected = qType == t,
                            onClick = { qType = t },
                            label = { Text(t.shortCode) }
                        )
                    }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Question Text") }, minLines = 3)
                if (qType != QuestionType.NUMERICAL_ANSWER_TYPE && qType != QuestionType.SHORT_ANSWER && qType != QuestionType.DESCRIPTIVE_ESSAY) {
                    OutlinedTextField(value = optA, onValueChange = { optA = it }, label = { Text("Option A") })
                    OutlinedTextField(value = optB, onValueChange = { optB = it }, label = { Text("Option B") })
                    OutlinedTextField(value = optC, onValueChange = { optC = it }, label = { Text("Option C") })
                    OutlinedTextField(value = optD, onValueChange = { optD = it }, label = { Text("Option D") })
                    OutlinedTextField(value = answerLabels, onValueChange = { answerLabels = it }, label = { Text("Correct Option(s) e.g. A or A,C") })
                } else if (qType == QuestionType.NUMERICAL_ANSWER_TYPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = numAnswer, onValueChange = { numAnswer = it }, label = { Text("Numerical Value") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = numTol, onValueChange = { numTol = it }, label = { Text("Tolerance") }, modifier = Modifier.weight(1f))
                    }
                } else {
                    OutlinedTextField(value = textAnswer, onValueChange = { textAnswer = it }, label = { Text("Reference Answer / Rubric") })
                }
                OutlinedTextField(value = explanation, onValueChange = { explanation = it }, label = { Text("Explanation (optional)") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Subject") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("Topic") }, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DifficultyLevel.entries.forEach { d ->
                        FilterChip(selected = difficulty == d, onClick = { difficulty = d }, label = { Text(d.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = markVerified, onCheckedChange = { markVerified = it })
                    Text("Mark as Verified")
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val options = listOf("A" to optA, "B" to optB, "C" to optC, "D" to optD)
                    .filter { it.second.isNotBlank() }
                    .map { QuestionOption(it.first, it.second.trim()) }
                val ans = when (qType) {
                    QuestionType.NUMERICAL_ANSWER_TYPE -> numAnswer.trim().toDoubleOrNull()?.let {
                        CorrectAnswer(numericalValue = it, numericalTolerance = numTol.toDoubleOrNull() ?: 0.01)
                    }
                    QuestionType.SHORT_ANSWER, QuestionType.DESCRIPTIVE_ESSAY ->
                        textAnswer.trim().takeIf { it.isNotEmpty() }?.let { CorrectAnswer(textAnswer = it) }
                    else -> {
                        val lbls = answerLabels.split(',', '&', ' ')
                            .map { it.trim().uppercase() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        lbls.takeIf { it.isNotEmpty() }?.let { CorrectAnswer(selectedLabels = it) }
                    }
                }
                val computedStatus = QuestionValidator.evaluateStatus(
                    questionText = text.trim(),
                    questionType = qType,
                    optionLabels = options.map { it.label },
                    correctAnswer = ans,
                    explicitlyVerifiedByUser = markVerified
                )
                onSave(
                    initial.copy(
                        questionText = text.trim(),
                        questionType = qType,
                        options = options,
                        correctAnswer = ans,
                        explanation = explanation.trim().takeIf { it.isNotEmpty() },
                        subject = subject.trim().ifEmpty { "General" },
                        topic = topic.trim().ifEmpty { "General" },
                        difficulty = difficulty,
                        validationStatus = if (markVerified) computedStatus else QuestionValidationStatus.NEEDS_REVIEW
                    )
                )
            }, enabled = text.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
