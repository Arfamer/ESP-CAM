package com.ancher.vision.webrtc

import com.ancher.vision.domain.model.Connection
import com.ancher.vision.domain.model.ConnectionState
import com.ancher.vision.domain.model.PeerInfo
import com.ancher.vision.domain.model.StreamConfig
import com.ancher.vision.domain.repository.ConnectionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConnectionRepositoryImpl @Inject constructor(
    private val webRtcManager: WebRtcManager
) : ConnectionRepository {

    private val _connections = MutableStateFlow<List<Connection>>(emptyList())
    override val connections: StateFlow<List<Connection>> = _connections.asStateFlow()

    private val connectionConfigs = mutableMapOf<String, StreamConfig>()
    private val connectionPeers = mutableMapOf<String, PeerInfo>()

    override suspend fun connect(
        peerId: String,
        peerInfo: PeerInfo,
        streamConfig: StreamConfig
    ): Result<Connection> =
        runCatching {
            val connectionId = UUID.randomUUID().toString()
            val connection = Connection(
                id = connectionId,
                peerId = peerId,
                state = ConnectionState.CONNECTING,
                label = peerInfo.hostAddress
            )
            _connections.update { it + connection }

            webRtcManager.createConnection(connectionId, peerInfo, streamConfig).getOrThrow()
            connectionConfigs[connectionId] = streamConfig
            connectionPeers[connectionId] = peerInfo
            connection
        }

    override suspend fun disconnect(connectionId: String): Result<Unit> = runCatching {
        webRtcManager.closeConnection(connectionId).getOrThrow()
        connectionConfigs.remove(connectionId)
        connectionPeers.remove(connectionId)
        updateState(connectionId, ConnectionState.CLOSED)
    }

    override suspend fun disconnectAll(): Result<Unit> = runCatching {
        webRtcManager.closeAll().getOrThrow()
        connectionConfigs.clear()
        connectionPeers.clear()
        _connections.update { list -> list.map { it.copy(state = ConnectionState.CLOSED) } }
    }

    override suspend fun reconnect(connectionId: String): Result<Connection> = runCatching {
        val existing = _connections.value.find { it.id == connectionId }
            ?: error("Connection $connectionId not found")
        updateState(connectionId, ConnectionState.RECONNECTING)

        // Re-use the same connectionId so the PC can correlate the session
        val peerInfo = connectionPeers[connectionId] ?: PeerInfo(hostAddress = existing.label)
        val streamConfig = connectionConfigs[connectionId] ?: StreamConfig()
        webRtcManager.createConnection(connectionId, peerInfo, streamConfig).getOrThrow()
        existing.copy(state = ConnectionState.RECONNECTING)
    }

    private fun updateState(connectionId: String, newState: ConnectionState) {
        _connections.update { list ->
            list.map { if (it.id == connectionId) it.copy(state = newState) else it }
        }
    }
}
