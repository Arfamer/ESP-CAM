package com.ancher.vision.video

import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import com.ancher.vision.camera.VideoFrame
import com.ancher.vision.domain.model.StreamConfig
import kotlinx.coroutines.flow.SharedFlow

interface VideoSource {
    val frames: SharedFlow<VideoFrame>

    suspend fun start(
        streamConfig: StreamConfig,
        lifecycleOwner: LifecycleOwner? = null,
        surfaceProvider: Preview.SurfaceProvider? = null
    )

    fun attachPreview(surfaceProvider: Preview.SurfaceProvider)

    fun stop()
}
