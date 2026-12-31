package io.github.leonardroepcke.files

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.files.data.Library
import io.github.leonardroepcke.files.data.Thumbnails
import io.github.leonardroepcke.files.work.IndexJob
import io.github.leonardroepcke.files.work.Jobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FilesApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var library: Library
        private set
    lateinit var jobs: Jobs
        private set
    lateinit var thumbnails: Thumbnails
        private set

    override fun onCreate() {
        super.onCreate()
        library = Library(this, scope)
        jobs = Jobs(this, scope, library)
        thumbnails = Thumbnails(this)
        scope.launch { IndexJob.scheduleOnce(this@FilesApp) }
    }
}

val Context.jobs: Jobs get() = (applicationContext as FilesApp).jobs
