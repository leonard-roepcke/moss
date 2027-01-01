package io.github.leonardroepcke.write

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.write.data.WriteRepository
import io.github.leonardroepcke.write.engine.GroqEngine

class WriteApp : Application() {
    lateinit var repository: WriteRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = WriteRepository(
            this,
            listOf(
                GroqEngine("groq-large", "openai/gpt-oss-120b", BuildConfig.ENDPOINT),
                GroqEngine("groq-small", "openai/gpt-oss-20b", BuildConfig.ENDPOINT),
            ),
        )
    }
}

val Context.repository: WriteRepository get() = (applicationContext as WriteApp).repository
