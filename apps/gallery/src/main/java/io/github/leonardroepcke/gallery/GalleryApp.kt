package io.github.leonardroepcke.gallery

import android.app.Application
import android.content.Context
import io.github.leonardroepcke.gallery.work.planPreparation

class GalleryApp : Application() {
    lateinit var gallery: Gallery
        private set

    override fun onCreate() {
        super.onCreate()
        gallery = Gallery(this)
        planPreparation(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) gallery.trim()
    }
}

val Context.gallery: Gallery get() = (applicationContext as GalleryApp).gallery
