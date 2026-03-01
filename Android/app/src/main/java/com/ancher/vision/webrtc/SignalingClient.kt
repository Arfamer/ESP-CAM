package com.ancher.vision.webrtc

import com.ancher.vision.domain.model.PeerInfo

interface SignalingClient {
    /**
     * Sends local SDP offer to aiortc server via HTTPS /offer and returns remote SDP answer.
     */
    suspend fun exchangeOffer(peerInfo: PeerInfo, offerSdp: String): Result<String>

    fun close()
}
