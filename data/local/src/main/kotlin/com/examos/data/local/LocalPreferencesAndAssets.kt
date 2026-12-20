package com.examos.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.examos.core.model.ExamProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "examos_prefs")

@Singleton
class ExamOsPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val activeProfileIdKey = stringPreferencesKey("active_profile_id")
    private val onboardingDoneKey = booleanPreferencesKey("onboarding_done")
    private val darkModeOverrideKey = stringPreferencesKey("dark_mode_override") // SYSTEM, LIGHT, DARK

    val activeProfileId: Flow<String?> = context.dataStore.data.map { it[activeProfileIdKey] }
    val onboardingDone: Flow<Boolean> = context.dataStore.data.map { it[onboardingDoneKey] ?: false }
    val darkModeOverride: Flow<String> = context.dataStore.data.map { it[darkModeOverrideKey] ?: "SYSTEM" }

    fun targetExamIdFlow(profileId: String): Flow<String?> {
        val key = stringPreferencesKey("target_exam_$profileId")
        return context.dataStore.data.map { it[key] }
    }

    suspend fun setTargetExamId(profileId: String, examId: String?) {
        val key = stringPreferencesKey("target_exam_$profileId")
        context.dataStore.edit { prefs ->
            if (examId == null) prefs.remove(key)
            else prefs[key] = examId
        }
    }

    suspend fun setActiveProfileId(profileId: String?) {
        context.dataStore.edit { prefs ->
            if (profileId == null) prefs.remove(activeProfileIdKey)
            else prefs[activeProfileIdKey] = profileId
        }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        context.dataStore.edit { it[onboardingDoneKey] = done }
    }

    suspend fun setDarkModeOverride(mode: String) {
        context.dataStore.edit { it[darkModeOverrideKey] = mode }
    }
}

@Serializable
private data class ExamProfileManifest(
    val count: Int,
    val files: List<String>
)

@Singleton
class ExamProfileAssetLoader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun loadBundledProfiles(): List<ExamProfile> = withContext(Dispatchers.IO) {
        val manifestText = context.assets.open("exam_profiles/manifest.json")
            .bufferedReader()
            .use { it.readText() }
        val manifest = json.decodeFromString<ExamProfileManifest>(manifestText)
        manifest.files.map { relPath ->
            val content = context.assets.open("exam_profiles/$relPath")
                .bufferedReader()
                .use { it.readText() }
            json.decodeFromString<ExamProfile>(content)
        }
    }
}
