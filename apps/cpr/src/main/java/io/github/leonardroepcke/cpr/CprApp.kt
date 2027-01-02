package io.github.leonardroepcke.cpr

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.cpr.beat.Metronome
import io.github.leonardroepcke.cpr.data.SessionStore

class CprApp : Application() {
    lateinit var store: SessionStore
        private set
    lateinit var metronome: Metronome
        private set

    override fun onCreate() {
        super.onCreate()
        store = SessionStore(this)
        metronome = Metronome(this, store)
    }
}

val Context.cpr: CprApp get() = applicationContext as CprApp
