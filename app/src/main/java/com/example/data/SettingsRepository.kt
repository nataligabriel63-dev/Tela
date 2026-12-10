package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AudioSourceMode
import com.example.model.BitrateOption
import com.example.model.FrameRateOption
import com.example.model.RecordingSettings
import com.example.model.VideoResolution
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "telacast_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AUDIO_MODE = stringPreferencesKey("audio_mode")
        val RESOLUTION = stringPreferencesKey("resolution")
        val FRAME_RATE = stringPreferencesKey("frame_rate")
        val BITRATE = stringPreferencesKey("bitrate")
        val INTERNAL_GAIN = floatPreferencesKey("internal_gain")
        val MIC_GAIN = floatPreferencesKey("mic_gain")
        val COUNTDOWN_SECONDS = intPreferencesKey("countdown_seconds")
        val FLOATING_MENU_ENABLED = booleanPreferencesKey("floating_menu_enabled")
    }

    val settingsFlow: Flow<RecordingSettings> = context.settingsDataStore.data.map { prefs ->
        val defaultAudio = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            AudioSourceMode.INTERNAL_AND_MIC
        } else {
            AudioSourceMode.MIC
        }

        val audioMode = prefs[Keys.AUDIO_MODE]?.let { name ->
            runCatching { AudioSourceMode.valueOf(name) }.getOrNull()
        }?.let { mode ->
            if (mode.requiresApi29 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                AudioSourceMode.MIC
            } else {
                mode
            }
        } ?: defaultAudio

        val resolution = prefs[Keys.RESOLUTION]?.let {
            runCatching { VideoResolution.valueOf(it) }.getOrNull()
        } ?: VideoResolution.FHD_1080

        val frameRate = prefs[Keys.FRAME_RATE]?.let {
            runCatching { FrameRateOption.valueOf(it) }.getOrNull()
        } ?: FrameRateOption.FPS_60

        val bitrate = prefs[Keys.BITRATE]?.let {
            runCatching { BitrateOption.valueOf(it) }.getOrNull()
        } ?: BitrateOption.HIGH_10M

        RecordingSettings(
            audioMode = audioMode,
            resolution = resolution,
            frameRate = frameRate,
            bitrate = bitrate,
            internalGain = prefs[Keys.INTERNAL_GAIN] ?: 1.0f,
            micGain = prefs[Keys.MIC_GAIN] ?: 1.0f,
            countdownSeconds = prefs[Keys.COUNTDOWN_SECONDS] ?: 3,
            floatingMenuEnabled = prefs[Keys.FLOATING_MENU_ENABLED] ?: true,
        )
    }

    suspend fun updateSettings(transform: (RecordingSettings) -> RecordingSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = RecordingSettings(
                audioMode = prefs[Keys.AUDIO_MODE]?.let { runCatching { AudioSourceMode.valueOf(it) }.getOrNull() }
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AudioSourceMode.INTERNAL_AND_MIC else AudioSourceMode.MIC,
                resolution = prefs[Keys.RESOLUTION]?.let { runCatching { VideoResolution.valueOf(it) }.getOrNull() }
                    ?: VideoResolution.FHD_1080,
                frameRate = prefs[Keys.FRAME_RATE]?.let { runCatching { FrameRateOption.valueOf(it) }.getOrNull() }
                    ?: FrameRateOption.FPS_60,
                bitrate = prefs[Keys.BITRATE]?.let { runCatching { BitrateOption.valueOf(it) }.getOrNull() }
                    ?: BitrateOption.HIGH_10M,
                internalGain = prefs[Keys.INTERNAL_GAIN] ?: 1.0f,
                micGain = prefs[Keys.MIC_GAIN] ?: 1.0f,
                countdownSeconds = prefs[Keys.COUNTDOWN_SECONDS] ?: 3,
                floatingMenuEnabled = prefs[Keys.FLOATING_MENU_ENABLED] ?: true,
            )
            val next = transform(current)
            prefs[Keys.AUDIO_MODE] = next.audioMode.name
            prefs[Keys.RESOLUTION] = next.resolution.name
            prefs[Keys.FRAME_RATE] = next.frameRate.name
            prefs[Keys.BITRATE] = next.bitrate.name
            prefs[Keys.INTERNAL_GAIN] = next.internalGain.coerceIn(0f, 1.5f)
            prefs[Keys.MIC_GAIN] = next.micGain.coerceIn(0f, 1.5f)
            prefs[Keys.COUNTDOWN_SECONDS] = next.countdownSeconds
            prefs[Keys.FLOATING_MENU_ENABLED] = next.floatingMenuEnabled
        }
    }
}
