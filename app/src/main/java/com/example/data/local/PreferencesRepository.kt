package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.relayPrefsDataStore by preferencesDataStore(name = "relay_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AudioQuality(val sampleRate: Int, val label: String) {
    LOW(8000, "Battery Saver (8 kHz)"),
    BALANCED(16000, "Balanced (16 kHz)"),
    CLEAR(24000, "High Clarity (24 kHz)"),
}

data class UserSettings(
    val displayName: String = "",
    val statusText: String = "Available nearby & online",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val allowClipboardReceive: Boolean = true,
    val autoAcceptTrusted: Boolean = true,
    val discoverableNearby: Boolean = true,
    val wifiDirectEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val mediaCompression: Boolean = true,
    val originalQualityFiles: Boolean = false,
    val audioQuality: AudioQuality = AudioQuality.BALANCED,
    val handsFreeWalkie: Boolean = false,
)

class PreferencesRepository(private val context: Context) {
    private val dataStore = context.applicationContext.relayPrefsDataStore

    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val themeRaw = prefs[KEY_THEME] ?: ThemeMode.SYSTEM.name
        val audioRaw = prefs[KEY_AUDIO_QUALITY] ?: AudioQuality.BALANCED.name
        UserSettings(
            displayName = prefs[KEY_DISPLAY_NAME] ?: "",
            statusText = prefs[KEY_STATUS] ?: "Available nearby & online",
            themeMode = enumValues<ThemeMode>().firstOrNull { it.name == themeRaw } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
            allowClipboardReceive = prefs[KEY_CLIPBOARD_RECEIVE] ?: true,
            autoAcceptTrusted = prefs[KEY_AUTO_TRUSTED] ?: true,
            discoverableNearby = prefs[KEY_DISCOVERABLE] ?: true,
            wifiDirectEnabled = prefs[KEY_WIFI_DIRECT] ?: true,
            notificationsEnabled = prefs[KEY_NOTIFICATIONS] ?: true,
            mediaCompression = prefs[KEY_MEDIA_COMPRESSION] ?: true,
            originalQualityFiles = prefs[KEY_ORIGINAL_FILES] ?: false,
            audioQuality = enumValues<AudioQuality>().firstOrNull { it.name == audioRaw } ?: AudioQuality.BALANCED,
            handsFreeWalkie = prefs[KEY_HANDS_FREE] ?: false,
        )
    }

    suspend fun updateDisplayName(name: String) = dataStore.edit { it[KEY_DISPLAY_NAME] = name.trim().take(40) }
    suspend fun updateStatusText(status: String) = dataStore.edit { it[KEY_STATUS] = status.trim().take(120) }
    suspend fun updateThemeMode(mode: ThemeMode) = dataStore.edit { it[KEY_THEME] = mode.name }
    suspend fun updateDynamicColor(enabled: Boolean) = dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    suspend fun updateClipboardReceive(enabled: Boolean) = dataStore.edit { it[KEY_CLIPBOARD_RECEIVE] = enabled }
    suspend fun updateAutoAcceptTrusted(enabled: Boolean) = dataStore.edit { it[KEY_AUTO_TRUSTED] = enabled }
    suspend fun updateDiscoverable(enabled: Boolean) = dataStore.edit { it[KEY_DISCOVERABLE] = enabled }
    suspend fun updateWifiDirect(enabled: Boolean) = dataStore.edit { it[KEY_WIFI_DIRECT] = enabled }
    suspend fun updateNotifications(enabled: Boolean) = dataStore.edit { it[KEY_NOTIFICATIONS] = enabled }
    suspend fun updateMediaCompression(enabled: Boolean) = dataStore.edit { it[KEY_MEDIA_COMPRESSION] = enabled }
    suspend fun updateOriginalQualityFiles(enabled: Boolean) = dataStore.edit { it[KEY_ORIGINAL_FILES] = enabled }
    suspend fun updateAudioQuality(quality: AudioQuality) = dataStore.edit { it[KEY_AUDIO_QUALITY] = quality.name }
    suspend fun updateHandsFreeWalkie(enabled: Boolean) = dataStore.edit { it[KEY_HANDS_FREE] = enabled }

    companion object {
        private val KEY_DISPLAY_NAME = stringPreferencesKey("display_name")
        private val KEY_STATUS = stringPreferencesKey("status_text")
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_CLIPBOARD_RECEIVE = booleanPreferencesKey("clipboard_receive")
        private val KEY_AUTO_TRUSTED = booleanPreferencesKey("auto_accept_trusted")
        private val KEY_DISCOVERABLE = booleanPreferencesKey("discoverable_nearby")
        private val KEY_WIFI_DIRECT = booleanPreferencesKey("wifi_direct_enabled")
        private val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        private val KEY_MEDIA_COMPRESSION = booleanPreferencesKey("media_compression")
        private val KEY_ORIGINAL_FILES = booleanPreferencesKey("original_quality_files")
        private val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_HANDS_FREE = booleanPreferencesKey("hands_free_walkie")
    }
}
