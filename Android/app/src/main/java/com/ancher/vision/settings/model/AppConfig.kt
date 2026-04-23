package com.ancher.vision.settings.model

import com.ancher.vision.domain.model.MediaProcessingMode
import com.ancher.vision.domain.model.VideoSourceType

data class AppConfig(
    // Connection
    val serverAddress: String = "192.168.1.100",
    val signalingPort: Int = 8765,
    val signalingUseHttps: Boolean = true,
    val signalingOfferPath: String = "/offer",
    val maxConnections: Int = 4,

    // Video
    val videoWidth: Int = 1280,
    val videoHeight: Int = 720,
    val videoFps: Int = 30,
    val videoBitrateKbps: Int = 2000,
    val videoSourceType: VideoSourceType = VideoSourceType.CAMERA,
    val videoFilePath: String = "",
    val preferHardwareH264: Boolean = true,

    // MediaPipe
    val enableMediaPipe: Boolean = true,
    val mediaProcessingMode: MediaProcessingMode = MediaProcessingMode.FACE,

    // UI animations
    val animationEngine: AnimationEngine = AnimationEngine.LOTTIE,

    // ICE / STUN (LAN mode works without these)
    val useStun: Boolean = false,
    val stunUrl: String = "stun:stun.l.google.com:19302",

    // TURN (future: for internet / symmetric NAT)
    val useTurn: Boolean = false,
    val turnUrl: String = "",
    val turnUsername: String = "",
    val turnCredential: String = "",

    // Auth (future: token-based signaling auth)
    val authToken: String = "",

    // ESP8266 control
    val espEnabled: Boolean = false,
    val espTrackingEnabled: Boolean = false,
    val espVoiceEnabled: Boolean = true,
    val espHappyEnabled: Boolean = true,
    val espAddress: String = "192.168.4.1",
    val espPort: Int = 80,
    val espBlinkPath: String = "/blink"
)
