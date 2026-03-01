package com.ancher.vision.domain.usecase

import com.ancher.vision.domain.repository.ConnectionRepository
import javax.inject.Inject

class StopStreamUseCase @Inject constructor(
    private val connectionRepository: ConnectionRepository
) {
    suspend operator fun invoke(connectionId: String): Result<Unit> =
        connectionRepository.disconnect(connectionId)

    suspend fun stopAll(): Result<Unit> =
        connectionRepository.disconnectAll()
}
