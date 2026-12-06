package io.sadaftube.app.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.sadaftube.app.R
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit,
    onShowShortsChange: (Boolean) -> Unit,
    onShowMusicModeChange: (Boolean) -> Unit,
    onShowDislikesChange: (Boolean) -> Unit,
    onSponsorBlockChange: (Boolean) -> Unit = {},
    onOriginalAudioLockChange: (Boolean) -> Unit = {},
    isSignedIn: Boolean = false,
    onSignInClick: () -> Unit = {},
    onSignOutClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.settings)) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader(stringResource(R.string.account_section))
            if (isSignedIn) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.google_signed_in)) },
                    supportingContent = { Text(stringResource(R.string.sign_out_wipe)) },
                    modifier = Modifier.clickable(onClick = onSignOutClick)
                )
            } else {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.guest_mode)) },
                    supportingContent = { Text(stringResource(R.string.google_sign_in)) },
                    modifier = Modifier.clickable(onClick = onSignInClick)
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.theme_title))
            ThemeMode.entries.forEach { mode ->
                val labelRes = when (mode) {
                    ThemeMode.SYSTEM -> R.string.theme_system
                    ThemeMode.LIGHT -> R.string.theme_light
                    ThemeMode.DARK -> R.string.theme_dark
                    ThemeMode.AMOLED -> R.string.theme_amoled
                }
                ListItem(
                    headlineContent = { Text(stringResource(labelRes)) },
                    leadingContent = {
                        RadioButton(selected = settings.themeMode == mode, onClick = null)
                    },
                    modifier = Modifier.clickable { onThemeModeChange(mode) }
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.dynamic_color)) },
                    trailingContent = {
                        Switch(checked = settings.dynamicColor, onCheckedChange = onDynamicColorChange)
                    }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.language_title))
            val languages = listOf(
                "" to R.string.language_system,
                "en" to R.string.language_en,
                "fa" to R.string.language_fa
            )
            languages.forEach { (tag, labelRes) ->
                ListItem(
                    headlineContent = { Text(stringResource(labelRes)) },
                    leadingContent = {
                        RadioButton(selected = settings.languageTag == tag, onClick = null)
                    },
                    modifier = Modifier.clickable { onLanguageChange(tag) }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            ListItem(
                headlineContent = { Text(stringResource(R.string.nav_shorts)) },
                trailingContent = {
                    Switch(checked = settings.showShorts, onCheckedChange = onShowShortsChange)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.nav_music_mode)) },
                trailingContent = {
                    Switch(checked = settings.showMusicMode, onCheckedChange = onShowMusicModeChange)
                }
            )
            ListItem(
                headlineContent = { Text("Return YouTube Dislike") },
                trailingContent = {
                    Switch(checked = settings.showDislikes, onCheckedChange = onShowDislikesChange)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.sponsorblock_title)) },
                trailingContent = {
                    Switch(checked = settings.sponsorBlockEnabled, onCheckedChange = onSponsorBlockChange)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.original_audio_lock_title)) },
                supportingContent = { Text(stringResource(R.string.original_audio_lock_desc)) },
                trailingContent = {
                    Switch(checked = settings.originalAudioLock, onCheckedChange = onOriginalAudioLockChange)
                }
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
