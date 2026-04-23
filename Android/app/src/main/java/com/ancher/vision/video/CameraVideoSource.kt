package com.ancher.vision.video

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import com.ancher.vision.camera.CameraConfig
import com.ancher.vision.camera.CameraManager
import com.ancher.vision.camera.VideoFrame
import com.ancher.vision.domain.model.StreamConfig
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CameraVideoSource @Inject constructor(
    private val cameraManager: CameraManager
) : VideoSource {
    override val frames: SharedFlow<VideoFrame> = cameraManager.frameProcessor.frames

    override suspend fun start(
        streamConfig: StreamConfig,
        lifecycleOwner: LifecycleOwner?,
        surfaceProvider: Preview.SurfaceProvider?
    ) {
        requireNotNull(lifecycleOwner) { "LifecycleOwner is required for camera source" }
        cameraManager.start(
            config = CameraConfig(
                resolution = Size(streamConfig.videoWidth, streamConfig.videoHeight),
                fps = streamConfig.videoFps,
                lensFacing = if (streamConfig.useFrontCamera) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
            ),
            lifecycleOwner = lifecycleOwner,
            surfaceProvider = surfaceProvider
        )
    }

    override fun attachPreview(surfaceProvider: Preview.SurfaceProvider) {
        cameraManager.attachPreview(surfaceProvider)
    }

    override fun stop() = cameraManager.stop()
}
