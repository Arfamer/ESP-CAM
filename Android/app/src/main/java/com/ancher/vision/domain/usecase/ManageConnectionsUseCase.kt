package com.ancher.vision.domain.usecase

import com.ancher.vision.domain.model.Connection
import com.ancher.vision.domain.repository.ConnectionRepository
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

class ManageConnectionsUseCase @Inject constructor(
    private val connectionRepository: ConnectionRepository
) {
    val connections: StateFlow<List<Connection>> = connectionRepository.connections

    suspend fun reconnect(connectionId: String): Result<Connection> =
        connectionRepository.reconnect(connectionId)
}
