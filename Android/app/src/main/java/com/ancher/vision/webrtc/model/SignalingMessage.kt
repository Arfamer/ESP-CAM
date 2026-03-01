package com.ancher.vision.webrtc.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * All messages exchanged over the WebSocket signaling channel.
 * The "type" discriminator field is used by kotlinx.serialization.
 *
 * Protocol flow (Android initiates):
 *   Android → PC : Register  (optional auth token)
 *   Android → PC : Offer     (SDP)
 *   PC      → Android : Answer   (SDP)
 *   both    ↔ both  : IceCandidate (trickle ICE)
 *   either  → other : Close
 */
@Serializable
sealed class SignalingMessage {
    abstract val connectionId: String

    @Serializable
    @SerialName("register")
    data class Register(
        override val connectionId: String,
        val token: String? = null
    ) : SignalingMessage()

    @Serializable
    @SerialName("offer")
    data class Offer(
        override val connectionId: String,
        val sdp: String
    ) : SignalingMessage()

    @Serializable
    @SerialName("answer")
    data class Answer(
        override val connectionId: String,
        val sdp: String
    ) : SignalingMessage()

    @Serializable
    @SerialName("ice_candidate")
    data class IceCandidate(
        override val connectionId: String,
        val sdpMid: String?,
        val sdpMLineIndex: Int,
        val candidate: String
    ) : SignalingMessage()

    @Serializable
    @SerialName("close")
    data class Close(override val connectionId: String) : SignalingMessage()

    @Serializable
    @SerialName("error")
    data class Error(
        override val connectionId: String,
        val message: String
    ) : SignalingMessage()
}
