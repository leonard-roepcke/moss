package io.github.leonardroepcke.store

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.store.data.StoreRepository
import io.github.leonardroepcke.store.install.Installer
import io.github.leonardroepcke.store.install.UpdateJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class StoreApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val repository by lazy { StoreRepository(this) }
    val installer by lazy { Installer(this, repository) }

    override fun onCreate() {
        super.onCreate()
        UpdateJob.plan(this)
    }
}

val Context.store: StoreApp get() = applicationContext as StoreApp
