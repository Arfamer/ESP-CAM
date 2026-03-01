package com.ancher.vision.di

import com.ancher.vision.domain.repository.ConnectionRepository
import com.ancher.vision.domain.repository.SettingsRepository
import com.ancher.vision.settings.SettingsManager
import com.ancher.vision.webrtc.ConnectionRepositoryImpl
import com.ancher.vision.webrtc.HttpsOfferSignalingClient
import com.ancher.vision.webrtc.SignalingClient
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module that maps interfaces → concrete implementations.
 *
 * All bindings are @Singleton: each class carries its own CoroutineScope and
 * mutable state that must live for the application lifetime.
 *
 * To swap an implementation (e.g. replace WebSocketSignalingClient with an
 * MQTT-based one, or add a mock for tests) only this module needs to change.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsManager): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindSignalingClient(impl: HttpsOfferSignalingClient): SignalingClient

    @Binds
    @Singleton
    abstract fun bindConnectionRepository(impl: ConnectionRepositoryImpl): ConnectionRepository
}
