package com.ancher.vision.camera

import androidx.camera.core.ImageProxy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges CameraX ImageAnalysis frames to both the WebRTC and MediaPipe layers.
 * Uses SharedFlow so multiple collectors (WebRtcManager, MediaPipeManager) each
 * receive every frame independently. DROP_OLDEST prevents memory pressure when
 * a consumer is slower than the camera output rate.
 */
data class VideoFrame(
    val width: Int,
    val height: Int,
    /** NV21-encoded YUV data (Y plane first, then interleaved VU). */
    val nv21: ByteArray,
    val rotationDegrees: Int,
    val timestampNs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VideoFrame) return false
        return width == other.width && height == other.height &&
                rotationDegrees == other.rotationDegrees && timestampNs == other.timestampNs
    }

    override fun hashCode(): Int =
        31 * (31 * (31 * width + height) + rotationDegrees) + timestampNs.hashCode()
}

@Singleton
class FrameProcessor @Inject constructor() {

    private val _frames = MutableSharedFlow<VideoFrame>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /** Hot stream: subscribe before camera starts to avoid missing frames. */
    val frames: SharedFlow<VideoFrame> = _frames.asSharedFlow()

    /** Called by CameraX ImageAnalysis on the analysis executor thread. */
    fun process(imageProxy: ImageProxy) {
        runCatching {
            _frames.tryEmit(imageProxy.toVideoFrame())
        }
        imageProxy.close()
    }

    private fun ImageProxy.toVideoFrame(): VideoFrame = VideoFrame(
        width = width,
        height = height,
        nv21 = toNv21(),
        rotationDegrees = imageInfo.rotationDegrees,
        timestampNs = imageInfo.timestamp
    )

    /**
     * Converts YUV_420_888 (CameraX output) to NV21 (Y + interleaved VU).
     * WebRTC and most bitmap conversion APIs consume NV21 natively.
     */
    private fun ImageProxy.toNv21(): ByteArray {
        val yBuffer = planes[0].buffer
        val uBuffer = planes[1].buffer
        val vBuffer = planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        // NV21 is VU interleaved; YUV_420_888 has separate U and V planes
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)
        return nv21
    }
}
