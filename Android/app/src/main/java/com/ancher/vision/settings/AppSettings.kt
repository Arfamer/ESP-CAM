package com.ancher.vision.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.ancher.vision.domain.model.MediaProcessingMode
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.settings.model.AnimationEngine
import com.ancher.vision.settings.model.AppConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("vision_settings")

@Singleton
class AppSettings @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val SERVER_ADDRESS        = stringPreferencesKey("server_address")
        val SIGNALING_PORT        = intPreferencesKey("signaling_port")
        val SIGNALING_USE_HTTPS   = booleanPreferencesKey("signaling_use_https")
        val SIGNALING_OFFER_PATH  = stringPreferencesKey("signaling_offer_path")
        val MAX_CONNECTIONS       = intPreferencesKey("max_connections")
        val VIDEO_WIDTH           = intPreferencesKey("video_width")
        val VIDEO_HEIGHT          = intPreferencesKey("video_height")
        val VIDEO_FPS             = intPreferencesKey("video_fps")
        val VIDEO_BITRATE_KBPS    = intPreferencesKey("video_bitrate_kbps")
        val VIDEO_SOURCE_TYPE     = stringPreferencesKey("video_source_type")
        val VIDEO_FILE_PATH       = stringPreferencesKey("video_file_path")
        val PREFER_HARDWARE_H264  = booleanPreferencesKey("prefer_hardware_h264")
        val ENABLE_MEDIAPIPE      = booleanPreferencesKey("enable_mediapipe")
        val MEDIA_PROCESSING_MODE = stringPreferencesKey("media_processing_mode")
        val ANIMATION_ENGINE      = stringPreferencesKey("animation_engine")
        val USE_STUN              = booleanPreferencesKey("use_stun")
        val STUN_URL              = stringPreferencesKey("stun_url")
        val USE_TURN              = booleanPreferencesKey("use_turn")
        val TURN_URL              = stringPreferencesKey("turn_url")
        val TURN_USERNAME         = stringPreferencesKey("turn_username")
        val TURN_CREDENTIAL       = stringPreferencesKey("turn_credential")
        val AUTH_TOKEN            = stringPreferencesKey("auth_token")
        val ESP_ENABLED           = booleanPreferencesKey("esp_enabled")
        val ESP_TRACKING_ENABLED  = booleanPreferencesKey("esp_tracking_enabled")
        val ESP_VOICE_ENABLED     = booleanPreferencesKey("esp_voice_enabled")
        val ESP_HAPPY_ENABLED     = booleanPreferencesKey("esp_happy_enabled")
        val ESP_ADDRESS           = stringPreferencesKey("esp_address")
        val ESP_PORT              = intPreferencesKey("esp_port")
        val ESP_BLINK_PATH        = stringPreferencesKey("esp_blink_path")
    }

    val config: Flow<AppConfig> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppConfig(
                serverAddress        = p[Keys.SERVER_ADDRESS]        ?: "192.168.1.100",
                signalingPort        = p[Keys.SIGNALING_PORT]        ?: 8765,
                signalingUseHttps    = p[Keys.SIGNALING_USE_HTTPS]   ?: true,
                signalingOfferPath   = p[Keys.SIGNALING_OFFER_PATH]  ?: "/offer",
                maxConnections       = p[Keys.MAX_CONNECTIONS]       ?: 4,
                videoWidth           = p[Keys.VIDEO_WIDTH]           ?: 1280,
                videoHeight          = p[Keys.VIDEO_HEIGHT]          ?: 720,
                videoFps             = p[Keys.VIDEO_FPS]             ?: 30,
                videoBitrateKbps     = p[Keys.VIDEO_BITRATE_KBPS]   ?: 2000,
                videoSourceType      = runCatching {
                    VideoSourceType.valueOf(p[Keys.VIDEO_SOURCE_TYPE] ?: "CAMERA")
                }.getOrDefault(VideoSourceType.CAMERA),
                videoFilePath        = p[Keys.VIDEO_FILE_PATH]       ?: "",
                preferHardwareH264   = p[Keys.PREFER_HARDWARE_H264]  ?: true,
                enableMediaPipe      = p[Keys.ENABLE_MEDIAPIPE]      ?: true,
                mediaProcessingMode  = runCatching {
                    MediaProcessingMode.valueOf(p[Keys.MEDIA_PROCESSING_MODE] ?: "FACE")
                }.getOrDefault(MediaProcessingMode.FACE),
                animationEngine      = runCatching {
                    AnimationEngine.valueOf(p[Keys.ANIMATION_ENGINE] ?: AnimationEngine.LOTTIE.name)
                }.getOrDefault(AnimationEngine.LOTTIE),
                useStun              = p[Keys.USE_STUN]              ?: false,
                stunUrl              = p[Keys.STUN_URL]              ?: "stun:stun.l.google.com:19302",
                useTurn              = p[Keys.USE_TURN]              ?: false,
                turnUrl              = p[Keys.TURN_URL]              ?: "",
                turnUsername         = p[Keys.TURN_USERNAME]         ?: "",
                turnCredential       = p[Keys.TURN_CREDENTIAL]       ?: "",
                authToken            = p[Keys.AUTH_TOKEN]            ?: "",
                espEnabled           = p[Keys.ESP_ENABLED]           ?: false,
                espTrackingEnabled   = p[Keys.ESP_TRACKING_ENABLED]  ?: false,
                espVoiceEnabled      = p[Keys.ESP_VOICE_ENABLED]     ?: true,
                espHappyEnabled      = p[Keys.ESP_HAPPY_ENABLED]     ?: true,
                espAddress           = p[Keys.ESP_ADDRESS]           ?: "192.168.4.1",
                espPort              = p[Keys.ESP_PORT]              ?: 80,
                espBlinkPath         = p[Keys.ESP_BLINK_PATH]        ?: "/blink"
            )
        }

    suspend fun save(cfg: AppConfig) {
        context.dataStore.edit { p ->
            p[Keys.SERVER_ADDRESS]        = cfg.serverAddress
            p[Keys.SIGNALING_PORT]        = cfg.signalingPort
            p[Keys.SIGNALING_USE_HTTPS]   = cfg.signalingUseHttps
            p[Keys.SIGNALING_OFFER_PATH]  = cfg.signalingOfferPath
            p[Keys.MAX_CONNECTIONS]       = cfg.maxConnections
            p[Keys.VIDEO_WIDTH]           = cfg.videoWidth
            p[Keys.VIDEO_HEIGHT]          = cfg.videoHeight
            p[Keys.VIDEO_FPS]             = cfg.videoFps
            p[Keys.VIDEO_BITRATE_KBPS]    = cfg.videoBitrateKbps
            p[Keys.VIDEO_SOURCE_TYPE]     = cfg.videoSourceType.name
            p[Keys.VIDEO_FILE_PATH]       = cfg.videoFilePath
            p[Keys.PREFER_HARDWARE_H264]  = cfg.preferHardwareH264
            p[Keys.ENABLE_MEDIAPIPE]      = cfg.enableMediaPipe
            p[Keys.MEDIA_PROCESSING_MODE] = cfg.mediaProcessingMode.name
            p[Keys.ANIMATION_ENGINE]      = cfg.animationEngine.name
            p[Keys.USE_STUN]              = cfg.useStun
            p[Keys.STUN_URL]              = cfg.stunUrl
            p[Keys.USE_TURN]              = cfg.useTurn
            p[Keys.TURN_URL]              = cfg.turnUrl
            p[Keys.TURN_USERNAME]         = cfg.turnUsername
            p[Keys.TURN_CREDENTIAL]       = cfg.turnCredential
            p[Keys.AUTH_TOKEN]            = cfg.authToken
            p[Keys.ESP_ENABLED]           = cfg.espEnabled
            p[Keys.ESP_TRACKING_ENABLED]  = cfg.espTrackingEnabled
            p[Keys.ESP_VOICE_ENABLED]     = cfg.espVoiceEnabled
            p[Keys.ESP_HAPPY_ENABLED]     = cfg.espHappyEnabled
            p[Keys.ESP_ADDRESS]           = cfg.espAddress
            p[Keys.ESP_PORT]              = cfg.espPort
            p[Keys.ESP_BLINK_PATH]        = cfg.espBlinkPath
        }
    }

    suspend fun get(): AppConfig = config.first()
}
