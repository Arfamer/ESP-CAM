package com.ancher.vision.ui.screen.stream

import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.mediapipe.model.DetectionResult

data class StreamUiState(
    val isStreaming: Boolean = false,
    val isCameraRunning: Boolean = false,
    val isPreviewEnabled: Boolean = true,
    val isSettingsPanelVisible: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val connectionCount: Int = 0,
    val error: String? = null,
    val latestDetection: DetectionResult? = null,
    val emoji: String = "\uD83D\uDE10",
    val emojiLabel: String = "Neutral",
    val latestServerCommand: String = "—",
    val recentServerCommands: List<String> = emptyList(),
    val selectedResolution: String = "1280x720",
    val selectedFps: Int = 30,
    val serverAddress: String = "192.168.1.100",
    val signalingPort: Int = 8765,
    val espEnabled: Boolean = false,
    val espAddress: String = "192.168.4.1",
    val espPort: Int = 80,
    val preferHardwareH264: Boolean = true,
    val videoSourceType: VideoSourceType = VideoSourceType.CAMERA,
    val videoFilePath: String = ""
)
