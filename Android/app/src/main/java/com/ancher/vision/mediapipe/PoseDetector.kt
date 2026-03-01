package com.ancher.vision.mediapipe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import com.ancher.vision.mediapipe.model.DetectionResult
import com.ancher.vision.mediapipe.model.NormalizedLandmark
import com.ancher.vision.mediapipe.model.ResultType
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PoseDetector @Inject constructor() {

    private val _results = MutableSharedFlow<DetectionResult>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val results: SharedFlow<DetectionResult> = _results.asSharedFlow()

    private var landmarker: PoseLandmarker? = null

    fun initialize(context: Context) {
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .build()
            )
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setResultListener { result, _ -> onResult(result) }
            .setErrorListener { _ -> Unit }
            .build()

        landmarker = PoseLandmarker.createFromOptions(context, options)
    }

    fun detect(nv21: ByteArray, width: Int, height: Int, timestampNs: Long) {
        landmarker ?: return
        val bitmap = nv21ToBitmap(nv21, width, height) ?: return
        val mpImage = BitmapImageBuilder(bitmap).build()
        landmarker?.detectAsync(mpImage, timestampNs / 1_000_000)
    }

    fun release() {
        landmarker?.close()
        landmarker = null
    }

    private fun onResult(result: PoseLandmarkerResult) {
        val landmarks = result.landmarks().firstOrNull()?.map { lm ->
            NormalizedLandmark(
                x = lm.x(),
                y = lm.y(),
                z = lm.z(),
                visibility = lm.visibility().orElse(1f),
                presence = lm.presence().orElse(1f)
            )
        } ?: return

        _results.tryEmit(
            DetectionResult(result.timestampMs(), landmarks, ResultType.POSE)
        )
    }

    private fun nv21ToBitmap(nv21: ByteArray, width: Int, height: Int): Bitmap? = runCatching {
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, width, height), 80, out)
        val jpegBytes = out.toByteArray()
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
    }.getOrNull()
}
