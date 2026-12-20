package com.examos.domain.parsing

import com.examos.core.common.IdGenerator
import com.examos.core.common.TextNormalizer
import com.examos.core.model.CorrectAnswer
import com.examos.core.model.ExtractedQuestionDraft
import com.examos.core.model.Question
import com.examos.core.model.QuestionOption
import com.examos.core.model.QuestionType
import com.examos.domain.validation.QuestionValidator

data class ExtractedPageContent(
    val pageNumber: Int,
    val text: String,
    val imagePaths: List<String> = emptyList(),
    val tableMarkdowns: List<String> = emptyList()
)

data class ExtractionReport(
    val drafts: List<ExtractedQuestionDraft>,
    val answerKeyEntriesDetected: Int,
    val matchedAnswerCount: Int,
    val warnings: List<String> = emptyList()
)

object QuestionExtractionEngine {

    private val questionHeaderRegex = Regex(
        """^\s*(?:Q(?:uestion)?\.?\s*(?:No\.?\s*)?)?(\d{1,4})\s*(?:[\.\)\:]|-\s)\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val answerKeyHeaderRegex = Regex(
        """^\s*(?:answer\s*key|answers|solutions\s*&\s*answers|official\s*key)\b.*$""",
        RegexOption.IGNORE_CASE
    )
    private val answerKeyLineRegex = Regex(
        """(?:Q\.?\s*)?(\d{1,4})\s*[\.\)\:\-]\s*[\(\[]?([A-Ea-e](?:\s*[,&/]\s*[A-Ea-e])*|True|False|[+-]?\d+(?:\.\d+)?(?:\s*to\s*[+-]?\d+(?:\.\d+)?)?)[\)\]]?(?:\s*[-–:]\s*(.+))?""",
        RegexOption.IGNORE_CASE
    )
    private val inlineAnswerRegex = Regex(
        """^(?:Ans(?:wer)?|Key|Correct\s*(?:Option|Answer)?)\s*[\:\.\-]\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val explanationRegex = Regex(
        """^(?:Exp(?:lanation)?|Solution|Hint|Sol|Ref(?:erence)?)\s*[\:\-\.]\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val optionLineRegex = Regex(
        """^\s*(?:\(([A-Ea-e])\)|([A-Ea-e])\s*[\.\)])\s*(.+)$"""
    )
    private val numericOptionLineRegex = Regex(
        """^\s*(?:\(([1-4])\)|([1-4])\s*\))\s*(.+)$"""
    )
    private val inlineMultiOptionRegex = Regex(
        """(?:\(([A-Ea-e])\)|(?<!\w)([A-Ea-e])[\.\)])\s*(.+?)(?=(?:\s+(?:\([A-Ea-e]\)|(?<!\w)[A-Ea-e][\.\)])\s*)|$)"""
    )

    fun extract(
        sourceDocumentName: String,
        pages: List<ExtractedPageContent>,
        separateAnswerKeyText: String? = null,
        existingBankQuestions: List<Question> = emptyList(),
        defaultSubject: String = "General",
        defaultTopic: String = "General"
    ): ExtractionReport {
        val warnings = mutableListOf<String>()
        val answerKeyMap = mutableMapOf<String, Pair<CorrectAnswer, String?>>()

        // 1. Parse separate answer key document if provided
        if (!separateAnswerKeyText.isNullOrBlank()) {
            answerKeyMap.putAll(parseAnswerKeyBlock(separateAnswerKeyText))
        }

        // 2. Split main document lines while tracking page numbers and detecting trailing answer key section
        val questionLines = mutableListOf<Pair<Int, String>>()
        val trailingKeyBuilder = StringBuilder()
        var inTrailingAnswerKey = false

        val pageImagesMap = pages.associate { it.pageNumber to it.imagePaths }
        val pageTablesMap = pages.associate { it.pageNumber to it.tableMarkdowns }

        for (page in pages) {
            val rawLines = page.text.replace("\r\n", "\n").split('\n')
            for (rawLine in rawLines) {
                val line = rawLine.trimEnd()
                if (!inTrailingAnswerKey && answerKeyHeaderRegex.matches(line.trim())) {
                    inTrailingAnswerKey = true
                    continue
                }
                if (inTrailingAnswerKey) {
                    trailingKeyBuilder.appendLine(line)
                } else {
                    questionLines += page.pageNumber to line
                }
            }
        }

        if (trailingKeyBuilder.isNotBlank()) {
            val parsedEndKeys = parseAnswerKeyBlock(trailingKeyBuilder.toString())
            for ((k, v) in parsedEndKeys) {
                answerKeyMap.putIfAbsent(k, v)
            }
        }

        // 3. Group lines into raw question blocks
        val blocks = groupQuestionBlocks(questionLines)
        if (blocks.isEmpty()) {
            warnings += "No numbered question boundaries were detected automatically. Review raw text or adjust formatting."
        }

        val drafts = mutableListOf<ExtractedQuestionDraft>()
        val batchNormalizedTexts = mutableListOf<Pair<String, String>>() // id -> text
        var matchedAnswers = 0

        for (block in blocks) {
            val draft = parseBlock(
                block = block,
                sourceDocumentName = sourceDocumentName,
                pageImages = pageImagesMap[block.startPage].orEmpty(),
                pageTables = pageTablesMap[block.startPage].orEmpty(),
                answerKeyMap = answerKeyMap,
                existingBankQuestions = existingBankQuestions,
                batchPreviousDrafts = batchNormalizedTexts,
                defaultSubject = defaultSubject,
                defaultTopic = defaultTopic
            )
            if (draft.matchedAnswerKey != null) matchedAnswers++
            drafts += draft
            batchNormalizedTexts += draft.tempId to draft.questionText
        }

        return ExtractionReport(
            drafts = drafts,
            answerKeyEntriesDetected = answerKeyMap.size,
            matchedAnswerCount = matchedAnswers,
            warnings = warnings
        )
    }

    private data class RawQuestionBlock(
        val questionNumber: String?,
        val startPage: Int,
        val lines: MutableList<String>
    )

    private fun groupQuestionBlocks(lines: List<Pair<Int, String>>): List<RawQuestionBlock> {
        val blocks = mutableListOf<RawQuestionBlock>()
        var current: RawQuestionBlock? = null
        for ((pageNum, line) in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (current != null && current.lines.lastOrNull()?.isNotEmpty() == true) {
                    current.lines += ""
                }
                continue
            }
            val headerMatch = questionHeaderRegex.matchEntire(trimmed)
            val isNumericOptionInsideStem = current != null && numericOptionLineRegex.matches(trimmed) &&
                current.lines.none { it.trim().startsWith("(A", true) || it.trim().startsWith("A.", true) }
            if (headerMatch != null && !isNumericOptionInsideStem) {
                if (current != null) blocks += current
                val qNum = headerMatch.groupValues[1]
                val firstText = headerMatch.groupValues[2].trim()
                current = RawQuestionBlock(
                    questionNumber = qNum,
                    startPage = pageNum,
                    lines = mutableListOf(firstText)
                )
            } else {
                if (current == null) {
                    // Leading passage or unnumbered content before Q1: start unnumbered block only if substantive
                    if (trimmed.length > 15) {
                        current = RawQuestionBlock(
                            questionNumber = null,
                            startPage = pageNum,
                            lines = mutableListOf(trimmed)
                        )
                    }
                } else {
                    current.lines += trimmed
                }
            }
        }
        if (current != null) blocks += current
        return blocks
    }

    private fun parseBlock(
        block: RawQuestionBlock,
        sourceDocumentName: String,
        pageImages: List<String>,
        pageTables: List<String>,
        answerKeyMap: Map<String, Pair<CorrectAnswer, String?>>,
        existingBankQuestions: List<Question>,
        batchPreviousDrafts: List<Pair<String, String>>,
        defaultSubject: String,
        defaultTopic: String
    ): ExtractedQuestionDraft {
        val notes = mutableListOf<String>()
        val stemLines = mutableListOf<String>()
        val options = mutableListOf<QuestionOption>()
        var inlineAnswer: CorrectAnswer? = null
        var explanation: String? = null
        var collectingExplanation = false
        val explanationLines = mutableListOf<String>()

        for (line in block.lines) {
            if (line.isBlank()) {
                if (!collectingExplanation && options.isEmpty() && stemLines.isNotEmpty()) {
                    stemLines += ""
                }
                continue
            }

            val expMatch = explanationRegex.matchEntire(line)
            if (expMatch != null) {
                collectingExplanation = true
                explanationLines += expMatch.groupValues[1].trim()
                continue
            }

            if (collectingExplanation) {
                explanationLines += line
                continue
            }

            val ansMatch = inlineAnswerRegex.matchEntire(line)
            if (ansMatch != null) {
                inlineAnswer = parseAnswerToken(ansMatch.groupValues[1].trim())
                continue
            }

            val singleOptMatch = optionLineRegex.matchEntire(line)
            if (singleOptMatch != null) {
                // Check if multiple options appear on the same line, e.g., "(A) Foo (B) Bar"
                val multiMatches = inlineMultiOptionRegex.findAll(line).toList()
                if (multiMatches.size >= 2) {
                    for (m in multiMatches) {
                        val lbl = (m.groupValues[1].ifEmpty { m.groupValues[2] }).uppercase()
                        val txt = m.groupValues[3].trim()
                        options += QuestionOption(label = lbl, text = txt)
                    }
                } else {
                    val lbl = (singleOptMatch.groupValues[1].ifEmpty { singleOptMatch.groupValues[2] }).uppercase()
                    val txt = singleOptMatch.groupValues[3].trim()
                    options += QuestionOption(label = lbl, text = txt)
                }
                continue
            }

            val numOptMatch = numericOptionLineRegex.matchEntire(line)
            if (numOptMatch != null) {
                val numStr = numOptMatch.groupValues[1].ifEmpty { numOptMatch.groupValues[2] }
                val mappedLbl = when (numStr) {
                    "1" -> "A"
                    "2" -> "B"
                    "3" -> "C"
                    "4" -> "D"
                    else -> numStr
                }
                options += QuestionOption(label = mappedLbl, text = numOptMatch.groupValues[3].trim())
                continue
            }

            if (options.isNotEmpty()) {
                // Continuation of previous option text
                val last = options.last()
                options[options.lastIndex] = last.copy(text = "${last.text} $line".trim())
            } else {
                stemLines += line
            }
        }

        if (explanationLines.isNotEmpty()) {
            explanation = explanationLines.joinToString("\n").trim()
        }

        val stemText = stemLines.joinToString("\n").trim()
        val keyEntry = block.questionNumber?.let { answerKeyMap[it] }
        val rawMatchedKey = keyEntry?.first
        val matchedKey = normalizeNumericOptionAnswer(rawMatchedKey, options, stemText)
        inlineAnswer = normalizeNumericOptionAnswer(inlineAnswer, options, stemText)
        if (explanation.isNullOrBlank() && !keyEntry?.second.isNullOrBlank()) {
            explanation = keyEntry?.second
        }

        val effectiveAns = matchedKey ?: inlineAnswer
        val detectedType = detectQuestionType(stemText, options, effectiveAns, pageImages, pageTables)

        // Duplicate detection against existing bank and current import batch
        var dupId: String? = null
        var dupSim = 0f
        for (existing in existingBankQuestions) {
            val sim = TextNormalizer.similarity(stemText, existing.questionText)
            if (sim > dupSim) {
                dupSim = sim
                if (sim >= 0.82f) dupId = existing.id
            }
        }
        if (dupId == null) {
            for ((prevId, prevText) in batchPreviousDrafts) {
                val sim = TextNormalizer.similarity(stemText, prevText)
                if (sim > dupSim) {
                    dupSim = sim
                    if (sim >= 0.85f) dupId = prevId
                }
            }
        }
        if (dupId != null) {
            notes += "Possible duplicate (${(dupSim * 100).toInt()}% text similarity)"
        }

        // Confidence scoring (indicator only, never proof of correctness)
        var confidence = 0.45f
        if (!block.questionNumber.isNullOrBlank()) confidence += 0.15f else notes += "Missing explicit question number"
        if (stemText.length >= 12) confidence += 0.10f else notes += "Question stem appears very short"
        if (options.size in 2..5) confidence += 0.15f
        if (effectiveAns != null) confidence += 0.15f else notes += "No answer matched"
        if (pageImages.isNotEmpty()) {
            notes += "Page contains image(s) — verify diagram attachment"
        }
        confidence = confidence.coerceIn(0.05f, 0.99f)

        val draft = ExtractedQuestionDraft(
            tempId = IdGenerator.newId(),
            sourceDocumentName = sourceDocumentName,
            sourcePageNumber = block.startPage,
            rawBlockText = block.lines.joinToString("\n"),
            questionNumber = block.questionNumber,
            questionText = stemText,
            questionType = detectedType,
            options = options,
            detectedInlineAnswer = inlineAnswer,
            matchedAnswerKey = matchedKey,
            explanation = explanation,
            imagePaths = pageImages,
            tableMarkdown = pageTables.firstOrNull(),
            validationStatus = com.examos.core.model.QuestionValidationStatus.NEEDS_REVIEW,
            extractionConfidence = confidence,
            extractionNotes = notes,
            duplicateOfQuestionId = dupId,
            duplicateSimilarity = dupSim,
            subject = defaultSubject,
            topic = defaultTopic
        )
        val status = QuestionValidator.evaluateDraft(draft, explicitlyVerifiedByUser = false)
        return draft.copy(validationStatus = status)
    }

    private fun normalizeNumericOptionAnswer(
        answer: CorrectAnswer?,
        options: List<QuestionOption>,
        stemText: String
    ): CorrectAnswer? {
        if (answer == null || options.size !in 2..4) return answer
        if (stemText.contains("[NAT]", ignoreCase = true)) return answer
        val num = answer.numericalValue ?: return answer
        val intVal = num.toInt()
        if (num == intVal.toDouble() && intVal in 1..options.size) {
            val mappedLabel = ('A' + (intVal - 1)).toString()
            return CorrectAnswer(selectedLabels = listOf(mappedLabel))
        }
        return answer
    }

    private fun detectQuestionType(
        stem: String,
        options: List<QuestionOption>,
        answer: CorrectAnswer?,
        images: List<String>,
        tables: List<String>
    ): QuestionType {
        val lower = stem.lowercase()
        if (answer != null && answer.selectedLabels.size > 1) {
            return QuestionType.MULTIPLE_CHOICE_MCQ
        }
        if (lower.contains("[msq]") || lower.contains("more than one correct") || lower.contains("multiple correct")) {
            return QuestionType.MULTIPLE_CHOICE_MCQ
        }
        if (options.size == 2 &&
            options.map { it.text.trim().lowercase() }.toSet() == setOf("true", "false")
        ) {
            return QuestionType.TRUE_FALSE
        }
        if (options.isEmpty() && (answer?.numericalValue != null || answer?.numericalMin != null || lower.contains("[nat]"))) {
            return QuestionType.NUMERICAL_ANSWER_TYPE
        }
        if (lower.contains("passage:") || lower.contains("read the following passage") || lower.contains("[case]") ||
            (lower.contains("year-old") && lower.contains("presents with"))
        ) {
            return QuestionType.CASE_BASED
        }
        if (tables.isNotEmpty() || stem.contains("|---")) {
            return QuestionType.TABLE_DIAGRAM_MATH
        }
        if (images.isNotEmpty() && (lower.contains("figure") || lower.contains("diagram") || lower.contains("shown") ||
                lower.contains("image") || lower.contains("arrow") || lower.contains("x-ray") || lower.contains("ecg"))
        ) {
            return QuestionType.IMAGE_BASED
        }
        if (options.size >= 2) {
            return QuestionType.SINGLE_CHOICE_MCQ
        }
        return QuestionType.SHORT_ANSWER
    }

    fun parseAnswerKeyBlock(text: String): Map<String, Pair<CorrectAnswer, String?>> {
        val result = mutableMapOf<String, Pair<CorrectAnswer, String?>>()
        val normalized = text.replace("\r\n", "\n")
        for (line in normalized.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val matches = answerKeyLineRegex.findAll(trimmed).toList()
            for (m in matches) {
                val qNum = m.groupValues[1]
                val ansToken = m.groupValues[2].trim()
                val note = m.groupValues.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
                val parsed = parseAnswerToken(ansToken) ?: continue
                result[qNum] = parsed to note
            }
        }
        return result
    }

    fun parseAnswerToken(token: String): CorrectAnswer? {
        val cleaned = token.trim().removePrefix("(").removeSuffix(")")
        if (cleaned.isEmpty()) return null

        // Range like "1.5 to 2.5"
        val rangeMatch = Regex("""^([+-]?\d+(?:\.\d+)?)\s*(?:to|\.\.)\s*([+-]?\d+(?:\.\d+)?)$""", RegexOption.IGNORE_CASE)
            .matchEntire(cleaned)
        if (rangeMatch != null) {
            val minV = rangeMatch.groupValues[1].toDoubleOrNull()
            val maxV = rangeMatch.groupValues[2].toDoubleOrNull()
            if (minV != null && maxV != null) {
                return CorrectAnswer(numericalMin = minOf(minV, maxV), numericalMax = maxOf(minV, maxV))
            }
        }

        // Pure numeric value
        val numVal = cleaned.toDoubleOrNull()
        if (numVal != null) {
            return CorrectAnswer(numericalValue = numVal, numericalTolerance = 0.01)
        }

        // True / False
        if (cleaned.equals("true", ignoreCase = true)) return CorrectAnswer(selectedLabels = listOf("A"))
        if (cleaned.equals("false", ignoreCase = true)) return CorrectAnswer(selectedLabels = listOf("B"))

        // Single or multiple option letters (e.g., "A", "A, C", "B & D")
        val letters = Regex("""[A-Ea-e]""").findAll(cleaned)
            .map { it.value.uppercase() }
            .distinct()
            .toList()
        if (letters.isNotEmpty() && cleaned.length <= 15) {
            return CorrectAnswer(selectedLabels = letters)
        }

        return CorrectAnswer(textAnswer = cleaned)
    }
}
