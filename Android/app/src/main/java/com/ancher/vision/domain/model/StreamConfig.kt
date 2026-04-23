package com.ancher.vision.domain.model

data class StreamConfig(
    val videoWidth: Int = 1280,
    val videoHeight: Int = 720,
    val videoFps: Int = 30,
    val videoBitrateKbps: Int = 2000,
    val useFrontCamera: Boolean = false,
    val videoSourceType: VideoSourceType = VideoSourceType.CAMERA,
    val videoFilePath: String = "",
    val enableAudio: Boolean = false,
    val enableMediaPipe: Boolean = false,
    val mediaProcessingMode: MediaProcessingMode = MediaProcessingMode.NONE
)

enum class MediaProcessingMode {
    NONE, POSE, FACE, POSE_AND_FACE
}

enum class VideoSourceType {
    CAMERA,
    VIDEO_FILE
}
