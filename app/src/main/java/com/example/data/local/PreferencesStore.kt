package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.digitalPrefs by preferencesDataStore(name = "digital_settings")

const val DEFAULT_SERVER_URL = "https://composure-hatchet-parasail.ngrok-free.dev"

data class StoredPrefs(
    val serverBaseUrl: String = DEFAULT_SERVER_URL,
    val language: AppLanguage = AppLanguage.AR,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val currentUserId: String? = null,
    val currentUserName: String? = null,
    val currentUserEmail: String? = null,
    val currentUserUsername: String? = null,
    val currentUserBio: String = "",
    val enterToSend: Boolean = false,
    val hideNotificationPreviews: Boolean = false,
    val autoDownloadWifiOnly: Boolean = true,
    val appLockEnabled: Boolean = false,
    val strictProtectMode: Boolean = false,
    val silenceUnknownCallers: Boolean = false,
    val readReceiptsEnabled: Boolean = true,
    val lastSeenVisibility: String = "contacts",
    val keepArchivedOnNewMsg: Boolean = true,
    val dataSaverCalls: Boolean = false,
)

class PreferencesStore(private val context: Context) {
    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_base_url")
        val LANGUAGE = stringPreferencesKey("app_language")
        val THEME = stringPreferencesKey("app_theme")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_USERNAME = stringPreferencesKey("user_username")
        val USER_BIO = stringPreferencesKey("user_bio")
        val ENTER_TO_SEND = booleanPreferencesKey("enter_to_send")
        val HIDE_PREVIEWS = booleanPreferencesKey("hide_previews")
        val AUTO_DOWNLOAD_WIFI = booleanPreferencesKey("auto_download_wifi")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val STRICT_PROTECT = booleanPreferencesKey("strict_protect")
        val SILENCE_UNKNOWN = booleanPreferencesKey("silence_unknown")
        val READ_RECEIPTS = booleanPreferencesKey("read_receipts")
        val LAST_SEEN = stringPreferencesKey("last_seen_vis")
        val KEEP_ARCHIVED = booleanPreferencesKey("keep_archived")
        val DATA_SAVER_CALLS = booleanPreferencesKey("data_saver_calls")
    }

    val prefsFlow: Flow<StoredPrefs> = context.digitalPrefs.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { p ->
        StoredPrefs(
            serverBaseUrl = p[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL,
            language = if (p[Keys.LANGUAGE] == "en") AppLanguage.EN else AppLanguage.AR,
            themeMode = when (p[Keys.THEME]) {
                "light" -> AppThemeMode.LIGHT
                "dark" -> AppThemeMode.DARK
                else -> AppThemeMode.SYSTEM
            },
            accessToken = p[Keys.ACCESS_TOKEN],
            refreshToken = p[Keys.REFRESH_TOKEN],
            currentUserId = p[Keys.USER_ID],
            currentUserName = p[Keys.USER_NAME],
            currentUserEmail = p[Keys.USER_EMAIL],
            currentUserUsername = p[Keys.USER_USERNAME],
            currentUserBio = p[Keys.USER_BIO] ?: "",
            enterToSend = p[Keys.ENTER_TO_SEND] ?: false,
            hideNotificationPreviews = p[Keys.HIDE_PREVIEWS] ?: false,
            autoDownloadWifiOnly = p[Keys.AUTO_DOWNLOAD_WIFI] ?: true,
            appLockEnabled = p[Keys.APP_LOCK] ?: false,
            strictProtectMode = p[Keys.STRICT_PROTECT] ?: false,
            silenceUnknownCallers = p[Keys.SILENCE_UNKNOWN] ?: false,
            readReceiptsEnabled = p[Keys.READ_RECEIPTS] ?: true,
            lastSeenVisibility = p[Keys.LAST_SEEN] ?: "contacts",
            keepArchivedOnNewMsg = p[Keys.KEEP_ARCHIVED] ?: true,
            dataSaverCalls = p[Keys.DATA_SAVER_CALLS] ?: false,
        )
    }

    suspend fun setServerBaseUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        context.digitalPrefs.edit { it[Keys.SERVER_URL] = normalized }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.digitalPrefs.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        val value = when (mode) {
            AppThemeMode.LIGHT -> "light"
            AppThemeMode.DARK -> "dark"
            AppThemeMode.SYSTEM -> "system"
        }
        context.digitalPrefs.edit { it[Keys.THEME] = value }
    }

    suspend fun saveSession(
        accessToken: String,
        refreshToken: String,
        userId: String,
        displayName: String,
        email: String?,
        username: String?,
        bio: String,
    ) {
        context.digitalPrefs.edit {
            it[Keys.ACCESS_TOKEN] = accessToken
            it[Keys.REFRESH_TOKEN] = refreshToken
            it[Keys.USER_ID] = userId
            it[Keys.USER_NAME] = displayName
            if (email != null) it[Keys.USER_EMAIL] = email else it.remove(Keys.USER_EMAIL)
            if (username != null) it[Keys.USER_USERNAME] = username else it.remove(Keys.USER_USERNAME)
            it[Keys.USER_BIO] = bio
        }
    }

    suspend fun clearSession() {
        context.digitalPrefs.edit {
            it.remove(Keys.ACCESS_TOKEN)
            it.remove(Keys.REFRESH_TOKEN)
            it.remove(Keys.USER_ID)
            it.remove(Keys.USER_NAME)
            it.remove(Keys.USER_EMAIL)
            it.remove(Keys.USER_USERNAME)
            it.remove(Keys.USER_BIO)
        }
    }

    suspend fun updateBooleanSetting(keyName: String, value: Boolean) {
        context.digitalPrefs.edit {
            when (keyName) {
                "enter_to_send" -> it[Keys.ENTER_TO_SEND] = value
                "hide_previews" -> it[Keys.HIDE_PREVIEWS] = value
                "auto_download_wifi" -> it[Keys.AUTO_DOWNLOAD_WIFI] = value
                "app_lock" -> it[Keys.APP_LOCK] = value
                "strict_protect" -> it[Keys.STRICT_PROTECT] = value
                "silence_unknown" -> it[Keys.SILENCE_UNKNOWN] = value
                "read_receipts" -> it[Keys.READ_RECEIPTS] = value
                "keep_archived" -> it[Keys.KEEP_ARCHIVED] = value
                "data_saver_calls" -> it[Keys.DATA_SAVER_CALLS] = value
            }
        }
    }

    suspend fun setLastSeenVisibility(value: String) {
        context.digitalPrefs.edit { it[Keys.LAST_SEEN] = value }
    }
}
