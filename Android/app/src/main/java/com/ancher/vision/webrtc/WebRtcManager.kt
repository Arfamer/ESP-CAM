package com.ancher.vision.webrtc

import android.content.Context
import com.ancher.vision.domain.model.IceConfig
import com.ancher.vision.domain.model.PeerInfo
import com.ancher.vision.domain.model.StreamConfig
import com.ancher.vision.video.VideoSourceRouter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.NV21Buffer
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.AudioSource
import org.webrtc.VideoFrame
import org.webrtc.VideoSource
import javax.inject.Inject
import javax.inject.Singleton

data class WebRtcConnectionState(
    val connectionId: String,
    val peerId: String,
    val stateLabel: String
)

/**
 * Central WebRTC manager.
 *
 * Architecture:
 *   CameraX (FrameProcessor.frames)
 *       ↓  SharedFlow<VideoFrame>
 *   WebRtcManager collects → feeds NV21 into shared VideoSource.capturerObserver
 *       ↓  VideoSource (shared, one per session)
 *   PeerConnectionWrapper[0..N]  each has its own VideoTrack from the same source
 *       ↓  RTCPeerConnection[0..N]
 *   PC (one or multiple WebRTC clients)
 *
 * Supporting multiple simultaneous connections to one PC is achieved by creating N
 * PeerConnectionWrapper instances, each with an independent signaling negotiation
 * identified by a UUID connectionId.  The PC side needs to route by that connectionId.
 */
@Singleton
class WebRtcManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val signalingClient: SignalingClient,
    private val videoSourceRouter: VideoSourceRouter
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val _connectionStates = MutableStateFlow<Map<String, WebRtcConnectionState>>(emptyMap())
    val connectionStates: StateFlow<Map<String, WebRtcConnectionState>> =
        _connectionStates.asStateFlow()
    private val _controlMessages = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    val controlMessages: SharedFlow<String> = _controlMessages.asSharedFlow()

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var videoSource: VideoSource? = null
    private var preferH264: Boolean = true

    private val connections = mutableMapOf<String, PeerConnectionWrapper>()
    private var initialized = false

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun initialize(codecConfig: WebRtcCodecConfig = WebRtcCodecConfig()) {
        if (initialized) return
        initialized = true
        preferH264 = codecConfig.preferHardwareH264

        eglBase = EglBase.create()

        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions
                .builder(context)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )

        factory = PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase!!.eglBaseContext))
            .setVideoEncoderFactory(
                DefaultVideoEncoderFactory(
                    eglBase!!.eglBaseContext,
                    true,
                    codecConfig.enableH264HighProfile
                )
            )
            .createPeerConnectionFactory()

        // isScreencast = false → mobile camera source
        audioSource = factory!!.createAudioSource(org.webrtc.MediaConstraints())
        videoSource = factory!!.createVideoSource(false)

        // Bridge CameraX frames → WebRTC VideoSource (runs on camera analysis thread)
        scope.launch {
            videoSourceRouter.frames.collect { frame ->
                val nv21Buffer = NV21Buffer(frame.nv21, frame.width, frame.height, null)
                val webRtcFrame = VideoFrame(nv21Buffer, frame.rotationDegrees, frame.timestampNs)
                videoSource?.capturerObserver?.onFrameCaptured(webRtcFrame)
                webRtcFrame.release()
            }
        }

    }

    // ── Connection management ─────────────────────────────────────────────────

    suspend fun createConnection(
        connectionId: String,
        peerInfo: PeerInfo,
        streamConfig: StreamConfig
    ): Result<Unit> =
        runCatching {
            val factory = requireNotNull(factory) { "Call initialize() first" }
            val audioSource = requireNotNull(audioSource) { "Audio source not initialized" }
            val videoSource = requireNotNull(videoSource)

            val wrapper = PeerConnectionWrapper(connectionId).apply {
                initialize(
                    factory = factory,
                    audioSource = audioSource,
                    videoSource = videoSource,
                    iceServers = peerInfo.iceConfig.toIceServers(),
                    streamConfig = streamConfig
                )

                onConnectionStateChange = { state ->
                    updateState(connectionId, peerInfo.hostAddress, state.name)
                }
                onControlMessage = { message ->
                    scope.launch {
                        _controlMessages.emit(message)
                    }
                }
                prepareDataChannel() // reserved for future bidirectional control/data
                enablePreparedDataChannel()
            }

            connections[connectionId] = wrapper
            updateState(connectionId, peerInfo.hostAddress, "CONNECTING")
            val localOffer = wrapper.createOffer(preferH264 = preferH264)
            val answerSdp = signalingClient.exchangeOffer(peerInfo, localOffer.description).getOrThrow()
            wrapper.setRemoteAnswer(answerSdp)
            updateState(connectionId, peerInfo.hostAddress, "CONNECTED")
        }

    suspend fun closeConnection(connectionId: String): Result<Unit> = runCatching {
        connections.remove(connectionId)?.close()
        _connectionStates.update { it - connectionId }
    }

    suspend fun closeAll(): Result<Unit> = runCatching {
        connections.keys.toList().forEach { closeConnection(it).getOrThrow() }
    }

    fun release() {
        scope.launch {
            closeAll()
            scope.cancel()
        }
        signalingClient.close()
        audioSource?.dispose()
        videoSource?.dispose()
        factory?.dispose()
        eglBase?.release()
        initialized = false
    }

    fun updateActiveStreamConfig(streamConfig: StreamConfig) {
        connections.values.forEach { it.updateStreamConfig(streamConfig) }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun updateState(connectionId: String, peerId: String, stateLabel: String) {
        _connectionStates.update { current ->
            val existing = current[connectionId]
            current + (connectionId to WebRtcConnectionState(
                connectionId = connectionId,
                peerId = if (peerId.isNotEmpty()) peerId else existing?.peerId ?: "",
                stateLabel = stateLabel
            ))
        }
    }

    private fun IceConfig.toIceServers(): List<PeerConnection.IceServer> = when (this) {
        is IceConfig.LocalOnly -> emptyList()
        is IceConfig.WithStun  -> stunUrls.map {
            PeerConnection.IceServer.builder(it).createIceServer()
        }
        is IceConfig.WithTurn  -> buildList {
            addAll(stunUrls.map { PeerConnection.IceServer.builder(it).createIceServer() })
            add(
                PeerConnection.IceServer.builder(turnUrl)
                    .setUsername(username)
                    .setPassword(credential)
                    .createIceServer()
            )
        }
    }
}
