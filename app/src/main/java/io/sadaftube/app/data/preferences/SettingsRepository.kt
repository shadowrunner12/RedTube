package io.sadaftube.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "sadaftube_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val SHOW_SHORTS = booleanPreferencesKey("show_shorts")
        val SHOW_MUSIC_MODE = booleanPreferencesKey("show_music_mode")
        val SHOW_DISLIKES = booleanPreferencesKey("show_dislikes")
        val SPONSORBLOCK_ENABLED = booleanPreferencesKey("sponsorblock_enabled")
        val SPONSORBLOCK_CATEGORIES = stringSetPreferencesKey("sponsorblock_categories")
        val ORIGINAL_AUDIO_LOCK = booleanPreferencesKey("original_audio_lock")
        val DEFAULT_QUALITY_HEIGHT = intPreferencesKey("default_quality_height")
        val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val AUTO_ROTATE_FULLSCREEN = booleanPreferencesKey("auto_rotate_fullscreen")
        val DOUBLE_TAP_SEEK_SECONDS = intPreferencesKey("double_tap_seek_seconds")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val AUTOPLAY_NEXT = booleanPreferencesKey("autoplay_next")
        val SAVE_ACCOUNT_QUICK_SIGN_IN = booleanPreferencesKey("save_account_quick_sign_in")
        val INCOGNITO_MODE = booleanPreferencesKey("incognito_mode")
        val MUSIC_MODE_ACTIVE = booleanPreferencesKey("music_mode_active")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
    }

    val recentSearchesFlow: Flow<List<String>> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.RECENT_SEARCHES]
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
    }

    suspend fun recordSearchQuery(query: String, incognito: Boolean) {
        if (incognito) return
        val clean = query.trim().replace("\n", " ")
        if (clean.isEmpty()) return
        context.settingsDataStore.edit { prefs ->
            val existing = prefs[Keys.RECENT_SEARCHES]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
                .orEmpty()
            prefs[Keys.RECENT_SEARCHES] = (listOf(clean) + existing).take(15).joinToString("\n")
        }
    }

    suspend fun removeSearchQuery(query: String) {
        context.settingsDataStore.edit { prefs ->
            val filtered = prefs[Keys.RECENT_SEARCHES]
                ?.split("\n")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(query, ignoreCase = true) }
                .orEmpty()
            prefs[Keys.RECENT_SEARCHES] = filtered.joinToString("\n")
        }
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM)
        AppSettings(
            themeMode = theme,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            languageTag = prefs[Keys.LANGUAGE_TAG] ?: "",
            showShorts = prefs[Keys.SHOW_SHORTS] ?: true,
            showMusicMode = prefs[Keys.SHOW_MUSIC_MODE] ?: true,
            showDislikes = prefs[Keys.SHOW_DISLIKES] ?: true,
            sponsorBlockEnabled = prefs[Keys.SPONSORBLOCK_ENABLED] ?: true,
            sponsorBlockCategories = prefs[Keys.SPONSORBLOCK_CATEGORIES]
                ?: setOf("sponsor", "selfpromo", "interaction", "intro", "outro"),
            originalAudioLock = prefs[Keys.ORIGINAL_AUDIO_LOCK] ?: true,
            defaultQualityHeight = prefs[Keys.DEFAULT_QUALITY_HEIGHT] ?: 720,
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1.0f,
            autoRotateFullscreen = prefs[Keys.AUTO_ROTATE_FULLSCREEN] ?: true,
            doubleTapSeekSeconds = prefs[Keys.DOUBLE_TAP_SEEK_SECONDS] ?: 10,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            textScale = prefs[Keys.TEXT_SCALE] ?: 1.0f,
            autoplayNext = prefs[Keys.AUTOPLAY_NEXT] ?: false,
            saveAccountForQuickSignIn = prefs[Keys.SAVE_ACCOUNT_QUICK_SIGN_IN] ?: true,
            incognitoMode = prefs[Keys.INCOGNITO_MODE] ?: false,
            musicModeActive = prefs[Keys.MUSIC_MODE_ACTIVE] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setLanguageTag(tag: String) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE_TAG] = tag }
    }

    suspend fun setShowShorts(show: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SHORTS] = show }
    }

    suspend fun setShowMusicMode(show: Boolean) {
        context.settingsDataStore.edit {
            it[Keys.SHOW_MUSIC_MODE] = show
            if (!show) it[Keys.MUSIC_MODE_ACTIVE] = false
        }
    }

    suspend fun setShowDislikes(show: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_DISLIKES] = show }
    }

    suspend fun setSponsorBlockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SPONSORBLOCK_ENABLED] = enabled }
    }

    suspend fun setSponsorBlockCategories(categories: Set<String>) {
        context.settingsDataStore.edit { it[Keys.SPONSORBLOCK_CATEGORIES] = categories }
    }

    suspend fun setOriginalAudioLock(locked: Boolean) {
        context.settingsDataStore.edit { it[Keys.ORIGINAL_AUDIO_LOCK] = locked }
    }

    suspend fun setDefaultQualityHeight(height: Int) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_QUALITY_HEIGHT] = height }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed }
    }

    suspend fun setAutoRotateFullscreen(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_ROTATE_FULLSCREEN] = enabled }
    }

    suspend fun setDoubleTapSeekSeconds(seconds: Int) {
        context.settingsDataStore.edit { it[Keys.DOUBLE_TAP_SEEK_SECONDS] = seconds }
    }

    suspend fun setTextScale(scale: Float) {
        context.settingsDataStore.edit { it[Keys.TEXT_SCALE] = scale }
    }

    suspend fun setSaveAccountForQuickSignIn(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SAVE_ACCOUNT_QUICK_SIGN_IN] = enabled }
    }

    suspend fun setAutoplayNext(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTOPLAY_NEXT] = enabled }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setIncognitoMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.INCOGNITO_MODE] = enabled }
    }

    suspend fun setMusicModeActive(active: Boolean) {
        context.settingsDataStore.edit { it[Keys.MUSIC_MODE_ACTIVE] = active }
    }
}
