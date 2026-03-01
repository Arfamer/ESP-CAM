package com.ancher.vision.video

import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import com.ancher.vision.camera.VideoFrame
import com.ancher.vision.domain.model.StreamConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileVideoSource @Inject constructor() : VideoSource {
    private val _frames = MutableSharedFlow<VideoFrame>(extraBufferCapacity = 8)
    override val frames: SharedFlow<VideoFrame> = _frames.asSharedFlow()

    override suspend fun start(
        streamConfig: StreamConfig,
        lifecycleOwner: LifecycleOwner?,
        surfaceProvider: Preview.SurfaceProvider?
    ) {
        require(streamConfig.videoFilePath.isNotBlank()) {
            "videoFilePath must be set when VIDEO_FILE source is selected"
        }
        // TODO: decode file frames and emit to `_frames`.
    }

    override fun attachPreview(surfaceProvider: Preview.SurfaceProvider) = Unit

    override fun stop() = Unit
}
