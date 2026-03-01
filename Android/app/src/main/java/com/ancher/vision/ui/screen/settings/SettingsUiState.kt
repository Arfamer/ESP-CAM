package com.ancher.vision.ui.screen.settings

import com.ancher.vision.settings.model.AppConfig

data class SettingsUiState(
    val config: AppConfig = AppConfig(),
    val isSaving: Boolean = false,
    val saveSuccess: Boolean = false,
    val error: String? = null
)
