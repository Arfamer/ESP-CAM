package com.ancher.vision.webrtc

import com.ancher.vision.domain.model.StreamConfig
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Wraps a single RTCPeerConnection + its VideoTrack.
 *
 * Multiple instances are created by WebRtcManager — one per logical stream to the PC.
 * All instances share the same [VideoSource] (single camera capture → fan-out).
 * Each instance owns an independent [VideoTrack] created from that shared source.
 */
class PeerConnectionWrapper(private val connectionId: String) {

    var onConnectionStateChange: ((PeerConnection.PeerConnectionState) -> Unit)? = null
    var onControlMessage: ((String) -> Unit)? = null

    private var peerConnection: PeerConnection? = null
    private var audioTrack: AudioTrack? = null
    private var videoTrack: VideoTrack? = null
    private var dataChannelFactory: (() -> Unit)? = null
    private var controlDataChannel: org.webrtc.DataChannel? = null

    fun initialize(
        factory: PeerConnectionFactory,
        audioSource: AudioSource,
        videoSource: VideoSource,
        iceServers: List<PeerConnection.IceServer>,
        streamConfig: StreamConfig
    ) {
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }

        peerConnection = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) = Unit

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                onConnectionStateChange?.invoke(newState)
            }

            override fun onSignalingChange(s: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(b: Boolean) = Unit
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(a: Array<out IceCandidate>?) = Unit
            override fun onAddStream(s: MediaStream?) = Unit
            override fun onRemoveStream(s: MediaStream?) = Unit
            override fun onDataChannel(d: org.webrtc.DataChannel?) {
                bindDataChannel(d)
            }
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) = Unit
        })

        audioTrack = factory.createAudioTrack("audio_$connectionId", audioSource)
        peerConnection?.addTrack(audioTrack!!, listOf("stream_$connectionId"))

        // Each PeerConnection gets its own VideoTrack backed by the shared VideoSource.
        // libwebrtc supports multiple VideoTracks from one VideoSource with no extra CPU cost.
        videoTrack = factory.createVideoTrack("video_$connectionId", videoSource)
        val sender = peerConnection?.addTrack(videoTrack!!, listOf("stream_$connectionId"))
        sender?.let { applyEncodingConfig(it, streamConfig) }
    }

    suspend fun createOffer(preferH264: Boolean): SessionDescription =
        suspendCancellableCoroutine { cont ->
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            }
            peerConnection?.createOffer(sdpObserverFor { sdp ->
                val adjusted = if (preferH264) {
                    SessionDescription(sdp.type, prioritizeCodec(sdp.description, "H264"))
                } else sdp
                peerConnection?.setLocalDescription(
                    object : SdpObserver {
                        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
                        override fun onCreateFailure(e: String?) = Unit
                        override fun onSetSuccess() {
                            cont.resume(adjusted)
                        }
                        override fun onSetFailure(e: String?) {
                            cont.resumeWithException(IllegalStateException(e ?: "setLocalDescription failed"))
                        }
                    },
                    adjusted
                )
            }, constraints)
        }

    fun setRemoteAnswer(answerSdp: String) {
        setRemoteAnswer(SessionDescription(SessionDescription.Type.ANSWER, answerSdp))
    }

    fun setRemoteAnswer(sdp: SessionDescription) {
        peerConnection?.setRemoteDescription(noopObserver(), sdp)
    }

    fun updateStreamConfig(streamConfig: StreamConfig) {
        val sender = peerConnection?.senders?.firstOrNull { it.track()?.kind() == "video" } ?: return
        applyEncodingConfig(sender, streamConfig)
    }

    /**
     * Reserved hook for future bidirectional control channel.
     * Keep API in place to avoid architecture changes later.
     */
    fun prepareDataChannel(label: String = "control") {
        dataChannelFactory = {
            val channel = peerConnection?.createDataChannel(label, org.webrtc.DataChannel.Init())
            bindDataChannel(channel)
        }
    }

    fun enablePreparedDataChannel() {
        dataChannelFactory?.invoke()
    }

    fun addIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun close() {
        controlDataChannel?.unregisterObserver()
        controlDataChannel?.close()
        controlDataChannel = null
        audioTrack?.dispose()
        audioTrack = null
        videoTrack?.dispose()
        videoTrack = null
        peerConnection?.close()
        peerConnection = null
        dataChannelFactory = null
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun sdpObserverFor(onSuccess: (SessionDescription) -> Unit) = object : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = onSuccess(sdp)
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(e: String?) = Unit
        override fun onSetFailure(e: String?) = Unit
    }

    private fun noopObserver() = object : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(e: String?) = Unit
        override fun onSetFailure(e: String?) = Unit
    }

    private fun applyEncodingConfig(sender: org.webrtc.RtpSender, streamConfig: StreamConfig) {
        val parameters = sender.parameters ?: return
        val encoding = parameters.encodings.firstOrNull() ?: return
        encoding.maxBitrateBps = streamConfig.videoBitrateKbps * 1000
        encoding.maxFramerate = streamConfig.videoFps
        sender.parameters = parameters
    }

    private fun prioritizeCodec(sdp: String, codec: String): String {
        val lines = sdp.lines().toMutableList()
        val mLineIndex = lines.indexOfFirst { it.startsWith("m=video") }
        if (mLineIndex == -1) return sdp

        val codecPayloadTypes = lines
            .filter { it.startsWith("a=rtpmap:") && it.contains(codec, ignoreCase = true) }
            .mapNotNull { line ->
                line.removePrefix("a=rtpmap:")
                    .substringBefore(' ')
                    .toIntOrNull()
                    ?.toString()
            }
        if (codecPayloadTypes.isEmpty()) return sdp

        val mLineParts = lines[mLineIndex].split(" ").toMutableList()
        if (mLineParts.size <= 3) return sdp

        val header = mLineParts.take(3)
        val payloads = mLineParts.drop(3)
        val prioritized = codecPayloadTypes.filter { it in payloads }
        val rest = payloads.filterNot { it in prioritized }
        lines[mLineIndex] = (header + prioritized + rest).joinToString(" ")
        return lines.joinToString("\r\n")
    }

    private fun bindDataChannel(channel: org.webrtc.DataChannel?) {
        if (channel == null) return
        controlDataChannel?.unregisterObserver()
        controlDataChannel = channel
        channel.registerObserver(object : org.webrtc.DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() = Unit

            override fun onMessage(buffer: org.webrtc.DataChannel.Buffer) {
                if (buffer.binary) return
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                val text = String(bytes, StandardCharsets.UTF_8)
                onControlMessage?.invoke(text)
            }
        })
    }
}
