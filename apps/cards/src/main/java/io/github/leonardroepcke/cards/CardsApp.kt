package io.github.leonardroepcke.cards

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.cards.data.CardsRepository
import io.github.leonardroepcke.cards.remind.Reminder

class CardsApp : Application() {
    lateinit var repository: CardsRepository
        private set
    lateinit var reminder: Reminder
        private set

    @Volatile var lesson: List<String> = emptyList()

    override fun onCreate() {
        super.onCreate()
        repository = CardsRepository(this)
        reminder = Reminder(this)
    }
}

val Context.cards: CardsApp get() = applicationContext as CardsApp
