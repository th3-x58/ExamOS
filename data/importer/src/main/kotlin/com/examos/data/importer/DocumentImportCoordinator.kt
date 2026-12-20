package com.examos.data.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import com.examos.core.common.IdGenerator
import com.examos.domain.parsing.ExtractedPageContent
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ImportFileKind {
    PDF,
    DOCX,
    PLAIN_TEXT
}

data class DocumentInspectionResult(
    val displayName: String,
    val kind: ImportFileKind,
    val pageCount: Int,
    val extractedPages: List<ExtractedPageContent>,
    val likelyScanned: Boolean
)

@Singleton
class DocumentImportCoordinator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBoxInit() {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    fun getMediaOutputDir(profileId: String, bankId: String): File {
        val safeProfile = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val safeBank = bankId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(context.filesDir, "profiles/$safeProfile/media/$safeBank").apply { mkdirs() }
    }

    private fun createTempSessionDir(): File {
        return File(context.filesDir, "import_tmp/${IdGenerator.newId()}").apply { mkdirs() }
    }

    fun cleanupStaleTempFiles(maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        val root = File(context.filesDir, "import_tmp")
        if (!root.exists()) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        root.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) {
                child.deleteRecursively()
            }
        }
    }

    suspend fun copySafUriToTempFile(uri: Uri, sessionDir: File): Pair<String, File> = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "imported_document"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val target = File(sessionDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open selected document from Storage Access Framework.")
        displayName to target
    }

    suspend fun inspectAndExtractDocument(
        uri: Uri,
        profileId: String,
        bankId: String,
        onProgress: (String) -> Unit = {}
    ): DocumentInspectionResult = withContext(Dispatchers.IO) {
        val sessionDir = createTempSessionDir()
        try {
            onProgress("Copying selected document...")
            val (displayName, tempFile) = copySafUriToTempFile(uri, sessionDir)
            val kind = detectKind(displayName, uri)
            val mediaDir = getMediaOutputDir(profileId, bankId)

            when (kind) {
                ImportFileKind.PDF -> extractPdfSelectableSafe(displayName, tempFile, mediaDir, onProgress)
                ImportFileKind.DOCX -> {
                    onProgress("Extracting DOCX paragraphs, tables, and images...")
                    extractDocx(displayName, tempFile, mediaDir)
                }
                ImportFileKind.PLAIN_TEXT -> {
                    onProgress("Reading text file...")
                    val text = tempFile.readText(Charsets.UTF_8)
                    DocumentInspectionResult(
                        displayName = displayName,
                        kind = kind,
                        pageCount = 1,
                        extractedPages = listOf(ExtractedPageContent(pageNumber = 1, text = text)),
                        likelyScanned = false
                    )
                }
            }
        } finally {
            sessionDir.deleteRecursively()
        }
    }

    suspend fun extractAnswerKeyText(uri: Uri): String = withContext(Dispatchers.IO) {
        val sessionDir = createTempSessionDir()
        try {
            val (displayName, tempFile) = copySafUriToTempFile(uri, sessionDir)
            when (detectKind(displayName, uri)) {
                ImportFileKind.PDF -> {
                    ensurePdfBoxInit()
                    PDDocument.load(tempFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                        val stripper = PDFTextStripper().apply { sortByPosition = true }
                        stripper.getText(doc)
                    }
                }
                ImportFileKind.DOCX -> {
                    val res = extractDocx(displayName, tempFile, sessionDir)
                    res.extractedPages.joinToString("\n") { it.text }
                }
                ImportFileKind.PLAIN_TEXT -> tempFile.readText(Charsets.UTF_8)
            }
        } finally {
            sessionDir.deleteRecursively()
        }
    }

    suspend fun runOnDeviceOcrOnPdfPages(
        uri: Uri,
        selectedOneBasedPages: List<Int>,
        onPageProgress: (current: Int, total: Int, pageNumber: Int) -> Unit = { _, _, _ -> }
    ): List<ExtractedPageContent> = withContext(Dispatchers.IO) {
        val sessionDir = createTempSessionDir()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val (_, tempFile) = copySafUriToTempFile(uri, sessionDir)
            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val results = mutableListOf<ExtractedPageContent>()
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val validPages = selectedOneBasedPages
                        .filter { it in 1..renderer.pageCount }
                        .distinct()
                        .sorted()

                    validPages.forEachIndexed { idx, oneBasedPage ->
                        coroutineContext.ensureActive()
                        onPageProgress(idx + 1, validPages.size, oneBasedPage)

                        renderer.openPage(oneBasedPage - 1).use { page ->
                            // Cap bitmap dimensions so large scanned PDFs never cause OOM or UI/IO freezes
                            val maxTargetW = 1650f
                            val maxTargetH = 2300f
                            val scale = minOf(
                                maxTargetW / page.width.coerceAtLeast(1),
                                maxTargetH / page.height.coerceAtLeast(1),
                                2.2f
                            ).coerceAtLeast(1.0f)
                            val width = (page.width * scale).toInt().coerceIn(720, 1800)
                            val height = (page.height * scale).toInt().coerceIn(900, 2400)

                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val visionText = recognizer.awaitProcess(InputImage.fromBitmap(bitmap, 0))
                                val orderedText = formatOcrLinesColumnAware(visionText, width)
                                results += ExtractedPageContent(pageNumber = oneBasedPage, text = orderedText)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        // Yield cooperatively between pages so cancellation and UI updates stay smooth
                        yield()
                    }
                }
            }
            results
        } finally {
            runCatching { recognizer.close() }
            sessionDir.deleteRecursively()
        }
    }

    private suspend fun extractPdfSelectableSafe(
        displayName: String,
        pdfFile: File,
        mediaDir: File,
        onProgress: (String) -> Unit
    ): DocumentInspectionResult {
        // Step A: Fast native page count via PdfRenderer (avoids loading huge scanned PDFs into Java heap)
        val nativePageCount = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        }

        ensurePdfBoxInit()
        val pages = mutableListOf<ExtractedPageContent>()
        var totalChars = 0

        // Use temp-file-backed PDFBox memory setting to prevent OOM / freeze on large PDFs
        PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val pageCount = doc.numberOfPages.coerceAtLeast(nativePageCount)
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
                lineSeparator = "\n"
            }

            // Probe first up to 5 pages to detect scanned PDF early without churning all 200+ pages of full-page scan bitmaps
            val probeLimit = minOf(pageCount, 5)
            var probeChars = 0
            for (p in 1..probeLimit) {
                coroutineContext.ensureActive()
                onProgress("Inspecting PDF page $p of $pageCount...")
                stripper.startPage = p
                stripper.endPage = p
                val text = runCatching { stripper.getText(doc).trim() }.getOrDefault("")
                probeChars += text.length
                pages += ExtractedPageContent(pageNumber = p, text = text)
            }

            val probeAvg = if (probeLimit > 0) probeChars / probeLimit else 0
            if (pageCount > 5 && probeAvg < 40) {
                // Scanned PDF detected early! Return immediately so user can select pages for fast ML Kit OCR
                return DocumentInspectionResult(
                    displayName = displayName,
                    kind = ImportFileKind.PDF,
                    pageCount = pageCount,
                    extractedPages = pages,
                    likelyScanned = true
                )
            }

            totalChars = probeChars
            val shouldExtractDiagrams = pageCount <= 40

            for (pageIdx in 1..pageCount) {
                coroutineContext.ensureActive()
                val pageText = if (pageIdx <= probeLimit) {
                    pages[pageIdx - 1].text
                } else {
                    onProgress("Extracting text from page $pageIdx of $pageCount...")
                    stripper.startPage = pageIdx
                    stripper.endPage = pageIdx
                    val txt = runCatching { stripper.getText(doc).trim() }.getOrDefault("")
                    totalChars += txt.length
                    txt
                }

                // Only extract embedded diagrams when page actually has selectable text (skip full-page scan bitmaps!)
                val pageImages = mutableListOf<String>()
                if (shouldExtractDiagrams && pageText.length >= 45) {
                    val pdPage = doc.getPage(pageIdx - 1)
                    val resources = pdPage.resources
                    if (resources != null) {
                        var imgCounter = 0
                        for (name: COSName in resources.xObjectNames) {
                            if (imgCounter >= 3) break
                            val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                            if (xObj is PDImageXObject && xObj.width in 48..1800 && xObj.height in 48..1800) {
                                imgCounter++
                                val outFile = File(mediaDir, "pdf_p${pageIdx}_${imgCounter}_${IdGenerator.newId().take(6)}.png")
                                runCatching {
                                    val bmp = xObj.image
                                    FileOutputStream(outFile).use { fos ->
                                        bmp.compress(Bitmap.CompressFormat.PNG, 85, fos)
                                    }
                                    bmp.recycle()
                                    pageImages += outFile.absolutePath
                                }
                            }
                        }
                    }
                }

                val entry = ExtractedPageContent(
                    pageNumber = pageIdx,
                    text = pageText,
                    imagePaths = pageImages
                )
                if (pageIdx <= probeLimit) {
                    pages[pageIdx - 1] = entry
                } else {
                    pages += entry
                }
            }

            val avgChars = if (pageCount > 0) totalChars / pageCount else 0
            return DocumentInspectionResult(
                displayName = displayName,
                kind = ImportFileKind.PDF,
                pageCount = pageCount,
                extractedPages = pages,
                likelyScanned = pageCount > 0 && avgChars < 45
            )
        }
    }

    private fun extractDocx(
        displayName: String,
        docxFile: File,
        mediaDir: File
    ): DocumentInspectionResult {
        var documentXmlBytes: ByteArray? = null
        var relsXmlBytes: ByteArray? = null
        val mediaTempBytes = mutableMapOf<String, ByteArray>()

        ZipInputStream(docxFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val bytes = zis.readBytes()
                    when {
                        entry.name == "word/document.xml" -> documentXmlBytes = bytes
                        entry.name == "word/_rels/document.xml.rels" -> relsXmlBytes = bytes
                        entry.name.startsWith("word/media/") -> mediaTempBytes[entry.name] = bytes
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val relMap = parseDocxRels(relsXmlBytes)
        val savedImagePaths = mutableMapOf<String, String>()
        for ((zipPath, bytes) in mediaTempBytes) {
            val ext = zipPath.substringAfterLast('.', "png").lowercase()
            if (ext in setOf("png", "jpg", "jpeg", "webp", "bmp")) {
                val outFile = File(mediaDir, "docx_${IdGenerator.newId().take(8)}.$ext")
                outFile.writeBytes(bytes)
                savedImagePaths[zipPath] = outFile.absolutePath
            }
        }

        val parsed = parseDocxDocumentXml(documentXmlBytes, relMap, savedImagePaths)
        return DocumentInspectionResult(
            displayName = displayName,
            kind = ImportFileKind.DOCX,
            pageCount = 1,
            extractedPages = listOf(
                ExtractedPageContent(
                    pageNumber = 1,
                    text = parsed.text,
                    imagePaths = parsed.imagePaths,
                    tableMarkdowns = parsed.tables
                )
            ),
            likelyScanned = false
        )
    }

    private fun parseDocxRels(bytes: ByteArray?): Map<String, String> {
        if (bytes == null) return emptyMap()
        val map = mutableMapOf<String, String>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    val normalized = if (target.startsWith("word/")) target else "word/${target.removePrefix("./")}"
                    map[id] = normalized
                }
            }
            event = parser.next()
        }
        return map
    }

    private data class DocxParsedContent(
        val text: String,
        val imagePaths: List<String>,
        val tables: List<String>
    )

    private fun parseDocxDocumentXml(
        bytes: ByteArray?,
        relMap: Map<String, String>,
        savedImages: Map<String, String>
    ): DocxParsedContent {
        if (bytes == null) return DocxParsedContent("", emptyList(), emptyList())
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")

        val outputLines = mutableListOf<String>()
        val collectedImages = mutableListOf<String>()
        val collectedTables = mutableListOf<String>()

        var inTable = false
        var inTableRow = false
        var inTableCell = false
        var currentTableRows = mutableListOf<List<String>>()
        var currentRowCells = mutableListOf<String>()
        val currentCellText = StringBuilder()

        val currentPara = StringBuilder()
        var currentVertAlign: String? = null
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "tbl" -> {
                            inTable = true
                            currentTableRows = mutableListOf()
                        }
                        "tr" -> if (inTable) {
                            inTableRow = true
                            currentRowCells = mutableListOf()
                        }
                        "tc" -> if (inTableRow) {
                            inTableCell = true
                            currentCellText.clear()
                        }
                        "p" -> if (!inTableCell) {
                            currentPara.clear()
                        }
                        "vertAlign" -> {
                            currentVertAlign = parser.getAttributeValue(null, "val")
                                ?: parser.getAttributeValue("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "val")
                        }
                        "t" -> {
                            val txt = parser.nextText()
                            val formatted = formatScriptText(txt, currentVertAlign)
                            if (inTableCell) {
                                currentCellText.append(formatted)
                            } else {
                                currentPara.append(formatted)
                            }
                        }
                        "br" -> if (inTableCell) currentCellText.append(" ") else currentPara.append("\n")
                        "tab" -> if (inTableCell) currentCellText.append(" ") else currentPara.append(" ")
                        "blip" -> {
                            val rId = parser.getAttributeValue(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                "embed"
                            ) ?: parser.getAttributeValue(null, "r:embed")
                            val zipPath = rId?.let { relMap[it] }
                            val localImg = zipPath?.let { savedImages[it] }
                            if (localImg != null && localImg !in collectedImages) {
                                collectedImages += localImg
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    when (tag) {
                        "r" -> currentVertAlign = null
                        "p" -> {
                            if (inTableCell) {
                                if (currentCellText.isNotEmpty()) currentCellText.append(" ")
                            } else {
                                val line = currentPara.toString().trim()
                                if (line.isNotEmpty()) outputLines += line
                                currentPara.clear()
                            }
                        }
                        "tc" -> if (inTableCell) {
                            inTableCell = false
                            currentRowCells += currentCellText.toString().trim()
                        }
                        "tr" -> if (inTableRow) {
                            inTableRow = false
                            if (currentRowCells.isNotEmpty()) currentTableRows += currentRowCells.toList()
                        }
                        "tbl" -> if (inTable) {
                            inTable = false
                            if (currentTableRows.isNotEmpty()) {
                                val md = formatTableMarkdown(currentTableRows)
                                collectedTables += md
                                outputLines += md
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }

        return DocxParsedContent(
            text = outputLines.joinToString("\n"),
            imagePaths = collectedImages,
            tables = collectedTables
        )
    }

    private fun formatTableMarkdown(rows: List<List<String>>): String {
        if (rows.isEmpty()) return ""
        val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
        val sb = StringBuilder()
        rows.forEachIndexed { idx, row ->
            val padded = (0 until colCount).map { i -> row.getOrElse(i) { "" }.replace("|", "/") }
            sb.append("| ").append(padded.joinToString(" | ")).append(" |\n")
            if (idx == 0) {
                sb.append("| ").append((0 until colCount).joinToString(" | ") { "---" }).append(" |\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun formatScriptText(text: String, vertAlign: String?): String {
        if (vertAlign == null) return text
        return when (vertAlign) {
            "superscript" -> text.map { superscriptMap[it] ?: it }.joinToString("")
            "subscript" -> text.map { subscriptMap[it] ?: it }.joinToString("")
            else -> text
        }
    }

    /**
     * Line-level column-aware OCR text reconstruction so 2-column scanned NEET PG / INI-CET / FMGE
     * sheets preserve Left Column top-to-bottom followed by Right Column top-to-bottom.
     */
    private fun formatOcrLinesColumnAware(visionText: Text, pageWidth: Int): String {
        val lines = visionText.textBlocks.flatMap { it.lines }
        if (lines.isEmpty()) return visionText.text

        val midX = pageWidth / 2
        val tol = (pageWidth * 0.04f).toInt()
        val leftLines = lines.filter { (it.boundingBox?.right ?: midX) <= midX + tol }
        val rightLines = lines.filter { (it.boundingBox?.left ?: 0) >= midX - tol }
        val crossingCount = lines.count {
            val b = it.boundingBox
            b != null && b.left < midX - tol && b.right > midX + tol
        }

        val isTwoColumn = leftLines.size >= 4 && rightLines.size >= 4 &&
            crossingCount <= (lines.size * 0.2f).toInt()

        val orderedLines = if (isTwoColumn) {
            val leftSorted = sortLinesReadingOrder(leftLines)
            val rightSorted = sortLinesReadingOrder(lines - leftLines.toSet())
            leftSorted + rightSorted
        } else {
            sortLinesReadingOrder(lines)
        }

        val joined = orderedLines.joinToString("\n") { it.text.trim() }
        // Clean hyphenated OCR wraps and stray spacing
        return joined
            .replace(Regex("""([A-Za-z])-\n([A-Za-z])"""), "$1$2")
            .replace("\u2018", "'")
            .replace("\u2019", "'")
            .replace("\u201C", "\"")
            .replace("\u201D", "\"")
    }

    private fun sortLinesReadingOrder(lines: List<Text.Line>): List<Text.Line> {
        return lines.sortedWith { a, b ->
            val topA = a.boundingBox?.top ?: 0
            val topB = b.boundingBox?.top ?: 0
            if (kotlin.math.abs(topA - topB) <= 12) {
                (a.boundingBox?.left ?: 0).compareTo(b.boundingBox?.left ?: 0)
            } else {
                topA.compareTo(topB)
            }
        }
    }

    private fun detectKind(displayName: String, uri: Uri): ImportFileKind {
        val lower = displayName.lowercase()
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        return when {
            lower.endsWith(".pdf") || mime.contains("pdf") -> ImportFileKind.PDF
            lower.endsWith(".docx") || mime.contains("wordprocessingml") -> ImportFileKind.DOCX
            else -> ImportFileKind.PLAIN_TEXT
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }

    private suspend fun com.google.mlkit.vision.text.TextRecognizer.awaitProcess(image: InputImage): Text =
        suspendCancellableCoroutine { cont ->
            process(image)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { e -> cont.resumeWithException(e) }
        }

    companion object {
        private val superscriptMap = mapOf(
            '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
            '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
            '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾', 'n' to 'ⁿ'
        )
        private val subscriptMap = mapOf(
            '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
            '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
            '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎'
        )
    }
}
