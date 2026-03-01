package com.ancher.vision.video

import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import com.ancher.vision.camera.VideoFrame
import com.ancher.vision.domain.model.StreamConfig
import com.ancher.vision.domain.model.VideoSourceType
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoSourceRouter @Inject constructor(
    private val cameraSource: CameraVideoSource,
    private val fileSource: FileVideoSource
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var activeSource: VideoSource? = null
    private var relayJob = scope.launch { }

    private val _frames = MutableSharedFlow<VideoFrame>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val frames: SharedFlow<VideoFrame> = _frames.asSharedFlow()

    suspend fun start(
        streamConfig: StreamConfig,
        lifecycleOwner: LifecycleOwner? = null,
        surfaceProvider: Preview.SurfaceProvider? = null
    ) {
        stop()
        activeSource = when (streamConfig.videoSourceType) {
            VideoSourceType.CAMERA -> cameraSource
            VideoSourceType.VIDEO_FILE -> fileSource
        }
        activeSource?.start(streamConfig, lifecycleOwner, surfaceProvider)
        relayJob = scope.launch {
            activeSource?.frames?.collectLatest { _frames.emit(it) }
        }
    }

    fun attachPreview(surfaceProvider: Preview.SurfaceProvider) {
        activeSource?.attachPreview(surfaceProvider)
    }

    fun stop() {
        relayJob.cancel()
        activeSource?.stop()
        activeSource = null
    }

    fun release() {
        stop()
        scope.cancel()
    }
}
