package com.ancher.vision.ui.screen.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ancher.vision.domain.usecase.ManageConnectionsUseCase
import com.ancher.vision.domain.usecase.StopStreamUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val manageConnectionsUseCase: ManageConnectionsUseCase,
    private val stopStreamUseCase: StopStreamUseCase
) : ViewModel() {

    val uiState: StateFlow<MainUiState> = manageConnectionsUseCase.connections
        .map { connections -> MainUiState(connections = connections) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState())

    fun disconnectAll() {
        viewModelScope.launch { stopStreamUseCase.stopAll() }
    }

    fun reconnect(connectionId: String) {
        viewModelScope.launch { manageConnectionsUseCase.reconnect(connectionId) }
    }
}
