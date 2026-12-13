package com.example.device

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.core.os.UserManagerCompat
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class SyncWatchdogJobService : JobService() {
    companion object {
        private const val JOB_ID = 4299
        private const val JOB_ID_RECOVERY = 4300

        fun schedule(context: Context) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val existing = scheduler.getPendingJob(JOB_ID)
                if (existing != null) return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID, component)
                    .setPersisted(true)
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                scheduler.schedule(info)
            } catch (_: Exception) {
            }
        }

        fun scheduleImmediateRecovery(context: Context) {
            try {
                if (!UserManagerCompat.isUserUnlocked(context)) return
                val appCtx = context.applicationContext
                val scheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appCtx, SyncWatchdogJobService::class.java)
                val info = JobInfo.Builder(JOB_ID_RECOVERY, component)
                    .setMinimumLatency(2_500L)
                    .setOverrideDeadline(8_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                scheduler.schedule(info)
            } catch (_: Exception) {
            }
        }

        fun cancel(context: Context) {
            try {
                val scheduler = context.applicationContext
                    .getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                scheduler?.cancel(JOB_ID)
                scheduler?.cancel(JOB_ID_RECOVERY)
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        try {
            if (UserManagerCompat.isUserUnlocked(applicationContext) &&
                Firebase.auth.currentUser != null &&
                !PartnerSyncService.isExplicitlyStopped(applicationContext) &&
                !PartnerSyncService.isRunning()
            ) {
                PartnerSyncService.start(applicationContext)
                PartnerSyncService.restoreLiveNotification(applicationContext)
            }
        } catch (_: Throwable) {
        } finally {
            try {
                jobFinished(params, false)
            } catch (_: Exception) {
            }
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
