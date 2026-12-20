package com.examos.data.local.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

internal class PdfPagedCanvas(
    private val document: PdfDocument?,
    private val headerTitle: String,
    private val totalPagesKnown: Int? = null
) {
    val pageWidth = 595 // A4 width in points (72 dpi)
    val pageHeight = 842 // A4 height in points
    val margin = 40f
    val contentWidth = pageWidth - 2 * margin
    val footerReserve = 36f
    val maxY = pageHeight - margin - footerReserve

    var pageIndex = 0
        private set
    var y = margin
    private var currentPage: PdfDocument.Page? = null
    private var canvas: Canvas? = null

    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        textSize = 8.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 8.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        strokeWidth = 0.8f
    }

    fun startFirstPage() {
        newPage()
    }

    fun ensureSpace(neededHeight: Float) {
        if (y + neededHeight > maxY) {
            newPage()
        }
    }

    fun newPage() {
        finishCurrentPage()
        pageIndex++
        if (document != null) {
            val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex).create()
            currentPage = document.startPage(info)
            canvas = currentPage?.canvas
            canvas?.drawColor(Color.WHITE)
            if (pageIndex > 1) {
                canvas?.drawText(headerTitle, margin, margin - 14f, headerPaint)
                canvas?.drawLine(margin, margin - 8f, pageWidth - margin, margin - 8f, dividerPaint)
            }
        }
        y = margin
    }

    fun finishDocument() {
        finishCurrentPage()
    }

    private fun finishCurrentPage() {
        val c = canvas
        if (c != null) {
            val footerY = pageHeight - 20f
            c.drawLine(margin, footerY - 12f, pageWidth - margin, footerY - 12f, dividerPaint)
            c.drawText("ExamOS • Offline Examination Platform", margin, footerY, footerPaint)
            val pageStr = if (totalPagesKnown != null) "Page $pageIndex of $totalPagesKnown" else "Page $pageIndex"
            val w = footerPaint.measureText(pageStr)
            c.drawText(pageStr, pageWidth - margin - w, footerY, footerPaint)
        }
        currentPage?.let { document?.finishPage(it) }
        currentPage = null
        canvas = null
    }

    fun drawWrappedText(
        text: String,
        paint: TextPaint,
        x: Float = margin,
        maxWidth: Float = contentWidth,
        lineSpacingAdd: Float = 2f
    ) {
        if (text.isBlank()) return
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, maxWidth.toInt().coerceAtLeast(40))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(lineSpacingAdd, 1.0f)
            .setIncludePad(false)
            .build()

        var lineStartIdx = 0
        while (lineStartIdx < layout.lineCount) {
            val remainingSpace = maxY - y
            val singleLineH = (layout.getLineBottom(lineStartIdx) - layout.getLineTop(lineStartIdx)).toFloat()
            if (remainingSpace < singleLineH + 4f) {
                newPage()
            }
            val availH = maxY - y
            var endLine = lineStartIdx
            val baseTop = layout.getLineTop(lineStartIdx)
            while (endLine < layout.lineCount && (layout.getLineBottom(endLine) - baseTop) <= availH) {
                endLine++
            }
            if (endLine == lineStartIdx) endLine = lineStartIdx + 1

            canvas?.let { c ->
                c.save()
                c.translate(x, y - baseTop)
                for (ln in lineStartIdx until endLine) {
                    val s = layout.getLineStart(ln)
                    val e = layout.getLineEnd(ln)
                    val lineStr = text.substring(s, e).trimEnd('\n')
                    c.drawText(lineStr, 0f, layout.getLineBaseline(ln).toFloat(), paint)
                }
                c.restore()
            }
            val drawnHeight = (layout.getLineBottom(endLine - 1) - baseTop).toFloat()
            y += drawnHeight
            lineStartIdx = endLine
            if (lineStartIdx < layout.lineCount) {
                newPage()
            }
        }
    }

    fun drawPill(
        text: String,
        x: Float,
        topY: Float,
        bgColor: Int,
        textColor: Int,
        borderColor: Int? = null,
        textSizeSp: Float = 8.5f
    ): Float {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = textSizeSp
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val padH = 7f
        val padV = 4f
        val textW = tp.measureText(text)
        val fm = tp.fontMetrics
        val textH = fm.descent - fm.ascent
        val pillW = textW + padH * 2
        val pillH = textH + padV * 2
        canvas?.let { c ->
            val rect = RectF(x, topY, x + pillW, topY + pillH)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
            c.drawRoundRect(rect, 4f, 4f, bgPaint)
            if (borderColor != null) {
                val brPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = borderColor
                    style = Paint.Style.STROKE
                    strokeWidth = 0.9f
                }
                c.drawRoundRect(rect, 4f, 4f, brPaint)
            }
            c.drawText(text, x + padH, topY + padV - fm.ascent, tp)
        }
        return pillH
    }

    fun drawCardBox(topY: Float, bottomY: Float, fillColor: Int, strokeColor: Int) {
        canvas?.let { c ->
            val rect = RectF(margin, topY, pageWidth - margin, bottomY)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = strokeColor
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            c.drawRoundRect(rect, 6f, 6f, fill)
            c.drawRoundRect(rect, 6f, 6f, stroke)
        }
    }

    fun drawDivider(extraTop: Float = 4f, extraBottom: Float = 6f) {
        y += extraTop
        ensureSpace(4f)
        canvas?.drawLine(margin, y, pageWidth - margin, y, dividerPaint)
        y += extraBottom
    }

    fun drawBitmapIfExists(imagePath: String, maxDisplayWidth: Float = 260f, maxDisplayHeight: Float = 150f) {
        val file = File(imagePath)
        if (!file.exists()) return
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return

        val scale = minOf(maxDisplayWidth / opts.outWidth, maxDisplayHeight / opts.outHeight, 1f)
        val drawW = opts.outWidth * scale
        val drawH = opts.outHeight * scale
        ensureSpace(drawH + 8f)

        if (canvas != null) {
            val bmp: Bitmap? = BitmapFactory.decodeFile(imagePath)
            if (bmp != null) {
                val dest = RectF(margin, y, margin + drawW, y + drawH)
                canvas?.drawBitmap(bmp, null, dest, null)
                bmp.recycle()
            }
        }
        y += drawH + 8f
    }

    fun drawCustom(height: Float, block: (Canvas, Float, Float) -> Unit) {
        ensureSpace(height)
        canvas?.let { c -> block(c, margin, y) }
        y += height
    }
}

object PdfExportHelper {
    fun getReportsDir(context: Context, profileId: String): File {
        val safeProfile = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(context.filesDir, "profiles/$safeProfile/reports").apply { mkdirs() }
    }

    fun createShareIntent(context: Context, pdfFile: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    internal fun writePdfDocument(doc: PdfDocument, outFile: File): File {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            doc.writeTo(fos)
        }
        doc.close()
        return outFile
    }
}
