package com.examos.data.importer

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class TempCleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val importCoordinator: DocumentImportCoordinator
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        importCoordinator.cleanupStaleTempFiles()
        return Result.success()
    }
}
