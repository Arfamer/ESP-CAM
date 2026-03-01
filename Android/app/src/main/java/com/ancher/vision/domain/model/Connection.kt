package com.ancher.vision.domain.model

data class Connection(
    val id: String,
    val peerId: String,
    val state: ConnectionState,
    val label: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

enum class ConnectionState {
    IDLE, CONNECTING, CONNECTED, RECONNECTING, FAILED, CLOSED;

    val isActive: Boolean get() = this == CONNECTING || this == CONNECTED || this == RECONNECTING
    val isTerminal: Boolean get() = this == FAILED || this == CLOSED
}
