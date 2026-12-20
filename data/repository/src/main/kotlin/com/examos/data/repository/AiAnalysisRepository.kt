package com.examos.data.repository

import com.examos.core.model.AiAnalysisConsentConfig
import com.examos.core.model.AiAnalysisResult
import com.examos.core.model.AnalyticsSnapshot
import com.examos.core.model.ExamAttempt
import com.examos.core.model.QuestionOutcome
import com.examos.core.security.EncryptedApiKeyStore
import com.examos.domain.analytics.AnalyticsEngine
import com.examos.domain.analytics.OfflineDeterministicAdvisor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

interface AiAnalysisProvider {
    val providerName: String
    suspend fun analyze(
        apiKey: String,
        snapshot: AnalyticsSnapshot,
        attempts: List<ExamAttempt>,
        consent: AiAnalysisConsentConfig
    ): AiAnalysisResult
}

@Singleton
class GeminiAiAnalysisProvider @Inject constructor() : AiAnalysisProvider {
    override val providerName: String = "Google Gemini API (gemini-2.0-flash)"
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun analyze(
        apiKey: String,
        snapshot: AnalyticsSnapshot,
        attempts: List<ExamAttempt>,
        consent: AiAnalysisConsentConfig
    ): AiAnalysisResult = withContext(Dispatchers.IO) {
        val prompt = buildGroundedPrompt(snapshot, attempts, consent)
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }

        val payload = """
            {
              "contents": [{"parts": [{"text": ${json.encodeToString(prompt)}}]}],
              "generationConfig": {
                "temperature": 0.2,
                "responseMimeType": "application/json"
              }
            }
        """.trimIndent()

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload) }
        val statusCode = conn.responseCode
        val body = if (statusCode in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (statusCode == 429) error("Gemini API quota exceeded (HTTP 429). Using offline fallback.")
            error("Gemini API error HTTP $statusCode: ${err.take(200)}")
        }

        val root = json.parseToJsonElement(body).jsonObject
        val text = root["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("text")?.jsonPrimitive?.content
            ?: error("Empty response from Gemini API.")

        val parsed = json.decodeFromString<GeminiStructuredJson>(text)
        AiAnalysisResult(
            providerName = providerName,
            isOfflineFallback = false,
            generatedAtEpochMs = System.currentTimeMillis(),
            conceptualGaps = parsed.conceptualGaps,
            repeatedTopicMistakes = parsed.repeatedTopicMistakes,
            revisionPriorities = parsed.revisionPriorities,
            timeManagementAdvice = parsed.timeManagementAdvice,
            questionTypeWeaknesses = parsed.questionTypeWeaknesses,
            attemptComparisonNotes = parsed.attemptComparisonNotes,
            suggestedPracticeDistribution = parsed.suggestedPracticeDistribution,
            actionableNextSteps = parsed.actionableNextSteps,
            groundingNote = "Grounded strictly in user-consented observed metrics from ${snapshot.totalTestsAttempted} attempt(s). Scores remain deterministic."
        )
    }

    @Serializable
    private data class GeminiStructuredJson(
        val conceptualGaps: List<String> = emptyList(),
        val repeatedTopicMistakes: List<String> = emptyList(),
        val revisionPriorities: List<String> = emptyList(),
        val timeManagementAdvice: List<String> = emptyList(),
        val questionTypeWeaknesses: List<String> = emptyList(),
        val attemptComparisonNotes: List<String> = emptyList(),
        val suggestedPracticeDistribution: Map<String, Int> = emptyMap(),
        val actionableNextSteps: List<String> = emptyList()
    )

    private fun buildGroundedPrompt(
        snapshot: AnalyticsSnapshot,
        attempts: List<ExamAttempt>,
        consent: AiAnalysisConsentConfig
    ): String = buildString {
        appendLine("You are an exam performance analyst. Analyze ONLY the observed attempt data below.")
        appendLine("RULES: Do not invent explanations for missing sources. Do not invent psychological conclusions. Do not alter scores. Return strict JSON matching keys: conceptualGaps, repeatedTopicMistakes, revisionPriorities, timeManagementAdvice, questionTypeWeaknesses, attemptComparisonNotes, suggestedPracticeDistribution, actionableNextSteps.")
        appendLine("Observed Summary: tests=${snapshot.totalTestsAttempted}, attempted=${snapshot.totalQuestionsAttempted}, avgAccuracy=${snapshot.averageAccuracy}%, negLoss=${snapshot.totalNegativeMarkingLoss}")

        if (consent.shareTopicAccuracyStats) {
            appendLine("Subject Accuracy: " + snapshot.subjectMetrics.joinToString("; ") { "${it.subject}:${it.accuracyPercent}%" })
            appendLine("Weak Topics: " + snapshot.weakTopics.joinToString("; ") { "${it.subject}/${it.topic}:${it.accuracyPercent}% (${it.incorrect} wrong)" })
        }
        if (consent.shareTimeManagementStats) {
            appendLine("Avg Time/Q ms: ${snapshot.timeMetrics.averageTimePerQuestionMs}, Slowest count (>2x avg): ${snapshot.timeMetrics.disproportionatelySlowQuestions.size}")
        }
        if (consent.shareQuestionTypeStats) {
            appendLine("Question Types: " + snapshot.questionTypeMetrics.joinToString("; ") { "${it.questionType.shortCode}:${it.accuracyPercent}%" })
        }
        if (consent.shareIncorrectQuestionSummaries) {
            val latest = attempts.maxByOrNull { it.startedAtEpochMs }
            val wrong = latest?.scoringSummary?.questionResults
                ?.filter { it.outcome == QuestionOutcome.INCORRECT }
                ?.take(12)
                .orEmpty()
            if (wrong.isNotEmpty()) {
                appendLine("Latest Incorrect Items:")
                for (qr in wrong) {
                    val textSnippet = if (consent.includeQuestionText) " | ${qr.questionSnapshot.questionText.take(120)}" else ""
                    appendLine("- Q${qr.questionNumber} [${qr.questionSnapshot.subject}/${qr.questionSnapshot.topic}]$textSnippet")
                }
            }
        }
    }
}

@Singleton
class AiAnalysisRepository @Inject constructor(
    private val apiKeyStore: EncryptedApiKeyStore,
    private val geminiProvider: GeminiAiAnalysisProvider,
    private val attemptRepository: ExamAttemptRepository
) {
    fun hasApiKey(profileId: String): Boolean = apiKeyStore.hasApiKey(profileId)
    fun saveApiKey(profileId: String, key: String) = apiKeyStore.saveApiKey(profileId, key)
    fun removeApiKey(profileId: String) = apiKeyStore.deleteApiKey(profileId)

    suspend fun runAnalysis(
        profileId: String,
        consent: AiAnalysisConsentConfig,
        useRemoteAi: Boolean
    ): AiAnalysisResult {
        if (attemptRepository.hasActiveExamination(profileId)) {
            error("AI analysis is disabled while an examination is in progress.")
        }

        val allAttempts = attemptRepository.observeAttempts(profileId).first()
        val snapshot = AnalyticsEngine.compute(allAttempts)
        val now = System.currentTimeMillis()

        if (!useRemoteAi || !consent.userConsentConfirmed) {
            return OfflineDeterministicAdvisor.generate(snapshot, allAttempts, now)
        }

        val apiKey = apiKeyStore.getApiKey(profileId)
        if (apiKey.isNullOrBlank()) {
            return OfflineDeterministicAdvisor.generate(snapshot, allAttempts, now).copy(
                rawNotice = "No API key configured. Displaying offline deterministic analysis."
            )
        }

        return runCatching {
            geminiProvider.analyze(apiKey, snapshot, allAttempts, consent)
        }.getOrElse { err ->
            OfflineDeterministicAdvisor.generate(snapshot, allAttempts, now).copy(
                rawNotice = "Remote AI unavailable (${err.message ?: "network/quota error"}). Fell back cleanly to offline deterministic analysis."
            )
        }
    }
}
