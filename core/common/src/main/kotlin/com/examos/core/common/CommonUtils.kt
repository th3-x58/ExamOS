package com.examos.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

object IdGenerator {
    fun newId(): String = UUID.randomUUID().toString()
}

sealed interface ExamOsResult<out T> {
    data class Success<T>(val data: T) : ExamOsResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : ExamOsResult<Nothing>
}

object TextNormalizer {
    private val leadingNumberRegex = Regex("""^\s*(?:Q(?:uestion)?\.?\s*)?\d+\s*[\.\)\:\-]\s*""", RegexOption.IGNORE_CASE)
    private val nonAlnumRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun normalizeForComparison(text: String): String {
        val withoutNumber = leadingNumberRegex.replace(text, "")
        val lower = withoutNumber.lowercase(Locale.ROOT)
        val cleaned = nonAlnumRegex.replace(lower, " ")
        return multiSpaceRegex.replace(cleaned, " ").trim()
    }

    /**
     * Computes a combined token Jaccard + character similarity score in [0f, 1f].
     */
    fun similarity(a: String, b: String): Float {
        val na = normalizeForComparison(a)
        val nb = normalizeForComparison(b)
        if (na.isEmpty() || nb.isEmpty()) return 0f
        if (na == nb) return 1f

        val tokensA = na.split(' ').filter { it.isNotBlank() }.toSet()
        val tokensB = nb.split(' ').filter { it.isNotBlank() }.toSet()
        val intersection = tokensA.intersect(tokensB).size
        val union = tokensA.union(tokensB).size
        val jaccard = if (union == 0) 0f else intersection.toFloat() / union.toFloat()

        // Fast bounded Levenshtein ratio for medium strings
        val charSim = if (max(na.length, nb.length) <= 450) {
            val dist = levenshteinDistance(na, nb)
            1f - (dist.toFloat() / max(na.length, nb.length).toFloat())
        } else {
            jaccard
        }
        return (jaccard * 0.55f + charSim * 0.45f).coerceIn(0f, 1f)
    }

    private fun levenshteinDistance(s: String, t: String): Int {
        val m = s.length
        val n = t.length
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val sc = s[i - 1]
            for (j in 1..n) {
                val cost = if (sc == t[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }
}

object TimeFormatters {
    fun formatCountdown(millis: Long): String {
        val safe = max(0L, millis)
        val totalSeconds = safe / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationHuman(millis: Long): String {
        val safe = max(0L, millis)
        val totalSeconds = safe / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatDateTime(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun formatDateShort(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale.US)
        return sdf.format(Date(epochMs))
    }
}
