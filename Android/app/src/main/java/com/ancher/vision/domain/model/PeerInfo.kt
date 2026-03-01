package com.ancher.vision.domain.model

data class PeerInfo(
    val hostAddress: String,
    val signalingPort: Int = 8765,
    val useHttpsOffer: Boolean = true,
    val offerPath: String = "/offer",
    val authToken: String = "",
    val iceConfig: IceConfig = IceConfig.LocalOnly
)

/**
 * Describes how ICE candidates are gathered.
 * LocalOnly: LAN-only, no STUN/TURN (zero additional latency).
 * WithStun: adds STUN for NAT traversal (internet-ready, no relay overhead).
 * WithTurn: full relay for symmetric NAT / internet with auth (future).
 */
sealed class IceConfig {
    data object LocalOnly : IceConfig()

    data class WithStun(
        val stunUrls: List<String> = listOf("stun:stun.l.google.com:19302")
    ) : IceConfig()

    data class WithTurn(
        val stunUrls: List<String> = listOf("stun:stun.l.google.com:19302"),
        val turnUrl: String,
        val username: String,
        val credential: String
    ) : IceConfig()
}
