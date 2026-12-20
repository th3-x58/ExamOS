package com.examos.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.examos.core.design.ExamOsTheme
import com.examos.data.local.ExamOsPreferences
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import com.examos.feature.ai_analysis.AiAnalysisScreen
import com.examos.feature.analytics.AnalyticsDashboardScreen
import com.examos.feature.assessment.AssessmentScreen
import com.examos.feature.dashboard.DashboardScreen
import com.examos.feature.exam_builder.ExamBuilderScreen
import com.examos.feature.exam_catalogue.ExamCatalogueScreen
import com.examos.feature.exam_catalogue.TargetExamSelectionScreen
import com.examos.feature.exam_engine.ExamSimulatorScreen
import com.examos.feature.onboarding.OnboardingAndProfilesScreen
import com.examos.feature.question_banks.QuestionBanksScreen
import com.examos.feature.settings.ReportsHistoryScreen
import com.examos.feature.settings.SettingsAndReportsScreen
import dagger.hilt.android.AndroidEntryPoint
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

data class BootstrapState(
    val ready: Boolean = false,
    val startInOnboarding: Boolean = true,
    val hasTargetExam: Boolean = false,
    val darkModeOverride: String = "SYSTEM"
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AppBootstrapViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val examProfileRepository: ExamProfileRepository,
    preferences: ExamOsPreferences
) : ViewModel() {

    private val seededFlow = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            profileRepository.ensureDefaultGuestProfile()
            examProfileRepository.seedBundledProfilesIfNeeded()
            seededFlow.value = true
        }
    }

    private val targetExamFlow = profileRepository.activeProfileIdFlow.flatMapLatest { pid ->
        if (pid.isNullOrBlank()) flowOf(null)
        else examProfileRepository.observeTargetExamId(pid)
    }

    val state: StateFlow<BootstrapState> = combine(
        seededFlow,
        profileRepository.onboardingDoneFlow,
        profileRepository.activeProfileIdFlow,
        profileRepository.profilesFlow,
        combine(targetExamFlow, preferences.darkModeOverride) { t, d -> t to d }
    ) { seeded, onboardingDone, activeId, profiles, (targetExamId, darkMode) ->
        val active = profiles.firstOrNull { it.id == activeId }
        val requiresLockOrOnboarding = !onboardingDone || (active?.hasPin == true)
        BootstrapState(
            ready = seeded,
            startInOnboarding = requiresLockOrOnboarding,
            hasTargetExam = !targetExamId.isNullOrBlank(),
            darkModeOverride = darkMode
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BootstrapState())
}

object Routes {
    const val ONBOARDING = "onboarding"
    const val TARGET_EXAM = "target_exam"
    const val DASHBOARD = "dashboard"
    const val EXAM_CATALOGUE = "exam_catalogue"
    const val QUESTION_BANKS = "question_banks"
    const val EXAM_BUILDER = "exam_builder"
    const val EXAM_ENGINE = "exam_engine/{attemptId}"
    const val ASSESSMENT = "assessment/{attemptId}"
    const val ANALYTICS = "analytics"
    const val REPORTS_HISTORY = "reports_history"
    const val AI_ANALYSIS = "ai_analysis"
    const val SETTINGS = "settings"

    fun examEngine(attemptId: String) = "exam_engine/$attemptId"
    fun assessment(attemptId: String) = "assessment/$attemptId"
}

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ExamOsRoot()
        }
    }
}

@Composable
fun ExamOsRoot(bootstrapViewModel: AppBootstrapViewModel = hiltViewModel()) {
    val boot by bootstrapViewModel.state.collectAsStateWithLifecycle()
    val dark = when (boot.darkModeOverride) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }

    ExamOsTheme(darkTheme = dark) {
        if (!boot.ready) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@ExamOsTheme
        }

        val navController = rememberNavController()
        val startDestination = when {
            boot.startInOnboarding -> Routes.ONBOARDING
            !boot.hasTargetExam -> Routes.TARGET_EXAM
            else -> Routes.DASHBOARD
        }

        NavHost(navController = navController, startDestination = startDestination) {
            // 1. Login / Profile Select
            composable(Routes.ONBOARDING) {
                OnboardingAndProfilesScreen(
                    onProfileUnlocked = { hasTarget ->
                        val next = if (hasTarget) Routes.DASHBOARD else Routes.TARGET_EXAM
                        navController.navigate(next) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                    }
                )
            }
            // 2. Choose Target Exam (NEET PG, INI-CET, FMGE, Customize Pattern)
            composable(Routes.TARGET_EXAM) {
                val canGoBack = navController.previousBackStackEntry != null
                TargetExamSelectionScreen(
                    canNavigateBack = canGoBack,
                    onBack = { navController.popBackStack() },
                    onTargetSelected = {
                        navController.navigate(Routes.DASHBOARD) {
                            popUpTo(Routes.TARGET_EXAM) { inclusive = true }
                        }
                    }
                )
            }
            // 3. Main Page with 6 Key Tabs
            composable(Routes.DASHBOARD) {
                DashboardScreen(
                    onSwitchProfile = { navController.navigate(Routes.ONBOARDING) },
                    onChangeTargetExam = { navController.navigate(Routes.TARGET_EXAM) },
                    onOpenUploadQuestionBank = { navController.navigate(Routes.QUESTION_BANKS) },
                    onOpenBuildTest = { navController.navigate(Routes.EXAM_BUILDER) },
                    onOpenExamPattern = { navController.navigate(Routes.EXAM_CATALOGUE) },
                    onOpenAnalytics = { navController.navigate(Routes.ANALYTICS) },
                    onOpenReportsHistory = { navController.navigate(Routes.REPORTS_HISTORY) },
                    onOpenSettingsAndAi = { navController.navigate(Routes.SETTINGS) },
                    onResumeExam = { attemptId -> navController.navigate(Routes.examEngine(attemptId)) }
                )
            }
            composable(Routes.EXAM_CATALOGUE) {
                ExamCatalogueScreen(
                    onBack = { navController.popBackStack() },
                    onTargetChanged = { navController.popBackStack() }
                )
            }
            composable(Routes.QUESTION_BANKS) {
                QuestionBanksScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.EXAM_BUILDER) {
                ExamBuilderScreen(
                    onBack = { navController.popBackStack() },
                    onOpenUploadBank = {
                        navController.navigate(Routes.QUESTION_BANKS)
                    },
                    onTestStarted = { attemptId ->
                        navController.navigate(Routes.examEngine(attemptId)) {
                            popUpTo(Routes.EXAM_BUILDER) { inclusive = true }
                        }
                    }
                )
            }
            composable(
                route = Routes.EXAM_ENGINE,
                arguments = listOf(navArgument("attemptId") { type = NavType.StringType })
            ) { backStackEntry ->
                val attemptId = backStackEntry.arguments?.getString("attemptId").orEmpty()
                ExamSimulatorScreen(
                    attemptId = attemptId,
                    onCompleted = { doneId ->
                        navController.navigate(Routes.assessment(doneId)) {
                            popUpTo(Routes.DASHBOARD)
                        }
                    },
                    onExitToDashboard = {
                        navController.popBackStack(Routes.DASHBOARD, inclusive = false)
                    }
                )
            }
            composable(
                route = Routes.ASSESSMENT,
                arguments = listOf(navArgument("attemptId") { type = NavType.StringType })
            ) { backStackEntry ->
                val attemptId = backStackEntry.arguments?.getString("attemptId").orEmpty()
                AssessmentScreen(
                    attemptId = attemptId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.ANALYTICS) {
                AnalyticsDashboardScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAttempt = { id -> navController.navigate(Routes.assessment(id)) }
                )
            }
            composable(Routes.REPORTS_HISTORY) {
                ReportsHistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAttemptAssessment = { id -> navController.navigate(Routes.assessment(id)) }
                )
            }
            composable(Routes.AI_ANALYSIS) {
                AiAnalysisScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SETTINGS) {
                SettingsAndReportsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAiAdvisor = { navController.navigate(Routes.AI_ANALYSIS) }
                )
            }
        }
    }
}
