package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.BroadcastMode
import com.example.model.SlideshowQualityPreset
import com.example.model.ThemeMode
import com.example.model.VercelSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "vercel_cam_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val BROADCAST_MODE = stringPreferencesKey("broadcast_mode")
        val FAST_PHOTO_FPS = intPreferencesKey("fast_photo_fps")
        val BASE_URL = stringPreferencesKey("vercel_base_url")
        val PROJECT_NAME = stringPreferencesKey("vercel_project_name")
        val VERCEL_TOKEN = stringPreferencesKey("vercel_token")
        val ROOM_ID = stringPreferencesKey("room_id")
        val ROOM_PIN = stringPreferencesKey("room_pin")
        val QUALITY_PRESET = stringPreferencesKey("slideshow_quality_preset")
        val INTERVAL_SECONDS = intPreferencesKey("slideshow_interval_seconds")
        val MIRROR_FRONT = booleanPreferencesKey("mirror_front")
    }

    val settingsFlow: Flow<VercelSettings> = context.dataStore.data.map { prefs ->
        parseSettings(prefs)
    }

    suspend fun updateSettings(transform: (VercelSettings) -> VercelSettings) {
        context.dataStore.edit { prefs ->
            val current = parseSettings(prefs)
            val updated = transform(current)
            prefs[Keys.LANGUAGE] = updated.language.name
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.BROADCAST_MODE] = updated.broadcastMode.name
            prefs[Keys.FAST_PHOTO_FPS] = updated.fastPhotoFps.coerceIn(1, 10)
            prefs[Keys.BASE_URL] = updated.baseUrl.trim().trimEnd('/')
            prefs[Keys.PROJECT_NAME] = updated.projectName.trim().lowercase()
            prefs[Keys.VERCEL_TOKEN] = updated.vercelToken.trim()
            prefs[Keys.ROOM_ID] = updated.roomId.trim().uppercase().ifBlank { "CAM01" }
            prefs[Keys.ROOM_PIN] = updated.roomPin.trim()
            prefs[Keys.QUALITY_PRESET] = updated.qualityPreset.name
            prefs[Keys.INTERVAL_SECONDS] = updated.intervalSeconds.coerceIn(1, 3600)
            prefs[Keys.MIRROR_FRONT] = updated.mirrorFrontCamera
        }
    }

    private fun parseSettings(prefs: Preferences): VercelSettings {
        val langName = prefs[Keys.LANGUAGE] ?: AppLanguage.EN.name
        val language = runCatching { AppLanguage.valueOf(langName) }.getOrDefault(AppLanguage.EN)

        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM)

        val modeName = prefs[Keys.BROADCAST_MODE] ?: BroadcastMode.SLIDESHOW.name
        val mode = runCatching { BroadcastMode.valueOf(modeName) }.getOrDefault(BroadcastMode.SLIDESHOW)

        val presetName = prefs[Keys.QUALITY_PRESET] ?: SlideshowQualityPreset.HD_720.name
        val preset = runCatching { SlideshowQualityPreset.valueOf(presetName) }
            .getOrDefault(SlideshowQualityPreset.HD_720)

        return VercelSettings(
            language = language,
            themeMode = themeMode,
            broadcastMode = mode,
            fastPhotoFps = (prefs[Keys.FAST_PHOTO_FPS] ?: 5).coerceIn(1, 10),
            baseUrl = prefs[Keys.BASE_URL] ?: "",
            projectName = prefs[Keys.PROJECT_NAME] ?: "vercel-cam",
            vercelToken = prefs[Keys.VERCEL_TOKEN] ?: "",
            roomId = prefs[Keys.ROOM_ID] ?: "CAM01",
            roomPin = prefs[Keys.ROOM_PIN] ?: "",
            qualityPreset = preset,
            intervalSeconds = (prefs[Keys.INTERVAL_SECONDS] ?: 5).coerceIn(1, 3600),
            mirrorFrontCamera = prefs[Keys.MIRROR_FRONT] ?: true
        )
    }

    companion object {
        fun generateRoomCode(): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return buildString(6) {
                repeat(6) { append(chars.random()) }
            }
        }
    }
}
