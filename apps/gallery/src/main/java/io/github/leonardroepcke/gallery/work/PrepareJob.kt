package io.github.leonardroepcke.gallery.work

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import io.github.leonardroepcke.gallery.gallery
import io.github.leonardroepcke.gallery.image.Scratch
import kotlin.concurrent.thread

private const val CHARGING_JOB = 1
private const val NEW_PICTURE_JOB = 2
private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
private const val AT_ONCE_ON_BATTERY = 100

fun planPreparation(context: Context) {
    val scheduler = context.getSystemService(JobScheduler::class.java)
    val component = ComponentName(context, PrepareJob::class.java)
    if (scheduler.getPendingJob(CHARGING_JOB) == null) {
        scheduler.schedule(JobInfo.Builder(CHARGING_JOB, component).setRequiresCharging(true).setPeriodic(DAY_MILLIS).setPersisted(true).build())
    }
    if (scheduler.getPendingJob(NEW_PICTURE_JOB) == null) planNewPictures(scheduler, component)
}

private fun planNewPictures(scheduler: JobScheduler, component: ComponentName) {
    val flag = JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
    scheduler.schedule(
        JobInfo.Builder(NEW_PICTURE_JOB, component)
            .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, flag))
            .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, flag))
            .setTriggerContentUpdateDelay(2_000)
            .setTriggerContentMaxDelay(30_000)
            .build(),
    )
}

class PrepareJob : JobService() {
    @Volatile
    private var stopped = false

    override fun onStartJob(parameters: JobParameters): Boolean {
        stopped = false
        val limit = if (parameters.jobId == CHARGING_JOB) Int.MAX_VALUE else AT_ONCE_ON_BATTERY
        thread(name = "prepare") {
            prepare(limit)
            jobFinished(parameters, false)
            if (parameters.jobId == NEW_PICTURE_JOB && !stopped) {
                planNewPictures(getSystemService(JobScheduler::class.java), ComponentName(this, PrepareJob::class.java))
            }
        }
        return true
    }

    override fun onStopJob(parameters: JobParameters): Boolean {
        stopped = true
        return true
    }

    private fun prepare(limit: Int) {
        val scratch = Scratch()
        val missing = runCatching { gallery.missing() }.getOrDefault(emptyList())
        val start = SystemClock.elapsedRealtime()
        val made = missing.asSequence().take(limit).takeWhile { !stopped }.count { gallery.thumbs.make(it, 0, scratch) }
        Log.i("Gallery", "Prepared $made of ${missing.size} pictures in ${SystemClock.elapsedRealtime() - start} ms")
    }
}
