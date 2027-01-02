package io.github.leonardroepcke.files.work

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore
import io.github.leonardroepcke.files.FilesApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private const val JOB = 1

class IndexJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(parameters: JobParameters): Boolean {
        val app = application as FilesApp
        scope.launch {
            app.library.updateAndSave()
            app.thumbnails.trim()
            schedule(app)
            jobFinished(parameters, false)
        }
        return true
    }

    override fun onStopJob(parameters: JobParameters): Boolean {
        scope.cancel()
        schedule(this)
        return false
    }

    companion object {
        fun scheduleOnce(context: Context) {
            if (context.getSystemService(JobScheduler::class.java).getPendingJob(JOB) == null) schedule(context)
        }

        private fun schedule(context: Context) {
            val media = JobInfo.TriggerContentUri(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
            )
            val job = JobInfo.Builder(JOB, ComponentName(context, IndexJob::class.java))
                .addTriggerContentUri(media)
                .setTriggerContentUpdateDelay(TimeUnit.SECONDS.toMillis(30))
                .setTriggerContentMaxDelay(TimeUnit.MINUTES.toMillis(10))
                .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}
