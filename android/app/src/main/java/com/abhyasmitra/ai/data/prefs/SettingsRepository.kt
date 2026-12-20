package com.abhyasmitra.ai.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.abhyasmitra.ai.BuildConfig
import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.domain.model.AppSettings
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.OnDeviceModelTier
import com.abhyasmitra.ai.domain.model.ProcessingMode
import com.abhyasmitra.ai.domain.model.SummaryLength
import com.abhyasmitra.ai.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "abhyasmitra_settings")

class SettingsRepository(
    context: Context,
    private val defaultBaseUrl: String = BuildConfig.DEFAULT_BASE_URL,
) {
    private val dataStore = context.applicationContext.settingsDataStore

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val LANGUAGE = stringPreferencesKey("language")
        val THEME = stringPreferencesKey("theme")
        val SUMMARY_LENGTH = stringPreferencesKey("summary_length")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val PROCESSING_MODE = stringPreferencesKey("processing_mode")
        val ON_DEVICE_MODEL_TIER = stringPreferencesKey("on_device_model_tier")
    }

    val settings: Flow<AppSettings> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) emit(emptyPreferences()) else throw throwable
        }
        .map { prefs ->
            AppSettings(
                baseUrl = resolveBaseUrl(prefs[Keys.BASE_URL]),
                language = Language.fromCode(prefs[Keys.LANGUAGE]),
                themeMode = ThemeMode.fromName(prefs[Keys.THEME]),
                summaryLength = SummaryLength.fromCode(prefs[Keys.SUMMARY_LENGTH]),
                clientId = prefs[Keys.CLIENT_ID].orEmpty(),
                processingMode = ProcessingMode.fromName(prefs[Keys.PROCESSING_MODE]),
                onDeviceModelTier = OnDeviceModelTier.fromId(prefs[Keys.ON_DEVICE_MODEL_TIER]),
            )
        }

    suspend fun currentBaseUrl(): String = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { resolveBaseUrl(it[Keys.BASE_URL]) }
        .first()

    private fun resolveBaseUrl(stored: String?): String {
        val candidate = stored?.takeIf { it.isNotBlank() }
        return if (DeviceCapabilityChecker.isProbablyEmulator()) {
            // 127.0.0.1/localhost inside the emulator points at the emulator
            // itself. The host laptop is only reachable at 10.0.2.2, so
            // remap any saved localhost URL instead of failing to connect.
            when {
                candidate == null -> defaultBaseUrl
                candidate.isLocalhostUrl() -> candidate.replaceLocalhostHost()
                else -> candidate
            }
        } else {
            // Physical phone. The Wi-Fi URL works both with and without the USB
            // cable, so prefer it whenever the saved value is one of the known
            // "USB tunnel" defaults. `adb reverse` (127.0.0.1) is only a last
            // resort because it dies the moment the cable is unplugged.
            val usbDefaults = setOf(EMULATOR_DEFAULT_URL, USB_PHONE_DEFAULT_URL)
            if (candidate == null || candidate in usbDefaults) {
                LAN_FALLBACK_URL.takeIf { it.isNotBlank() } ?: USB_PHONE_DEFAULT_URL
            } else {
                candidate
            }
        }
    }

    private fun String.isLocalhostUrl(): Boolean {
        val lower = lowercase()
        return lower.startsWith("http://127.0.0.1") || lower.startsWith("http://localhost")
    }

    /** Keeps the port and path, swaps the host for the emulator's host alias. */
    private fun String.replaceLocalhostHost(): String {
        val lower = lowercase()
        return when {
            lower.startsWith("http://127.0.0.1") -> "http://10.0.2.2" + substring("http://127.0.0.1".length)
            lower.startsWith("http://localhost") -> "http://10.0.2.2" + substring("http://localhost".length)
            else -> this
        }
    }

    companion object {
        private const val EMULATOR_DEFAULT_URL = "http://10.0.2.2:5000/"
        const val USB_PHONE_DEFAULT_URL = "http://127.0.0.1:5000/"

        /** Captured at build time; the laptop's Wi-Fi address if one was found. */
        private val LAN_FALLBACK_URL = BuildConfig.LAN_BASE_URL.trim()
    }

    suspend fun currentSettings(): AppSettings = settings.first()

    suspend fun setBaseUrl(value: String) {
        val normalized = value.trim().let { if (it.endsWith("/")) it else "$it/" }
        dataStore.edit { it[Keys.BASE_URL] = normalized }
    }

    suspend fun setLanguage(language: Language) {
        dataStore.edit { it[Keys.LANGUAGE] = language.apiCode }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setSummaryLength(length: SummaryLength) {
        dataStore.edit { it[Keys.SUMMARY_LENGTH] = length.apiCode }
    }

    suspend fun setProcessingMode(mode: ProcessingMode) {
        dataStore.edit { it[Keys.PROCESSING_MODE] = mode.name }
    }

    suspend fun setOnDeviceModelTier(tier: OnDeviceModelTier) {
        dataStore.edit { it[Keys.ON_DEVICE_MODEL_TIER] = tier.id }
    }

    /** Stable anonymous id used to scope server history without requiring a login. */
    suspend fun clientId(): String {
        val existing = dataStore.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { it[Keys.CLIENT_ID] }
            .first()
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        val updated = dataStore.edit { prefs ->
            if (prefs[Keys.CLIENT_ID].isNullOrBlank()) prefs[Keys.CLIENT_ID] = generated
        }
        return updated[Keys.CLIENT_ID] ?: generated
    }
}
