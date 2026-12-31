package io.github.leonardroepcke.clock

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.clock.data.ClockRepository
import io.github.leonardroepcke.clock.ring.Notices
import io.github.leonardroepcke.clock.ring.Scheduler

class ClockApp : Application() {
    lateinit var repository: ClockRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val scheduler by lazy { Scheduler(this) }
        val notices by lazy { Notices(this) }
        repository = ClockRepository(this) { state ->
            scheduler.plan(state)
            notices.showTimers(state)
        }
        repository.refresh()
    }
}

val Context.clock: ClockRepository get() = (applicationContext as ClockApp).repository
