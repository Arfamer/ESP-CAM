package com.ancher.vision.ui.screen.stream

import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ancher.vision.domain.model.IceConfig
import com.ancher.vision.domain.model.PeerInfo
import com.ancher.vision.domain.model.StreamConfig
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.domain.repository.SettingsRepository
import com.ancher.vision.domain.usecase.StartStreamUseCase
import com.ancher.vision.domain.usecase.StopStreamUseCase
import com.ancher.vision.mediapipe.MediaPipeManager
import com.ancher.vision.mediapipe.model.ResultType
import com.ancher.vision.settings.model.AppConfig
import com.ancher.vision.video.VideoSourceRouter
import com.ancher.vision.webrtc.WebRtcCodecConfig
import com.ancher.vision.webrtc.WebRtcManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

@HiltViewModel
class StreamViewModel @Inject constructor(
    private val videoSourceRouter: VideoSourceRouter,
    private val webRtcManager: WebRtcManager,
    private val mediaPipeManager: MediaPipeManager,
    private val startStreamUseCase: StartStreamUseCase,
    private val stopStreamUseCase: StopStreamUseCase,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(StreamUiState())
    val uiState: StateFlow<StreamUiState> = _uiState.asStateFlow()
    private var latestEmojiCandidate: Pair<String, String> = "\uD83D\uDE10" to "Neutral"
    private var emojiDebounceJob: Job? = null
    private var serverAddressUpdateJob: Job? = null
    private var hasServerEmotionSignal: Boolean = false
    private var lastEmotionWasHappy: Boolean = false
    private val espHttpClient = OkHttpClient()

    init {
        viewModelScope.launch {
            settingsRepository.config.collect { cfg ->
                _uiState.update {
                    it.copy(
                        serverAddress = cfg.serverAddress,
                        selectedResolution = "${cfg.videoWidth}x${cfg.videoHeight}",
                        selectedFps = cfg.videoFps,
                        signalingPort = cfg.signalingPort,
                        espEnabled = cfg.espEnabled,
                        espAddress = cfg.espAddress,
                        espPort = cfg.espPort,
                        preferHardwareH264 = cfg.preferHardwareH264,
                        videoSourceType = cfg.videoSourceType,
                        videoFilePath = cfg.videoFilePath
                    )
                }
            }
        }
        viewModelScope.launch {
            webRtcManager.connectionStates.collect { states ->
                _uiState.update { it.copy(connectionCount = states.size) }
            }
        }
        viewModelScope.launch {
            webRtcManager.controlMessages.collect { message ->
                val command = message.trim().ifBlank { "unknown" }
                hasServerEmotionSignal = true
                latestEmojiCandidate = mapServerEmotionToUi(command)
                val isHappyNow = command.equals("happy", ignoreCase = true)
                if (isHappyNow && !lastEmotionWasHappy) {
                    sendEspBlinkOnHappy()
                }
                lastEmotionWasHappy = isHappyNow
                _uiState.update { state ->
                    val updated = (listOf(command) + state.recentServerCommands).take(5)
                    state.copy(
                        latestServerCommand = command,
                        recentServerCommands = updated
                    )
                }
            }
        }
        viewModelScope.launch {
            mediaPipeManager.results.collect { result ->
                _uiState.update { it.copy(latestDetection = result) }
                if (!hasServerEmotionSignal) {
                    latestEmojiCandidate = when (result.type) {
                        ResultType.FACE -> "\uD83D\uDE10" to "Neutral"
                        ResultType.POSE -> "\uD83D\uDC4B" to "Wave"
                    }
                }
            }
        }
        startEmojiDebounceLoop()
    }

    fun onPermissionGranted() {
        _uiState.update { it.copy(hasCameraPermission = true) }
    }

    fun togglePreview() {
        _uiState.update { it.copy(isPreviewEnabled = !it.isPreviewEnabled) }
    }

    fun toggleSettingsPanel() {
        _uiState.update { it.copy(isSettingsPanelVisible = !it.isSettingsPanelVisible) }
    }

    fun setVideoSourceType(type: VideoSourceType, lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            val updated = cfg.copy(videoSourceType = type)
            settingsRepository.updateConfig(updated)
            applyRuntimeVideoConfig(lifecycleOwner)
        }
    }

    fun setResolution(value: String, lifecycleOwner: LifecycleOwner) {
        val parts = value.split("x")
        if (parts.size != 2) return
        val width = parts[0].toIntOrNull() ?: return
        val height = parts[1].toIntOrNull() ?: return
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(videoWidth = width, videoHeight = height))
            applyRuntimeVideoConfig(lifecycleOwner)
        }
    }

    fun setFps(value: Int, lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(videoFps = value))
            applyRuntimeVideoConfig(lifecycleOwner)
        }
    }

    fun setHardwareEncoding(enabled: Boolean, lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(preferHardwareH264 = enabled))
            applyRuntimeVideoConfig(lifecycleOwner)
        }
    }

    fun setSignalingPort(value: Int) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(signalingPort = value))
        }
    }

    fun setServerAddress(value: String) {
        val normalized = value.trim()
        _uiState.update { it.copy(serverAddress = normalized) }
        serverAddressUpdateJob?.cancel()
        serverAddressUpdateJob = viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(serverAddress = normalized))
        }
    }

    fun setEspEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espEnabled = enabled))
        }
    }

    fun setEspAddress(value: String) {
        val normalized = value.trim()
        _uiState.update { it.copy(espAddress = normalized) }
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espAddress = normalized))
        }
    }

    fun setEspPort(value: Int) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espPort = value))
        }
    }

    fun setVideoFilePath(path: String, lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(videoFilePath = path))
            applyRuntimeVideoConfig(lifecycleOwner)
        }
    }

    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider? = null
    ) {
        viewModelScope.launch {
            val cfg = getValidatedConfigForVideoSource()
            val streamConfig = cfg.toStreamConfig()
            runCatching {
                videoSourceRouter.start(
                    streamConfig = streamConfig,
                    lifecycleOwner = lifecycleOwner,
                    surfaceProvider = surfaceProvider
                )
            }.onSuccess {
                if (cfg.enableMediaPipe) {
                    mediaPipeManager.start(cfg.mediaProcessingMode)
                }
                _uiState.update { it.copy(isCameraRunning = true, error = null) }
            }.onFailure { e ->
                _uiState.update { it.copy(isCameraRunning = false, error = e.message) }
            }
        }
    }

    fun attachPreview(surfaceProvider: Preview.SurfaceProvider) {
        videoSourceRouter.attachPreview(surfaceProvider)
    }

    fun startStream(lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = getValidatedConfigForVideoSource()
            webRtcManager.initialize(
                codecConfig = WebRtcCodecConfig(preferHardwareH264 = cfg.preferHardwareH264)
            )
            val streamConfig = cfg.toStreamConfig()
            runCatching {
                videoSourceRouter.start(
                    streamConfig = streamConfig,
                    lifecycleOwner = lifecycleOwner
                )
            }.onSuccess {
                if (cfg.enableMediaPipe) {
                    mediaPipeManager.start(cfg.mediaProcessingMode)
                }
                startStreamUseCase(
                    peerId = cfg.serverAddress,
                    peerInfo = cfg.toPeerInfo(),
                    config = streamConfig
                ).onSuccess {
                    _uiState.update { it.copy(isStreaming = true, error = null) }
                }.onFailure { e ->
                    _uiState.update { it.copy(error = e.message) }
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isStreaming = false, error = e.message) }
            }
        }
    }

    fun stopStream() {
        viewModelScope.launch {
            stopStreamUseCase.stopAll()
            mediaPipeManager.stop()
            videoSourceRouter.stop()
            _uiState.update {
                it.copy(
                    isStreaming = false,
                    isCameraRunning = false,
                    connectionCount = 0,
                    latestServerCommand = "—",
                    recentServerCommands = emptyList()
                )
            }
            hasServerEmotionSignal = false
            latestEmojiCandidate = "\uD83D\uDE10" to "Neutral"
            lastEmotionWasHappy = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        emojiDebounceJob?.cancel()
        videoSourceRouter.release()
        webRtcManager.release()
    }

    // ── Mapping helpers ───────────────────────────────────────────────────────

    private fun AppConfig.toPeerInfo() = PeerInfo(
        hostAddress = serverAddress,
        signalingPort = signalingPort,
        useHttpsOffer = signalingUseHttps,
        offerPath = signalingOfferPath,
        authToken = authToken,
        iceConfig = when {
            useTurn -> IceConfig.WithTurn(
                stunUrls = listOf(stunUrl),
                turnUrl = turnUrl,
                username = turnUsername,
                credential = turnCredential
            )
            useStun -> IceConfig.WithStun(listOf(stunUrl))
            else    -> IceConfig.LocalOnly
        }
    )

    private fun AppConfig.toStreamConfig() = StreamConfig(
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        videoFps = videoFps,
        videoBitrateKbps = videoBitrateKbps,
        videoSourceType = videoSourceType,
        videoFilePath = videoFilePath,
        enableMediaPipe = enableMediaPipe,
        mediaProcessingMode = mediaProcessingMode
    )

    /**
     * Re-applies source and encoder settings without leaving the stream screen.
     * Can be triggered from UI after changing width/height/FPS/bitrate/H.264 mode.
     */
    fun applyRuntimeVideoConfig(lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val cfg = getValidatedConfigForVideoSource()
            val streamConfig = cfg.toStreamConfig()
            runCatching {
                videoSourceRouter.start(streamConfig = streamConfig, lifecycleOwner = lifecycleOwner)
            }.onSuccess {
                webRtcManager.updateActiveStreamConfig(streamConfig)
                _uiState.update { it.copy(isCameraRunning = true, error = null) }
            }.onFailure { e ->
                _uiState.update { it.copy(isCameraRunning = false, error = e.message) }
            }
        }
    }

    private suspend fun getValidatedConfigForVideoSource(): AppConfig {
        val cfg = settingsRepository.getConfig()
        if (cfg.videoSourceType == VideoSourceType.VIDEO_FILE && cfg.videoFilePath.isBlank()) {
            val fixed = cfg.copy(videoSourceType = VideoSourceType.CAMERA)
            settingsRepository.updateConfig(fixed)
            _uiState.update {
                it.copy(
                    videoSourceType = VideoSourceType.CAMERA,
                    error = "Video file source selected, but no file path set. Switched to camera."
                )
            }
            return fixed
        }
        return cfg
    }

    private fun startEmojiDebounceLoop() {
        emojiDebounceJob?.cancel()
        emojiDebounceJob = viewModelScope.launch {
            while (true) {
                val candidate = latestEmojiCandidate
                _uiState.update {
                    it.copy(
                        emoji = candidate.first,
                        emojiLabel = candidate.second
                    )
                }
                delay(500) // 2 Hz
            }
        }
    }

    private fun mapServerEmotionToUi(command: String): Pair<String, String> {
        return when (command.trim().lowercase()) {
            "happy", "happiness", "joy" -> "\uD83D\uDE04" to "Happy"
            "sad", "sadness" -> "\uD83D\uDE22" to "Sad"
            "angry", "anger" -> "\uD83D\uDE20" to "Angry"
            "surprise", "surprised" -> "\uD83D\uDE2E" to "Surprised"
            "fear", "fearful" -> "\uD83D\uDE28" to "Fear"
            "disgust", "disgusted" -> "\uD83E\uDD22" to "Disgust"
            "contempt" -> "\uD83D\uDE12" to "Contempt"
            "neutral", "unknown", "" -> "\uD83D\uDE10" to "Neutral"
            else -> "\uD83D\uDE10" to "Neutral"
        }
    }

    private fun sendEspBlinkOnHappy() {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            if (!cfg.espEnabled || cfg.espAddress.isBlank()) return@launch
            val normalizedPath = if (cfg.espBlinkPath.startsWith("/")) cfg.espBlinkPath else "/${cfg.espBlinkPath}"
            val url = "http://${cfg.espAddress}:${cfg.espPort}$normalizedPath"
            runCatching {
                withContext(Dispatchers.IO) {
                    val request = Request.Builder().url(url).get().build()
                    espHttpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("ESP request failed: ${response.code}")
                        }
                    }
                }
            }.onFailure { e ->
                _uiState.update { it.copy(error = "ESP error: ${e.message}") }
            }
        }
    }
}
