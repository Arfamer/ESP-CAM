package com.ancher.vision.settings

import com.ancher.vision.domain.repository.SettingsRepository
import com.ancher.vision.settings.model.AppConfig
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsManager @Inject constructor(
    private val appSettings: AppSettings
) : SettingsRepository {

    override val config: Flow<AppConfig> = appSettings.config

    override suspend fun updateConfig(config: AppConfig) = appSettings.save(config)

    override suspend fun getConfig(): AppConfig = appSettings.get()
}
