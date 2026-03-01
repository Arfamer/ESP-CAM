package com.ancher.vision.domain.usecase

import com.ancher.vision.domain.model.Connection
import com.ancher.vision.domain.model.PeerInfo
import com.ancher.vision.domain.model.StreamConfig
import com.ancher.vision.domain.repository.ConnectionRepository
import javax.inject.Inject

class StartStreamUseCase @Inject constructor(
    private val connectionRepository: ConnectionRepository
) {
    suspend operator fun invoke(
        peerId: String,
        peerInfo: PeerInfo,
        config: StreamConfig
    ): Result<Connection> = runCatching {
        connectionRepository.connect(peerId, peerInfo, config).getOrThrow()
    }
}
