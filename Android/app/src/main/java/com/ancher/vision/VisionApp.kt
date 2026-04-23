package com.ancher.vision

import android.app.Application
import app.rive.runtime.kotlin.core.Rive
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class VisionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Rive JNI init via Startup may be skipped on some devices/build variants.
        // Explicit init here prevents UnsatisfiedLinkError on first Rive view creation.
        runCatching { Rive.init(this) }
    }
}
