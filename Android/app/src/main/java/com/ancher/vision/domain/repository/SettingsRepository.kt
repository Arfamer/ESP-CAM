package com.ancher.vision.domain.repository

import com.ancher.vision.settings.model.AppConfig
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val config: Flow<AppConfig>
    suspend fun updateConfig(config: AppConfig)
    suspend fun getConfig(): AppConfig
}
