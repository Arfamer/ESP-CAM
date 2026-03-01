package com.ancher.vision.domain.repository

import com.ancher.vision.domain.model.Connection
import com.ancher.vision.domain.model.PeerInfo
import com.ancher.vision.domain.model.StreamConfig
import kotlinx.coroutines.flow.StateFlow

interface ConnectionRepository {
    val connections: StateFlow<List<Connection>>

    suspend fun connect(peerId: String, peerInfo: PeerInfo, streamConfig: StreamConfig): Result<Connection>
    suspend fun disconnect(connectionId: String): Result<Unit>
    suspend fun disconnectAll(): Result<Unit>
    suspend fun reconnect(connectionId: String): Result<Connection>
}
