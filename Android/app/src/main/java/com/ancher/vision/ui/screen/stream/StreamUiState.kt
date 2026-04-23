package com.ancher.vision.ui.screen.stream

import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.mediapipe.model.DetectionResult
import com.ancher.vision.settings.model.AnimationEngine

data class StreamUiState(
    val isStreaming: Boolean = false,
    val isCameraRunning: Boolean = false,
    val isPreviewEnabled: Boolean = false,
    val isSettingsPanelVisible: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val connectionCount: Int = 0,
    val error: String? = null,
    val latestDetection: DetectionResult? = null,
    val faceXNormalized: Float? = null,
    val faceYNormalized: Float? = null,
    val faceWidthNormalized: Float? = null,
    val proximityWarning: Boolean = false,
    val emoji: String = "\uD83D\uDE10",
    val emojiLabel: String = "Neutral",
    val latestServerCommand: String = "—",
    val recentServerCommands: List<String> = emptyList(),
    val asrStatus: String = "idle",
    val asrText: String = "",
    val isUserSpeaking: Boolean = false,
    val winkAnimationTick: Long = 0L,
    val surprisedAnimationTick: Long = 0L,
    val llmStatus: String = "idle",
    val llmText: String = "",
    val selectedResolution: String = "1280x720",
    val selectedFps: Int = 30,
    val useFrontCamera: Boolean = false,
    val serverAddress: String = "192.168.1.100",
    val signalingPort: Int = 8765,
    val espEnabled: Boolean = false,
    val espTrackingEnabled: Boolean = false,
    val espVoiceEnabled: Boolean = true,
    val espHappyEnabled: Boolean = true,
    val espAddress: String = "192.168.4.1",
    val espPort: Int = 80,
    val isEspDiscoveryRunning: Boolean = false,
    val espDiscoveryStatus: String = "",
    val preferHardwareH264: Boolean = true,
    val animationEngine: AnimationEngine = AnimationEngine.LOTTIE,
    val videoSourceType: VideoSourceType = VideoSourceType.CAMERA,
    val videoFilePath: String = ""
)
