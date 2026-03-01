package com.ancher.vision.mediapipe.model

data class DetectionResult(
    val timestampMs: Long,
    val landmarks: List<NormalizedLandmark>,
    val type: ResultType
)

/**
 * Normalized landmark in [0, 1] coordinate space relative to the image.
 * [z] represents depth (smaller = closer to camera).
 * [visibility] and [presence] are confidence scores in [0, 1].
 */
data class NormalizedLandmark(
    val x: Float,
    val y: Float,
    val z: Float,
    val visibility: Float = 1f,
    val presence: Float = 1f
)

enum class ResultType { POSE, FACE }
