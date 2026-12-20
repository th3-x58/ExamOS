package com.examos.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorker
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.examos.data.importer.TempCleanupWorker
import com.examos.data.repository.ExamAttemptRepository
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class ExamOsApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var profileRepository: ProfileRepository
    @Inject lateinit var examProfileRepository: ExamProfileRepository
    @Inject lateinit var attemptRepository: ExamAttemptRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            profileRepository.ensureDefaultGuestProfile()
            examProfileRepository.seedBundledProfilesIfNeeded()
            attemptRepository.reconcileInProgressAttemptsAfterBoot()
        }
        val cleanupWork = PeriodicWorkRequestBuilder<TempCleanupWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "examos_temp_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            cleanupWork
        )
    }
}

@HiltWorker
class ExamRecoveryWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val attemptRepository: ExamAttemptRepository
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        attemptRepository.reconcileInProgressAttemptsAfterBoot()
        return Result.success()
    }
}

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val req = OneTimeWorkRequestBuilder<ExamRecoveryWorker>().build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
