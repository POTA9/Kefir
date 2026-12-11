package com.kefir.messenger

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class KefirKeepAliveJobService : JobService() {

    companion object {
        private const val JOB_ID = 4041

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val component = ComponentName(context, KefirKeepAliveJobService::class.java)
            val jobInfo = JobInfo.Builder(JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            try {
                scheduler.schedule(jobInfo)
            } catch (_: Exception) {
            }
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            try {
                scheduler.cancel(JOB_ID)
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        if (AppPrefs.isBackgroundEnabled(this) && AppPrefs.getRooms(this).isNotEmpty()) {
            try {
                val intent = Intent(this, KefirBackgroundService::class.java).apply {
                    action = KefirBackgroundService.ACTION_SYNC_ROOMS
                }
                ContextCompat.startForegroundService(this, intent)
            } catch (_: Exception) {
            }
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
