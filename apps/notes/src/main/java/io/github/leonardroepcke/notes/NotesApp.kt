package io.github.leonardroepcke.notes

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.notes.data.FileStore
import io.github.leonardroepcke.notes.data.NotesRepository

class NotesApp : Application() {
    lateinit var notes: NotesRepository
        private set
    lateinit var files: FileStore
        private set

    override fun onCreate() {
        super.onCreate()
        notes = NotesRepository(this)
        files = FileStore(this, notes)
        files.cleanUp()
    }
}

val Context.app: NotesApp get() = applicationContext as NotesApp
