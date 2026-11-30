package com.thatboringcoder.twosync.worker

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.thatboringcoder.twosync.auth.DriveAuthHelper
import com.thatboringcoder.twosync.data.ConfigRepository
import com.thatboringcoder.twosync.data.SqliteSyncStore
import com.thatboringcoder.twosync.drive.GoogleDriveHttpClient
import com.thatboringcoder.twosync.sync.SafFileSystem
import com.thatboringcoder.twosync.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val account = DriveAuthHelper.getSignedInAccount(applicationContext)
            ?: return@withContext Result.success()

        val configRepo = ConfigRepository(applicationContext)
        configRepo.accountEmail = account.email
        val folders = configRepo.getFolders().filter { it.enabled }
        if (folders.isEmpty()) return@withContext Result.success()

        val store = SqliteSyncStore(applicationContext)
        try {
            val driveClient = GoogleDriveHttpClient {
                DriveAuthHelper.fetchAccessToken(applicationContext)
            }
            val engine = SyncEngine(
                drive = driveClient,
                store = store,
                deviceName = configRepo.deviceName,
                driveRootName = configRepo.driveRootName
            )

            for (folder in folders) {
                val uri = Uri.parse(folder.localUri)
                val fs = SafFileSystem(applicationContext, uri)
                engine.syncFolder(folder, fs) { resolvedId ->
                    configRepo.updateFolder(folder.copy(driveFolderId = resolvedId))
                }
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        } finally {
            store.close()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "2sync_periodic_sync"

        fun schedulePeriodic(context: Context, intervalMinutes: Int = 15, wifiOnly: Boolean = false) {
            val netType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(netType)
                .build()

            val req = PeriodicWorkRequestBuilder<SyncWorker>(
                intervalMinutes.coerceAtLeast(15).toLong(),
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun triggerImmediate(context: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
