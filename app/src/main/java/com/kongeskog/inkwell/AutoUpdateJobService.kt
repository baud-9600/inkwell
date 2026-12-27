package com.kongeskog.inkwell

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lightweight periodic JobService (every 24h on any network, battery not low) that runs when
 * Settings -> Automatic updates is enabled. Cancelled immediately when disabled (default OFF).
 * Note: MediaTek DuraSpeed on MuditaOS may defer screen-off background jobs, so Repo also runs
 * a throttled 12h check when InkWell opens while Automatic updates is enabled.
 */
class AutoUpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        Repo.init(applicationContext)
        if (!Repo.settings.autoUpdate) {
            cancel(applicationContext)
            return false
        }
        work?.cancel()
        work = scope.launch {
            try {
                Repo.runAutoUpdateCycle(force = true)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        work = null
        return true
    }

    companion object {
        private const val JOB_ID = 4102
        private const val PERIOD_MS = 24L * 60L * 60L * 1000L

        fun syncSchedule(context: Context, enabled: Boolean) {
            if (enabled) schedule(context) else cancel(context)
        }

        fun schedule(context: Context) {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (js.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, AutoUpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(PERIOD_MS)
                .setPersisted(false)
                .build()
            js.schedule(info)
        }

        fun cancel(context: Context) {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            js.cancel(JOB_ID)
        }
    }
}
