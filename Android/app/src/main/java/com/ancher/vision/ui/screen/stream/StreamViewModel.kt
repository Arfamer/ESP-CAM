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
import com.ancher.vision.settings.model.AnimationEngine
import com.ancher.vision.video.VideoSourceRouter
import com.ancher.vision.webrtc.WebRtcCodecConfig
import com.ancher.vision.webrtc.WebRtcManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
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
    private enum class EspCommandSource {
        TRACKING,
        VOICE,
        HAPPY
    }

    private enum class EspTrackingState {
        NO_FACE,
        CENTER,
        LEFT,
        RIGHT
    }

    companion object {
        private const val ASR_DISPLAY_LIMIT = 200
        private const val ASR_TRIM_CHUNK = 100
        private const val SERVER_FACE_STICKY_MS = 300L
        private const val ESP_TRACKING_FACE_TIMEOUT_MS = 600L
        private const val ESP_TRACKING_CENTER_ENTER_LEFT = 0.42f
        private const val ESP_TRACKING_CENTER_ENTER_RIGHT = 0.58f
        private const val ESP_TRACKING_CENTER_EXIT_LEFT = 0.38f
        private const val ESP_TRACKING_CENTER_EXIT_RIGHT = 0.62f
        private const val ESP_TRACKING_SMOOTH_ALPHA = 0.22f
        private const val ESP_TRACKING_LEFT_INTERVAL_MS = 500L
        private const val ESP_TRACKING_RIGHT_INTERVAL_MS = 1000L
        private const val ESP_HTTP_CONNECT_TIMEOUT_MS = 800L
        private const val ESP_HTTP_READ_TIMEOUT_MS = 800L
        private const val ESP_HTTP_CALL_TIMEOUT_MS = 1200L
        private const val ESP_DISCOVERY_CONNECT_TIMEOUT_MS = 250L
        private const val ESP_DISCOVERY_READ_TIMEOUT_MS = 350L
        private const val ESP_DISCOVERY_CALL_TIMEOUT_MS = 500L
        private const val ESP_DISCOVERY_CONCURRENCY = 32
    }

    private val _uiState = MutableStateFlow(StreamUiState())
    val uiState: StateFlow<StreamUiState> = _uiState.asStateFlow()
    private var latestEmojiCandidate: Pair<String, String> = "\uD83D\uDE10" to "Neutral"
    private var emojiDebounceJob: Job? = null
    private var serverAddressUpdateJob: Job? = null
    private var hasServerEmotionSignal: Boolean = false
    private var lastEmotionWasHappy: Boolean = false
    private var transcriptBuffer: String = ""
    private var partialBuffer: String = ""
    private var llmBuffer: String = ""
    private var lastServerFaceAtMs: Long = 0L
    private var espSmoothedFaceXOnScreen: Float? = null
    private var latestConfig: AppConfig = AppConfig()
    private var trackingTickerJob: Job? = null
    private var espDiscoveryJob: Job? = null
    private var espTrackingState: EspTrackingState = EspTrackingState.NO_FACE
    private val espRequestMutex = Mutex()
    private val espHttpClient = OkHttpClient.Builder()
        .connectTimeout(ESP_HTTP_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ESP_HTTP_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(ESP_HTTP_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(ESP_HTTP_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()
    private val espDiscoveryHttpClient = OkHttpClient.Builder()
        .connectTimeout(ESP_DISCOVERY_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ESP_DISCOVERY_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(ESP_DISCOVERY_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(ESP_DISCOVERY_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    init {
        viewModelScope.launch {
            settingsRepository.config.collect { cfg ->
                latestConfig = cfg
                _uiState.update {
                    it.copy(
                        serverAddress = cfg.serverAddress,
                        selectedResolution = "${cfg.videoWidth}x${cfg.videoHeight}",
                        selectedFps = cfg.videoFps,
                        signalingPort = cfg.signalingPort,
                        espEnabled = cfg.espEnabled,
                        espTrackingEnabled = cfg.espTrackingEnabled,
                        espVoiceEnabled = cfg.espVoiceEnabled,
                        espHappyEnabled = cfg.espHappyEnabled,
                        espAddress = cfg.espAddress,
                        espPort = cfg.espPort,
                        preferHardwareH264 = cfg.preferHardwareH264,
                        animationEngine = cfg.animationEngine,
                        videoSourceType = cfg.videoSourceType,
                        videoFilePath = cfg.videoFilePath
                    )
                }
                refreshEspTrackingState(nowMs = System.currentTimeMillis())
            }
        }
        viewModelScope.launch {
            webRtcManager.connectionStates.collect { states ->
                _uiState.update { it.copy(connectionCount = states.size) }
            }
        }
        viewModelScope.launch {
            webRtcManager.controlMessages.collect { message ->
                handleControlMessage(message)
            }
        }
        viewModelScope.launch {
            mediaPipeManager.results.collect { result ->
                val firstLandmark = result.landmarks.firstOrNull()
                val faceX = firstLandmark?.x?.coerceIn(0f, 1f)
                val faceY = firstLandmark?.y?.coerceIn(0f, 1f)
                val nowMs = System.currentTimeMillis()
                val serverFaceFresh = nowMs - lastServerFaceAtMs <= SERVER_FACE_STICKY_MS
                _uiState.update { state ->
                    val nextFaceX = when {
                        hasServerEmotionSignal && serverFaceFresh -> state.faceXNormalized
                        hasServerEmotionSignal -> null
                        else -> faceX
                    }
                    val nextFaceY = when {
                        hasServerEmotionSignal && serverFaceFresh -> state.faceYNormalized
                        hasServerEmotionSignal -> null
                        else -> faceY
                    }
                    val nextFaceW = when {
                        hasServerEmotionSignal && serverFaceFresh -> state.faceWidthNormalized
                        hasServerEmotionSignal -> null
                        else -> state.faceWidthNormalized
                    }
                    state.copy(
                        latestDetection = result,
                        faceXNormalized = nextFaceX,
                        faceYNormalized = nextFaceY,
                        faceWidthNormalized = nextFaceW,
                        proximityWarning = nextFaceW != null && nextFaceW > 0.80f
                    )
                }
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

    fun setPreviewEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isPreviewEnabled = enabled) }
    }

    fun toggleCameraLens(lifecycleOwner: LifecycleOwner) {
        _uiState.update { it.copy(useFrontCamera = !it.useFrontCamera) }
        refreshEspTrackingState(nowMs = System.currentTimeMillis())
        if (_uiState.value.videoSourceType == VideoSourceType.CAMERA) {
            applyRuntimeVideoConfig(lifecycleOwner)
        }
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

    fun setAnimationEngine(value: AnimationEngine) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(animationEngine = value))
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

    fun setEspTrackingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espTrackingEnabled = enabled))
        }
    }

    fun setEspVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espVoiceEnabled = enabled))
        }
    }

    fun setEspHappyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val cfg = settingsRepository.getConfig()
            settingsRepository.updateConfig(cfg.copy(espHappyEnabled = enabled))
        }
    }

    fun setEspAddress(value: String) {
        val normalized = value.trim()
        _uiState.update { it.copy(espAddress = normalized, espDiscoveryStatus = "") }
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

    fun discoverEspAddress() {
        if (espDiscoveryJob?.isActive == true) return
        espDiscoveryJob = viewModelScope.launch {
            val state = _uiState.value
            val subnet = extractSubnet(state.serverAddress) ?: extractSubnet(state.espAddress)
            if (subnet == null) {
                _uiState.update {
                    it.copy(
                        error = "ESP discovery: set server or ESP IPv4 address first.",
                        espDiscoveryStatus = "Subnet is unknown."
                    )
                }
                espDiscoveryJob = null
                return@launch
            }

            _uiState.update {
                it.copy(
                    isEspDiscoveryRunning = true,
                    espDiscoveryStatus = "Scanning ${subnet}.0/24 ...",
                    error = null
                )
            }

            val foundIp = runCatching { scanEspInSubnet(subnet) }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(error = "ESP discovery error: ${e.message}")
                    }
                }
                .getOrNull()

            if (foundIp != null) {
                val cfg = settingsRepository.getConfig()
                settingsRepository.updateConfig(cfg.copy(espAddress = foundIp))
                latestConfig = cfg.copy(espAddress = foundIp)
                _uiState.update {
                    it.copy(
                        espAddress = foundIp,
                        isEspDiscoveryRunning = false,
                        espDiscoveryStatus = "Found ESP: $foundIp",
                        error = null
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isEspDiscoveryRunning = false,
                        espDiscoveryStatus = "ESP not found in ${subnet}.0/24"
                    )
                }
            }
            espDiscoveryJob = null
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
                    recentServerCommands = emptyList(),
                    asrStatus = "idle",
                    asrText = "",
                    isUserSpeaking = false,
                    llmStatus = "idle",
                    llmText = "",
                    faceXNormalized = null,
                    faceYNormalized = null,
                    faceWidthNormalized = null,
                    proximityWarning = false
                )
            }
            hasServerEmotionSignal = false
            lastServerFaceAtMs = 0L
            espSmoothedFaceXOnScreen = null
            stopTrackingTicker()
            espTrackingState = EspTrackingState.NO_FACE
            latestEmojiCandidate = "\uD83D\uDE10" to "Neutral"
            lastEmotionWasHappy = false
            transcriptBuffer = ""
            partialBuffer = ""
            llmBuffer = ""
        }
    }

    override fun onCleared() {
        super.onCleared()
        emojiDebounceJob?.cancel()
        espDiscoveryJob?.cancel()
        stopTrackingTicker()
        videoSourceRouter.release()
        webRtcManager.release()
    }

    private fun extractSubnet(address: String): String? {
        val parts = address.trim().split(".")
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull() ?: return null }
        if (octets.any { it !in 0..255 }) return null
        return "${octets[0]}.${octets[1]}.${octets[2]}"
    }

    private suspend fun scanEspInSubnet(subnet: String): String? = coroutineScope {
        val found = AtomicReference<String?>(null)
        val semaphore = Semaphore(ESP_DISCOVERY_CONCURRENCY)

        (1..254).map { host ->
            async(Dispatchers.IO) {
                if (found.get() != null) return@async
                semaphore.withPermit {
                    if (found.get() != null) return@withPermit
                    val ip = "$subnet.$host"
                    val request = Request.Builder()
                        .url("http://$ip/")
                        .get()
                        .build()
                    runCatching {
                        espDiscoveryHttpClient.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) return@use
                            val body = response.body?.string().orEmpty().lowercase()
                            val isEsp = body.contains("esp8266 ready") ||
                                body.contains("blink?times") ||
                                (body.contains("esp8266") && body.contains("blink"))
                            if (isEsp) {
                                found.compareAndSet(null, ip)
                            }
                        }
                    }
                }
            }
        }.awaitAll()

        found.get()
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
        useFrontCamera = _uiState.value.useFrontCamera,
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
        sendEspBlink(
            times = 1,
            source = EspCommandSource.HAPPY
        )
    }

    private fun sendEspBlink(
        times: Int,
        source: EspCommandSource,
        animateWink: Boolean = false
    ) {
        if (times !in 1..3) return
        viewModelScope.launch {
            val cfg = latestConfig
            if (!cfg.espEnabled || cfg.espAddress.isBlank()) return@launch
            if (!isEspSourceEnabled(cfg, source)) return@launch
            if (source == EspCommandSource.TRACKING && espRequestMutex.isLocked) return@launch
            val normalizedPath = if (cfg.espBlinkPath.startsWith("/")) cfg.espBlinkPath else "/${cfg.espBlinkPath}"
            val separator = if (normalizedPath.contains("?")) "&" else "?"
            val url = "http://${cfg.espAddress}:${cfg.espPort}$normalizedPath${separator}times=$times"
            espRequestMutex.withLock {
                runCatching {
                    withContext(Dispatchers.IO) {
                        withTimeout(ESP_HTTP_CALL_TIMEOUT_MS) {
                            val request = Request.Builder().url(url).get().build()
                            espHttpClient.newCall(request).execute().use { response ->
                                if (!response.isSuccessful) {
                                    error("ESP request failed: ${response.code}")
                                }
                            }
                        }
                    }
                }.onFailure { e ->
                    if (source != EspCommandSource.TRACKING) {
                        _uiState.update { it.copy(error = "ESP error: ${e.message}") }
                    }
                }.onSuccess {
                    if (animateWink) {
                        _uiState.update { it.copy(winkAnimationTick = it.winkAnimationTick + 1) }
                    }
                }
            }
        }
    }

    private fun isEspSourceEnabled(cfg: AppConfig, source: EspCommandSource): Boolean {
        return when (source) {
            EspCommandSource.TRACKING -> cfg.espTrackingEnabled
            EspCommandSource.VOICE -> cfg.espVoiceEnabled
            EspCommandSource.HAPPY -> cfg.espHappyEnabled
        }
    }

    private fun shouldRunEspTracking(state: StreamUiState): Boolean {
        return state.isStreaming && state.espEnabled && state.espTrackingEnabled
    }

    private fun mapFaceXToScreen(faceX: Float, useFrontCamera: Boolean): Float {
        val clamped = faceX.coerceIn(0f, 1f)
        return if (useFrontCamera) {
            (1f - clamped).coerceIn(0f, 1f)
        } else {
            clamped
        }
    }

    private fun computeTrackingState(
        faceXOnScreen: Float?,
        previousState: EspTrackingState
    ): EspTrackingState {
        val x = faceXOnScreen ?: return EspTrackingState.NO_FACE
        if (x in ESP_TRACKING_CENTER_ENTER_LEFT..ESP_TRACKING_CENTER_ENTER_RIGHT) {
            return EspTrackingState.CENTER
        }
        return when (previousState) {
            EspTrackingState.CENTER -> when {
                x < ESP_TRACKING_CENTER_EXIT_LEFT -> EspTrackingState.LEFT
                x > ESP_TRACKING_CENTER_EXIT_RIGHT -> EspTrackingState.RIGHT
                else -> EspTrackingState.CENTER
            }

            EspTrackingState.LEFT -> when {
                x > ESP_TRACKING_CENTER_EXIT_RIGHT -> EspTrackingState.RIGHT
                else -> EspTrackingState.LEFT
            }

            EspTrackingState.RIGHT -> when {
                x < ESP_TRACKING_CENTER_EXIT_LEFT -> EspTrackingState.LEFT
                else -> EspTrackingState.RIGHT
            }

            EspTrackingState.NO_FACE -> when {
                x < ESP_TRACKING_CENTER_ENTER_LEFT -> EspTrackingState.LEFT
                x > ESP_TRACKING_CENTER_ENTER_RIGHT -> EspTrackingState.RIGHT
                else -> EspTrackingState.CENTER
            }
        }
    }

    private fun refreshEspTrackingState(nowMs: Long = System.currentTimeMillis()) {
        val state = _uiState.value
        if (!shouldRunEspTracking(state)) {
            espSmoothedFaceXOnScreen = null
            transitionEspTrackingState(EspTrackingState.NO_FACE)
            return
        }
        val hasFreshFace = state.faceXNormalized != null &&
            (nowMs - lastServerFaceAtMs) <= ESP_TRACKING_FACE_TIMEOUT_MS
        val rawFaceXOnScreen = state.faceXNormalized
            ?.takeIf { hasFreshFace }
            ?.let { mapFaceXToScreen(it, state.useFrontCamera) }
        val faceXOnScreen = if (rawFaceXOnScreen != null) {
            smoothAxis(
                previous = espSmoothedFaceXOnScreen,
                next = rawFaceXOnScreen,
                alpha = ESP_TRACKING_SMOOTH_ALPHA
            ).also { espSmoothedFaceXOnScreen = it }
        } else {
            espSmoothedFaceXOnScreen = null
            null
        }
        val nextState = computeTrackingState(faceXOnScreen, espTrackingState)
        transitionEspTrackingState(nextState)
    }

    private fun transitionEspTrackingState(nextState: EspTrackingState) {
        if (espTrackingState == nextState) return
        espTrackingState = nextState
        when (nextState) {
            EspTrackingState.LEFT,
            EspTrackingState.RIGHT -> startTrackingTicker(nextState)
            EspTrackingState.CENTER,
            EspTrackingState.NO_FACE -> stopTrackingTicker()
        }
    }

    private fun startTrackingTicker(state: EspTrackingState) {
        stopTrackingTicker()
        val intervalMs = when (state) {
            EspTrackingState.LEFT -> ESP_TRACKING_LEFT_INTERVAL_MS
            EspTrackingState.RIGHT -> ESP_TRACKING_RIGHT_INTERVAL_MS
            else -> return
        }
        trackingTickerJob = viewModelScope.launch {
            while (true) {
                val stateSnapshot = _uiState.value
                val faceFresh = (System.currentTimeMillis() - lastServerFaceAtMs) <= ESP_TRACKING_FACE_TIMEOUT_MS
                if (espTrackingState != state || !shouldRunEspTracking(stateSnapshot) || !faceFresh) {
                    transitionEspTrackingState(EspTrackingState.NO_FACE)
                    break
                }
                sendEspBlink(
                    times = 1,
                    source = EspCommandSource.TRACKING
                )
                delay(intervalMs)
            }
        }
    }

    private fun stopTrackingTicker() {
        trackingTickerJob?.cancel()
        trackingTickerJob = null
    }

    private fun smoothAxis(previous: Float?, next: Float, alpha: Float): Float {
        val p = previous ?: next
        return p + (next - p) * alpha
    }

    private fun handleControlMessage(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return
        runCatching {
            val json = JSONObject(trimmed)
            when (json.optString("type")) {
                "emotion" -> {
                    val command = json.optString("emotion", "unknown")
                    val faceX = json.optDouble("face_x", Double.NaN)
                        .takeIf { !it.isNaN() }
                        ?.toFloat()
                        ?.coerceIn(0f, 1f)
                    val faceY = json.optDouble("face_y", Double.NaN)
                        .takeIf { !it.isNaN() }
                        ?.toFloat()
                        ?.coerceIn(0f, 1f)
                    val faceW = json.optDouble("face_w", Double.NaN)
                        .takeIf { !it.isNaN() }
                        ?.toFloat()
                        ?.coerceIn(0f, 1f)
                    processEmotionCommand(command, faceX, faceY, faceW)
                }
                "asr_partial" -> {
                    partialBuffer = json.optString("text", "").trim()
                    val preview = composeAsrPreview()
                    _uiState.update {
                        it.copy(
                            asrStatus = json.optString("status", "partial"),
                            asrText = preview,
                            isUserSpeaking = true
                        )
                    }
                }
                "asr_final" -> {
                    val finalText = json.optString("text", "").trim()
                    appendAsrFinal(finalText)
                    partialBuffer = ""
                    // New user phrase starts a new assistant answer lifecycle.
                    llmBuffer = ""
                    _uiState.update {
                        it.copy(
                            asrStatus = json.optString("status", "final"),
                            asrText = composeAsrPreview(),
                            isUserSpeaking = false,
                            llmText = "",
                            llmStatus = "ожидание ответа"
                        )
                    }
                }
                "asr_status" -> {
                    val status = json.optString("status", "idle")
                    val speaking = status.equals("partial", ignoreCase = true)
                    _uiState.update {
                        it.copy(
                            asrStatus = status,
                            isUserSpeaking = speaking
                        )
                    }
                }
                "llm_status" -> {
                    _uiState.update { it.copy(llmStatus = json.optString("status", "idle")) }
                }
                "llm_answer" -> {
                    val answer = json.optString("text", "").trim()
                    appendLlmAnswer(answer)
                    _uiState.update {
                        it.copy(
                            llmStatus = json.optString("status", "ok"),
                            llmText = llmBuffer
                        )
                    }
                    val normalized = answer.lowercase().replace("ё", "е")
                    if ("непонятная команда" in normalized) {
                        _uiState.update { it.copy(surprisedAnimationTick = it.surprisedAnimationTick + 1) }
                    }
                }
                "esp_action" -> {
                    val action = json.optString("action", "").trim().lowercase()
                    val explicitTimes = json.optInt("times", 0)
                    val times = when {
                        explicitTimes in 1..3 -> explicitTimes
                        action == "blink_x1" -> 1
                        action == "blink_x2" -> 2
                        action == "blink_x3" -> 3
                        else -> 0
                    }
                    if (times in 1..3) {
                        sendEspBlink(
                            times = times,
                            source = EspCommandSource.VOICE,
                            animateWink = true
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                error = "Непонятная команда ESP",
                                surprisedAnimationTick = it.surprisedAnimationTick + 1
                            )
                        }
                    }
                }
                else -> processEmotionCommand(trimmed, null, null, null)
            }
        }.onFailure {
            // Backward compatibility: plain text messages are treated as emotions.
            processEmotionCommand(trimmed, null, null, null)
        }
    }

    private fun processEmotionCommand(commandRaw: String, faceX: Float?, faceY: Float?, faceW: Float?) {
        val command = commandRaw.trim().ifBlank { "unknown" }
        hasServerEmotionSignal = true
        val nowMs = System.currentTimeMillis()
        val hasFreshCoordinates = faceX != null || faceY != null || faceW != null
        if (hasFreshCoordinates) {
            lastServerFaceAtMs = nowMs
        }
        latestEmojiCandidate = mapServerEmotionToUi(command)
        val isHappyNow = command.equals("happy", ignoreCase = true)
        if (isHappyNow && !lastEmotionWasHappy) {
            sendEspBlinkOnHappy()
        }
        lastEmotionWasHappy = isHappyNow
        _uiState.update { state ->
            val updated = (listOf(command) + state.recentServerCommands).take(5)
            val keepPreviousCoordinates = nowMs - lastServerFaceAtMs <= SERVER_FACE_STICKY_MS
            val resolvedFaceX = when {
                faceX != null -> faceX
                keepPreviousCoordinates -> state.faceXNormalized
                else -> null
            }
            val resolvedFaceY = when {
                faceY != null -> faceY
                keepPreviousCoordinates -> state.faceYNormalized
                else -> null
            }
            val resolvedFaceW = when {
                faceW != null -> faceW
                keepPreviousCoordinates -> state.faceWidthNormalized
                else -> null
            }
            state.copy(
                latestServerCommand = command,
                recentServerCommands = updated,
                faceXNormalized = resolvedFaceX,
                faceYNormalized = resolvedFaceY,
                faceWidthNormalized = resolvedFaceW,
                proximityWarning = resolvedFaceW != null && resolvedFaceW > 0.80f
            )
        }
        refreshEspTrackingState(nowMs = nowMs)
    }

    private fun composeAsrPreview(): String {
        val base = transcriptBuffer.trim()
        val partial = partialBuffer.trim()
        val combined = when {
            partial.isBlank() -> base
            base.isBlank() -> partial
            base.endsWith(partial) -> base
            else -> "$base $partial"
        }.trim()
        return trimAsrWindow(combined)
    }

    private fun appendAsrFinal(finalText: String) {
        val normalized = finalText.trim()
        if (normalized.isBlank()) return

        val base = transcriptBuffer.trim()
        val updated = when {
            base.isBlank() -> normalized
            base.endsWith(normalized) -> base
            else -> "$base $normalized"
        }.trim()
        transcriptBuffer = trimAsrWindow(updated)
    }

    private fun trimAsrWindow(value: String): String {
        var v = value
        while (v.length > ASR_DISPLAY_LIMIT) {
            val drop = minOf(ASR_TRIM_CHUNK, v.length - ASR_DISPLAY_LIMIT)
            v = v.drop(drop)
        }
        return v
    }

    private fun appendLlmAnswer(answer: String) {
        if (answer.isBlank()) return
        val incoming = answer.trim()
        val current = llmBuffer
        val updated = when {
            current.isBlank() -> incoming
            incoming.startsWith(current) -> incoming
            else -> incoming
        }
        llmBuffer = trimLlmWindow(updated)
    }

    private fun trimLlmWindow(value: String): String {
        return if (value.length <= 400) value else value.takeLast(400)
    }
}
