package com.ancher.vision.ui.screen.main

import com.ancher.vision.domain.model.Connection

data class MainUiState(
    val connections: List<Connection> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
) {
    val activeCount: Int = connections.count { it.state.isActive }
    val hasActiveConnections: Boolean = activeCount > 0
}
