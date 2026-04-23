package com.ancher.vision.ui.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.domain.repository.SettingsRepository
import com.ancher.vision.settings.model.AppConfig
import com.ancher.vision.settings.model.AnimationEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.config.collect { config ->
                _uiState.update { it.copy(config = config) }
            }
        }
    }

    fun updateServerAddress(value: String) =
        _uiState.update { it.copy(config = it.config.copy(serverAddress = value)) }

    fun updateSignalingPort(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(signalingPort = value)) }

    fun toggleHttpsSignaling(enabled: Boolean) =
        _uiState.update { it.copy(config = it.config.copy(signalingUseHttps = enabled)) }

    fun updateOfferPath(value: String) =
        _uiState.update { it.copy(config = it.config.copy(signalingOfferPath = value)) }

    fun updateVideoWidth(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(videoWidth = value)) }

    fun updateVideoHeight(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(videoHeight = value)) }

    fun updateVideoFps(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(videoFps = value)) }

    fun updateVideoBitrate(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(videoBitrateKbps = value)) }

    fun toggleVideoFileSource(enabled: Boolean) =
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    videoSourceType = if (enabled) VideoSourceType.VIDEO_FILE else VideoSourceType.CAMERA
                )
            )
        }

    fun updateVideoFilePath(value: String) =
        _uiState.update { it.copy(config = it.config.copy(videoFilePath = value)) }

    fun toggleHardwareH264(enabled: Boolean) =
        _uiState.update { it.copy(config = it.config.copy(preferHardwareH264 = enabled)) }

    fun updateMaxConnections(value: Int) =
        _uiState.update { it.copy(config = it.config.copy(maxConnections = value)) }

    fun toggleMediaPipe(enabled: Boolean) =
        _uiState.update { it.copy(config = it.config.copy(enableMediaPipe = enabled)) }

    fun updateAnimationEngine(value: AnimationEngine) =
        _uiState.update { it.copy(config = it.config.copy(animationEngine = value)) }

    fun toggleStun(enabled: Boolean) =
        _uiState.update { it.copy(config = it.config.copy(useStun = enabled)) }

    fun toggleTurn(enabled: Boolean) =
        _uiState.update { it.copy(config = it.config.copy(useTurn = enabled)) }

    fun updateStunUrl(value: String) =
        _uiState.update { it.copy(config = it.config.copy(stunUrl = value)) }

    fun updateTurnUrl(value: String) =
        _uiState.update { it.copy(config = it.config.copy(turnUrl = value)) }

    fun updateTurnUsername(value: String) =
        _uiState.update { it.copy(config = it.config.copy(turnUsername = value)) }

    fun updateTurnCredential(value: String) =
        _uiState.update { it.copy(config = it.config.copy(turnCredential = value)) }

    fun updateAuthToken(value: String) =
        _uiState.update { it.copy(config = it.config.copy(authToken = value)) }

    fun saveSettings() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, saveSuccess = false, error = null) }
            runCatching { settingsRepository.updateConfig(_uiState.value.config) }
                .onSuccess { _uiState.update { it.copy(isSaving = false, saveSuccess = true) } }
                .onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message) } }
        }
    }

    fun resetToDefaults() {
        _uiState.update { it.copy(config = AppConfig()) }
    }
}
