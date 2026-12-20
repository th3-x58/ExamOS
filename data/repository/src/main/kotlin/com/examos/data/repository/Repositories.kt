package com.examos.data.repository

import android.content.Context
import android.os.SystemClock
import com.examos.core.common.ExamOsResult
import com.examos.core.common.IdGenerator
import com.examos.core.database.dao.ExamAttemptDao
import com.examos.core.database.dao.ExamBlueprintDao
import com.examos.core.database.dao.ExamProfileDao
import com.examos.core.database.dao.GeneratedReportDao
import com.examos.core.database.dao.QuestionBankDao
import com.examos.core.database.dao.QuestionDao
import com.examos.core.database.dao.UserProfileDao
import com.examos.core.database.mapper.DbJson
import com.examos.core.database.mapper.toDomain
import com.examos.core.database.mapper.toEntity
import com.examos.core.model.AttemptQuestionSnapshot
import com.examos.core.model.AttemptStatus
import com.examos.core.model.CandidateResponse
import com.examos.core.model.ExamAttempt
import com.examos.core.model.ExamProfile
import com.examos.core.model.ExamTestBlueprint
import com.examos.core.model.GeneratedReportRecord
import com.examos.core.model.PaletteState
import com.examos.core.model.Question
import com.examos.core.model.QuestionBank
import com.examos.core.model.ReportType
import com.examos.core.model.UserProfile
import com.examos.core.model.VerificationStatus
import com.examos.core.security.EncryptedApiKeyStore
import com.examos.core.security.PinHasher
import com.examos.data.local.ExamOsPreferences
import com.examos.data.local.ExamProfileAssetLoader
import com.examos.data.local.pdf.AssessmentPdfGenerator
import com.examos.data.local.pdf.PerformanceAnalysisPdfGenerator
import com.examos.domain.scoring.ScoringEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userProfileDao: UserProfileDao,
    private val preferences: ExamOsPreferences,
    private val apiKeyStore: EncryptedApiKeyStore
) {
    companion object {
        const val MAX_LOCAL_PROFILES = 5
    }

    val profilesFlow: Flow<List<UserProfile>> =
        userProfileDao.observeAllProfiles().map { list -> list.map { it.toDomain() } }

    val activeProfileIdFlow: Flow<String?> = preferences.activeProfileId
    val onboardingDoneFlow: Flow<Boolean> = preferences.onboardingDone

    suspend fun ensureDefaultGuestProfile(): UserProfile {
        val existing = userProfileDao.getAllProfiles()
        if (existing.isEmpty()) {
            val now = System.currentTimeMillis()
            val guest = UserProfile(
                id = "guest_default",
                displayName = "Guest Candidate",
                avatarIdentifier = "avatar_scholar",
                isGuest = true,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            userProfileDao.upsertProfile(guest.toEntity())
            preferences.setActiveProfileId(guest.id)
            return guest
        }
        val activeId = preferences.activeProfileId.first()
        val active = existing.firstOrNull { it.id == activeId } ?: existing.first()
        preferences.setActiveProfileId(active.id)
        return active.toDomain()
    }

    suspend fun getActiveProfile(): UserProfile {
        val activeId = preferences.activeProfileId.first()
        val found = activeId?.let { userProfileDao.getProfileById(it)?.toDomain() }
        return found ?: ensureDefaultGuestProfile()
    }

    suspend fun switchProfile(profileId: String) {
        val target = userProfileDao.getProfileById(profileId) ?: return
        preferences.setActiveProfileId(target.id)
    }

    suspend fun createProfile(
        displayName: String,
        avatarIdentifier: String = "avatar_scholar",
        pin: String? = null,
        biometricEnabled: Boolean = false,
        isGuest: Boolean = false
    ): ExamOsResult<UserProfile> {
        val count = userProfileDao.getProfileCount()
        if (count >= MAX_LOCAL_PROFILES) {
            return ExamOsResult.Error("Maximum of $MAX_LOCAL_PROFILES local profiles reached on this device.")
        }
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) {
            return ExamOsResult.Error("Display name cannot be empty.")
        }
        val hashed = pin?.takeIf { it.isNotBlank() }?.let { PinHasher.hashPin(it) }
        val now = System.currentTimeMillis()
        val profile = UserProfile(
            id = IdGenerator.newId(),
            displayName = trimmed,
            avatarIdentifier = avatarIdentifier,
            pinHash = hashed?.hashBase64,
            pinSalt = hashed?.saltBase64,
            biometricEnabled = biometricEnabled && hashed != null,
            isGuest = isGuest,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        userProfileDao.upsertProfile(profile.toEntity())
        preferences.setActiveProfileId(profile.id)
        preferences.setOnboardingDone(true)
        return ExamOsResult.Success(profile)
    }

    suspend fun updateProfile(profile: UserProfile) {
        userProfileDao.upsertProfile(profile.copy(updatedAtEpochMs = System.currentTimeMillis()).toEntity())
    }

    suspend fun setPin(profileId: String, newPin: String?, biometricEnabled: Boolean) {
        val existing = userProfileDao.getProfileById(profileId)?.toDomain() ?: return
        val hashed = newPin?.takeIf { it.isNotBlank() }?.let { PinHasher.hashPin(it) }
        val updated = existing.copy(
            pinHash = hashed?.hashBase64,
            pinSalt = hashed?.saltBase64,
            biometricEnabled = if (hashed == null) false else biometricEnabled,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        userProfileDao.upsertProfile(updated.toEntity())
    }

    fun verifyPin(profile: UserProfile, pin: String): Boolean {
        val hash = profile.pinHash ?: return true
        val salt = profile.pinSalt ?: return true
        return PinHasher.verifyPin(pin, hash, salt)
    }

    suspend fun deleteProfile(profileId: String): ExamOsResult<Unit> {
        val all = userProfileDao.getAllProfiles()
        if (all.size <= 1) {
            return ExamOsResult.Error("Cannot delete the last remaining local profile.")
        }
        userProfileDao.deleteProfileById(profileId)
        apiKeyStore.deleteApiKey(profileId)
        val safeId = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        File(context.filesDir, "profiles/$safeId").deleteRecursively()
        val currentActive = preferences.activeProfileId.first()
        if (currentActive == profileId) {
            val next = userProfileDao.getAllProfiles().firstOrNull()
            preferences.setActiveProfileId(next?.id)
        }
        return ExamOsResult.Success(Unit)
    }

    suspend fun markOnboardingDone() {
        preferences.setOnboardingDone(true)
    }
}

@Singleton
class ExamProfileRepository @Inject constructor(
    private val examProfileDao: ExamProfileDao,
    private val assetLoader: ExamProfileAssetLoader,
    private val preferences: ExamOsPreferences
) {
    suspend fun seedBundledProfilesIfNeeded() {
        val bundled = assetLoader.loadBundledProfiles()
        val ids = bundled.map { it.id }
        if (ids.isNotEmpty()) {
            examProfileDao.deleteBuiltInProfilesNotIn(ids)
        }
        examProfileDao.upsertAll(bundled.map { it.toEntity() })
    }

    fun observeTargetExamId(profileId: String): Flow<String?> = preferences.targetExamIdFlow(profileId)

    suspend fun setTargetExamId(profileId: String, examId: String?) {
        preferences.setTargetExamId(profileId, examId)
    }

    fun observeExamProfiles(profileId: String): Flow<List<ExamProfile>> =
        examProfileDao.observeExamProfilesForUser(profileId).map { list -> list.map { it.toDomain() } }

    suspend fun getExamProfiles(profileId: String): List<ExamProfile> =
        examProfileDao.getExamProfilesForUser(profileId).map { it.toDomain() }

    suspend fun getExamProfileById(id: String): ExamProfile? =
        examProfileDao.getById(id)?.toDomain()

    suspend fun saveEditedOrCustomProfile(
        ownerProfileId: String,
        profile: ExamProfile,
        asNewDuplicate: Boolean = false
    ): ExamProfile {
        val now = System.currentTimeMillis()
        val target = if (asNewDuplicate || profile.isBuiltIn) {
            profile.copy(
                id = if (asNewDuplicate || profile.ownerProfileId != ownerProfileId) IdGenerator.newId() else profile.id,
                ownerProfileId = ownerProfileId,
                isBuiltIn = false,
                version = profile.version + 1,
                createdAtEpochMs = if (profile.createdAtEpochMs == 0L) now else profile.createdAtEpochMs,
                updatedAtEpochMs = now
            )
        } else {
            profile.copy(
                ownerProfileId = ownerProfileId,
                version = profile.version + 1,
                updatedAtEpochMs = now
            )
        }
        examProfileDao.upsert(target.toEntity())
        return target
    }

    suspend fun deleteCustomProfile(id: String, ownerProfileId: String) {
        examProfileDao.deleteCustomProfile(id, ownerProfileId)
    }

    fun exportProfileJson(profile: ExamProfile): String = DbJson.json.encodeToString(profile)

    suspend fun importProfileJson(ownerProfileId: String, rawJson: String): ExamOsResult<ExamProfile> {
        return runCatching {
            val decoded = DbJson.json.decodeFromString<ExamProfile>(rawJson)
            val now = System.currentTimeMillis()
            val imported = decoded.copy(
                id = IdGenerator.newId(),
                ownerProfileId = ownerProfileId,
                isBuiltIn = false,
                verificationStatus = if (decoded.verificationStatus == VerificationStatus.OFFICIAL_VERIFIED) {
                    VerificationStatus.USER_VERIFIED
                } else decoded.verificationStatus,
                version = 1,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            examProfileDao.upsert(imported.toEntity())
            imported
        }.fold(
            onSuccess = { ExamOsResult.Success(it) },
            onFailure = { ExamOsResult.Error("Invalid exam profile JSON: ${it.message}", it) }
        )
    }
}

@Singleton
class QuestionBankRepository @Inject constructor(
    private val bankDao: QuestionBankDao,
    private val questionDao: QuestionDao
) {
    fun observeBanks(profileId: String): Flow<List<QuestionBank>> =
        bankDao.observeBanks(profileId).map { it.map { e -> e.toDomain() } }

    suspend fun getBanks(profileId: String): List<QuestionBank> =
        bankDao.getBanks(profileId).map { it.toDomain() }

    suspend fun createBank(
        profileId: String,
        name: String,
        description: String = "",
        targetExamId: String? = null,
        targetExamName: String? = null,
        subject: String? = null
    ): QuestionBank {
        val now = System.currentTimeMillis()
        val bank = QuestionBank(
            id = IdGenerator.newId(),
            profileId = profileId,
            name = name.trim(),
            description = description.trim(),
            targetExamId = targetExamId,
            targetExamName = targetExamName,
            subject = subject,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        bankDao.upsertBank(bank.toEntity())
        return bank
    }

    suspend fun deleteBank(bankId: String, profileId: String) {
        bankDao.deleteBank(bankId, profileId)
    }

    fun observeQuestionsInBank(bankId: String, profileId: String): Flow<List<Question>> =
        questionDao.observeQuestionsByBank(bankId, profileId).map { it.map { e -> e.toDomain() } }

    fun observeAllQuestions(profileId: String): Flow<List<Question>> =
        questionDao.observeAllQuestions(profileId).map { it.map { e -> e.toDomain() } }

    suspend fun getAllQuestions(profileId: String): List<Question> =
        questionDao.getAllQuestions(profileId).map { it.toDomain() }

    suspend fun getQuestionsByBank(bankId: String, profileId: String): List<Question> =
        questionDao.getQuestionsByBank(bankId, profileId).map { it.toDomain() }

    suspend fun saveQuestions(questions: List<Question>) {
        if (questions.isEmpty()) return
        questionDao.upsertQuestions(questions.map { it.toEntity() })
    }

    suspend fun saveQuestion(question: Question) {
        questionDao.upsertQuestion(question.copy(updatedAtEpochMs = System.currentTimeMillis()).toEntity())
    }

    suspend fun deleteQuestion(questionId: String, profileId: String) {
        questionDao.deleteQuestion(questionId, profileId)
    }
}

object TimerReconciler {
    fun compute(
        attempt: ExamAttempt,
        nowEpochMs: Long,
        nowElapsedRealtimeMs: Long
    ): Pair<Long, Long> {
        val deltaSinceHeartbeat = if (nowElapsedRealtimeMs >= attempt.lastHeartbeatElapsedRealtimeMs) {
            nowElapsedRealtimeMs - attempt.lastHeartbeatElapsedRealtimeMs
        } else {
            // Device rebooted (elapsedRealtime reset): reconcile via persisted wall-clock delta
            (nowEpochMs - attempt.lastHeartbeatEpochMs).coerceAtLeast(0L)
        }
        val newAccumulated = attempt.accumulatedActiveMs + deltaSinceHeartbeat.coerceAtLeast(0L)
        val remaining = (attempt.totalDurationMs - newAccumulated).coerceAtLeast(0L)
        return newAccumulated to remaining
    }
}

@Singleton
class ExamAttemptRepository @Inject constructor(
    private val blueprintDao: ExamBlueprintDao,
    private val attemptDao: ExamAttemptDao
) {
    fun observeAttempts(profileId: String): Flow<List<ExamAttempt>> =
        attemptDao.observeAttempts(profileId).map { it.map { e -> e.toDomain() } }

    fun observeActiveAttempt(profileId: String): Flow<ExamAttempt?> =
        attemptDao.observeActiveAttempt(profileId).map { it?.toDomain() }

    suspend fun getAttempt(attemptId: String, profileId: String): ExamAttempt? =
        attemptDao.getAttempt(attemptId, profileId)?.toDomain()

    suspend fun getActiveAttempt(profileId: String): ExamAttempt? =
        attemptDao.getActiveAttempt(profileId)?.toDomain()

    suspend fun hasActiveExamination(profileId: String): Boolean =
        attemptDao.getActiveAttempt(profileId) != null

    suspend fun startNewAttempt(
        blueprint: ExamTestBlueprint,
        selectedQuestions: List<Pair<String, Question>>
    ): ExamAttempt {
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        blueprintDao.upsertBlueprint(blueprint.toEntity())

        val snapshots = selectedQuestions.mapIndexed { idx, (sectionName, q) ->
            val finalQ = if (blueprint.randomizeOptions && q.options.size >= 2) {
                // Option randomization while preserving correctAnswer label mapping
                val origOptions = q.options
                val shuffledTexts = origOptions.map { it.text to it.imagePath }.shuffled()
                val newOptions = origOptions.mapIndexed { oIdx, orig ->
                    orig.copy(text = shuffledTexts[oIdx].first, imagePath = shuffledTexts[oIdx].second)
                }
                val oldTextByLabel = origOptions.associate { it.label.uppercase() to it.text }
                val newLabelByText = newOptions.associate { it.text to it.label }
                val updatedAns = q.correctAnswer?.let { ans ->
                    if (ans.selectedLabels.isNotEmpty()) {
                        val remapped = ans.selectedLabels.mapNotNull { lbl ->
                            val txt = oldTextByLabel[lbl.uppercase()]
                            txt?.let { newLabelByText[it] }
                        }
                        ans.copy(selectedLabels = remapped)
                    } else ans
                }
                q.copy(options = newOptions, correctAnswer = updatedAns)
            } else q

            AttemptQuestionSnapshot(
                orderIndex = idx,
                sectionName = sectionName,
                question = finalQ
            )
        }

        val initialResponses = snapshots.associate { snap ->
            snap.question.id to CandidateResponse(
                questionId = snap.question.id,
                paletteState = if (snap.orderIndex == 0) PaletteState.VISITED_UNANSWERED else PaletteState.NOT_VISITED,
                visitCount = if (snap.orderIndex == 0) 1 else 0,
                updatedAtEpochMs = nowEpoch
            )
        }

        val sectionTimings = if (blueprint.sectionalTimingEnabled) {
            blueprint.examProfileSnapshot.sections.associate { sec ->
                val secDurationMin = sec.durationMinutes ?: (blueprint.durationMinutes / blueprint.examProfileSnapshot.sections.size.coerceAtLeast(1))
                sec.name to (secDurationMin * 60_000L)
            }
        } else emptyMap()

        val attempt = ExamAttempt(
            id = IdGenerator.newId(),
            profileId = blueprint.profileId,
            blueprintId = blueprint.id,
            title = blueprint.title,
            testMode = blueprint.testMode,
            examProfileSnapshot = blueprint.examProfileSnapshot,
            questionSnapshots = snapshots,
            responses = initialResponses,
            status = AttemptStatus.IN_PROGRESS,
            startedAtEpochMs = nowEpoch,
            startedElapsedRealtimeMs = nowElapsed,
            lastHeartbeatEpochMs = nowEpoch,
            lastHeartbeatElapsedRealtimeMs = nowElapsed,
            accumulatedActiveMs = 0L,
            totalDurationMs = blueprint.durationMinutes * 60_000L,
            currentQuestionIndex = 0,
            currentSectionIndex = 0,
            sectionRemainingMs = sectionTimings
        )
        attemptDao.upsertAttempt(attempt.toEntity())
        return attempt
    }

    /**
     * Computes remaining time using persisted monotonic+wall-clock checkpoints.
     * Survives process kill and device restarts cleanly.
     */
    fun computeReconciledTiming(
        attempt: ExamAttempt,
        nowEpochMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): Pair<Long, Long> = TimerReconciler.compute(attempt, nowEpochMs, nowElapsedRealtimeMs)

    suspend fun saveHeartbeatAndState(attempt: ExamAttempt) {
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val (newAccumulated, _) = computeReconciledTiming(attempt, nowEpoch, nowElapsed)
        val updated = attempt.copy(
            accumulatedActiveMs = newAccumulated,
            lastHeartbeatEpochMs = nowEpoch,
            lastHeartbeatElapsedRealtimeMs = nowElapsed
        )
        attemptDao.upsertAttempt(updated.toEntity())
    }

    suspend fun saveAttemptDirect(attempt: ExamAttempt) {
        attemptDao.upsertAttempt(attempt.toEntity())
    }

    suspend fun submitAttempt(attempt: ExamAttempt, autoSubmitted: Boolean): ExamAttempt {
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val (newAccumulated, _) = computeReconciledTiming(attempt, nowEpoch, nowElapsed)
        val finalizedPreScore = attempt.copy(
            status = if (autoSubmitted) AttemptStatus.AUTO_SUBMITTED else AttemptStatus.COMPLETED,
            accumulatedActiveMs = newAccumulated.coerceAtMost(attempt.totalDurationMs),
            lastHeartbeatEpochMs = nowEpoch,
            lastHeartbeatElapsedRealtimeMs = nowElapsed,
            completedAtEpochMs = nowEpoch
        )
        val summary = ScoringEngine.evaluateAttempt(finalizedPreScore)
        val finalized = finalizedPreScore.copy(scoringSummary = summary)
        attemptDao.upsertAttempt(finalized.toEntity())
        return finalized
    }

    suspend fun updateManualGrades(attempt: ExamAttempt, updatedResponses: Map<String, CandidateResponse>): ExamAttempt {
        val updatedAttempt = attempt.copy(responses = updatedResponses)
        val rescored = ScoringEngine.evaluateAttempt(updatedAttempt)
        val saved = updatedAttempt.copy(scoringSummary = rescored)
        attemptDao.upsertAttempt(saved.toEntity())
        return saved
    }

    suspend fun reconcileInProgressAttemptsAfterBoot() {
        val inProgress = attemptDao.getAllInProgressAttempts()
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        for (entity in inProgress) {
            val attempt = entity.toDomain()
            val (accumulated, remaining) = computeReconciledTiming(attempt, nowEpoch, nowElapsed)
            if (remaining <= 0L) {
                submitAttempt(attempt.copy(accumulatedActiveMs = attempt.totalDurationMs), autoSubmitted = true)
            } else {
                val synced = attempt.copy(
                    accumulatedActiveMs = accumulated,
                    lastHeartbeatEpochMs = nowEpoch,
                    lastHeartbeatElapsedRealtimeMs = nowElapsed
                )
                attemptDao.upsertAttempt(synced.toEntity())
            }
        }
    }
}

@Singleton
class ReportRepository @Inject constructor(
    private val reportDao: GeneratedReportDao,
    private val assessmentPdfGenerator: AssessmentPdfGenerator,
    private val performancePdfGenerator: PerformanceAnalysisPdfGenerator
) {
    fun observeReports(profileId: String): Flow<List<GeneratedReportRecord>> =
        reportDao.observeReports(profileId).map { it.map { e -> e.toDomain() } }

    suspend fun generateAssessmentReport(profile: UserProfile, attempt: ExamAttempt): GeneratedReportRecord {
        val file = assessmentPdfGenerator.generate(profile, attempt)
        val record = GeneratedReportRecord(
            id = IdGenerator.newId(),
            profileId = profile.id,
            attemptId = attempt.id,
            reportType = ReportType.ASSESSMENT_REPORT,
            title = "Assessment — ${attempt.title}",
            filePath = file.absolutePath,
            createdAtEpochMs = System.currentTimeMillis()
        )
        reportDao.upsertReport(record.toEntity())
        return record
    }

    suspend fun generatePerformanceReport(
        profile: UserProfile,
        allCompletedAttempts: List<ExamAttempt>,
        focusAttempt: ExamAttempt? = null
    ): GeneratedReportRecord {
        val file = performancePdfGenerator.generate(profile, allCompletedAttempts, focusAttempt)
        val record = GeneratedReportRecord(
            id = IdGenerator.newId(),
            profileId = profile.id,
            attemptId = focusAttempt?.id,
            reportType = ReportType.PERFORMANCE_ANALYSIS_REPORT,
            title = focusAttempt?.let { "Performance Analysis — ${it.title}" } ?: "Overall Performance Analysis",
            filePath = file.absolutePath,
            createdAtEpochMs = System.currentTimeMillis()
        )
        reportDao.upsertReport(record.toEntity())
        return record
    }

    suspend fun deleteReport(record: GeneratedReportRecord) {
        File(record.filePath).delete()
        reportDao.deleteReport(record.id, record.profileId)
    }
}
