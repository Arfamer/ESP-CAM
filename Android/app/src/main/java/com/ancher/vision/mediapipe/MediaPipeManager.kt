package com.ancher.vision.mediapipe

import android.content.Context
import com.ancher.vision.camera.FrameProcessor
import com.ancher.vision.domain.model.MediaProcessingMode
import com.ancher.vision.mediapipe.model.DetectionResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates MediaPipe tasks.
 *
 * Collects camera frames from [FrameProcessor.frames] (a SharedFlow) on a
 * background coroutine independently from the WebRTC pipeline — no coupling,
 * no shared mutable state between the two consumers.
 *
 * To add FaceDetector: follow the same pattern as PoseDetector and merge its
 * results flow with poseDetector.results via kotlinx.coroutines.flow.merge().
 */
@Singleton
class MediaPipeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val poseDetector: PoseDetector,
    private val frameProcessor: FrameProcessor
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var frameCollectionJob: Job? = null

    /** Merged stream of all detection results (pose, face, …). */
    val results: SharedFlow<DetectionResult> = poseDetector.results

    fun start(mode: MediaProcessingMode) {
        if (mode == MediaProcessingMode.NONE) return
        stop()

        if (mode == MediaProcessingMode.POSE || mode == MediaProcessingMode.POSE_AND_FACE) {
            poseDetector.initialize(context)
        }

        frameCollectionJob = scope.launch {
            frameProcessor.frames.collect { frame ->
                when (mode) {
                    MediaProcessingMode.POSE,
                    MediaProcessingMode.POSE_AND_FACE ->
                        poseDetector.detect(frame.nv21, frame.width, frame.height, frame.timestampNs)

                    MediaProcessingMode.FACE -> { /* TODO: faceDetector.detect(...) */ }

                    MediaProcessingMode.NONE -> Unit
                }
            }
        }
    }

    fun stop() {
        frameCollectionJob?.cancel()
        frameCollectionJob = null
        poseDetector.release()
    }
}
