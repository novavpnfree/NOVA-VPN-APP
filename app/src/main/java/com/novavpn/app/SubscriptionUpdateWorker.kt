package com.novavpn.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class SubscriptionUpdateWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return runCatching {
            val snapshot = SubscriptionRepository.refresh(applicationContext)
            if (snapshot.nodes.isEmpty()) Result.retry() else Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}
