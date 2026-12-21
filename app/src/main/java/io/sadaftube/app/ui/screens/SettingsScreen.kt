package io.sadaftube.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.sadaftube.app.R
import io.sadaftube.app.data.auth.GoogleSession
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.ThemeMode
import io.sadaftube.app.ui.theme.BidiUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onSponsorBlockCategoriesChange: (Set<String>) -> Unit = {},
    onOriginalAudioLockChange: (Boolean) -> Unit = {},
    onDefaultQualityChange: (Int) -> Unit = {},
    onDefaultSpeedChange: (Float) -> Unit = {},
    onAutoRotateFullscreenChange: (Boolean) -> Unit = {},
    onDoubleTapSeekChange: (Int) -> Unit = {},
    onKeepScreenOnChange: (Boolean) -> Unit = {},
    onTextScaleChange: (Float) -> Unit = {},
    onAutoplayNextChange: (Boolean) -> Unit = {},
    onClearStreamCache: () -> Unit = {},
    session: GoogleSession? = null,
    savedSession: GoogleSession? = null,
    onSaveAccountToggle: (Boolean) -> Unit = {},
    onRestoreSavedAccountClick: () -> Unit = {},
    onForgetSavedAccountClick: () -> Unit = {},
    onSignInClick: () -> Unit = {},
    onRefreshAccountClick: (suspend () -> Boolean)? = null,
    onSignOutClick: () -> Unit = {},
    onCheckUpdates: (suspend () -> Result<io.sadaftube.app.data.network.UpdateCheckResult>)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var isRefreshingAccount by remember { mutableStateOf(false) }
    var isCheckingUpdates by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<io.sadaftube.app.data.network.UpdateCheckResult?>(null) }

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
            if (session != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!session.accountAvatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = session.accountAvatarUrl,
                                    contentDescription = session.accountName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = BidiUtils.isolate(
                                            session.accountName?.takeIf { it.isNotBlank() }
                                                ?: stringResource(R.string.google_signed_in)
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (!session.accountHandle.isNullOrBlank()) {
                                    Text(
                                        text = BidiUtils.ltr(session.accountHandle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.google_signed_in),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.save_account_quick_signin_title),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = stringResource(R.string.save_account_quick_signin_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.saveAccountForQuickSignIn,
                                onCheckedChange = onSaveAccountToggle
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (onRefreshAccountClick != null) {
                                OutlinedButton(
                                    enabled = !isRefreshingAccount,
                                    onClick = {
                                        isRefreshingAccount = true
                                        scope.launch {
                                            val ok = onRefreshAccountClick.invoke()
                                            isRefreshingAccount = false
                                            Toast.makeText(
                                                context,
                                                context.getString(
                                                    if (ok) R.string.account_refreshed else R.string.account_refresh_failed
                                                ),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.refresh_account), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = { showSignOutConfirm = true },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.sign_out_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else if (savedSession != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!savedSession.accountAvatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = savedSession.accountAvatarUrl,
                                    contentDescription = savedSession.accountName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = BidiUtils.isolate(
                                        savedSession.accountName?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.saved_account_label)
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!savedSession.accountHandle.isNullOrBlank()) {
                                    Text(
                                        text = BidiUtils.ltr(savedSession.accountHandle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.saved_account_ready),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        androidx.compose.material3.Button(
                            onClick = onRestoreSavedAccountClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.quick_sign_in_action))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onSignInClick,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.use_another_account), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onForgetSavedAccountClick,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.forget_saved_account), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.guest_mode)) },
                    supportingContent = { Text(stringResource(R.string.google_sign_in)) },
                    leadingContent = {
                        Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(36.dp))
                    },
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

            SectionHeader(stringResource(R.string.features_section))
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
            if (settings.sponsorBlockEnabled) {
                val allCategories = listOf("sponsor", "selfpromo", "interaction", "intro", "outro")
                allCategories.forEach { cat ->
                    val selected = cat in settings.sponsorBlockCategories
                    ListItem(
                        headlineContent = { Text(stringResource(sponsorCategoryLabel(cat))) },
                        trailingContent = {
                            Switch(
                                checked = selected,
                                onCheckedChange = { on ->
                                    onSponsorBlockCategoriesChange(
                                        if (on) settings.sponsorBlockCategories + cat
                                        else settings.sponsorBlockCategories - cat
                                    )
                                }
                            )
                        }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.playback_section))
            ListItem(
                headlineContent = { Text(stringResource(R.string.original_audio_lock_title)) },
                supportingContent = { Text(stringResource(R.string.original_audio_lock_desc)) },
                trailingContent = {
                    Switch(checked = settings.originalAudioLock, onCheckedChange = onOriginalAudioLockChange)
                }
            )

            Text(
                text = stringResource(R.string.default_quality),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                listOf(360, 480, 720, 1080, 1440, 2160).forEach { h ->
                    FilterChip(
                        selected = settings.defaultQualityHeight == h,
                        onClick = { onDefaultQualityChange(h) },
                        label = { Text(BidiUtils.ltr("${h}p")) }
                    )
                }
            }

            Text(
                text = stringResource(R.string.default_speed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                    FilterChip(
                        selected = settings.defaultPlaybackSpeed == spd,
                        onClick = { onDefaultSpeedChange(spd) },
                        label = { Text(BidiUtils.ltr("${spd}x")) }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.accessibility_section))
            ListItem(
                headlineContent = { Text(stringResource(R.string.auto_rotate_fullscreen_title)) },
                supportingContent = { Text(stringResource(R.string.auto_rotate_fullscreen_desc)) },
                trailingContent = {
                    Switch(
                        checked = settings.autoRotateFullscreen,
                        onCheckedChange = onAutoRotateFullscreenChange
                    )
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.keep_screen_on_title)) },
                supportingContent = { Text(stringResource(R.string.keep_screen_on_desc)) },
                trailingContent = {
                    Switch(
                        checked = settings.keepScreenOn,
                        onCheckedChange = onKeepScreenOnChange
                    )
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.autoplay_next_title)) },
                supportingContent = { Text(stringResource(R.string.autoplay_next_desc)) },
                trailingContent = {
                    Switch(checked = settings.autoplayNext, onCheckedChange = onAutoplayNextChange)
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.open_youtube_links_title)) },
                supportingContent = { Text(stringResource(R.string.open_youtube_links_desc)) },
                modifier = Modifier.clickable {
                    val pkgUri = android.net.Uri.parse("package:${context.packageName}")
                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri)
                    } else {
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                            )
                        }
                    }
                }
            )
            Text(
                text = stringResource(R.string.text_size_title),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                listOf(0.85f, 1.0f, 1.15f, 1.3f, 1.5f).forEach { sc ->
                    FilterChip(
                        selected = settings.textScale == sc,
                        onClick = { onTextScaleChange(sc) },
                        label = { Text(BidiUtils.ltr("${(sc * 100).toInt()}%")) }
                    )
                }
            }
            Text(
                text = stringResource(R.string.double_tap_seek_title),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                listOf(5, 10, 15, 30).forEach { sec ->
                    FilterChip(
                        selected = settings.doubleTapSeekSeconds == sec,
                        onClick = { onDoubleTapSeekChange(sec) },
                        label = { Text(BidiUtils.ltr("${sec}s")) }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader(stringResource(R.string.diagnostics_section))
            if (onCheckUpdates != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.check_updates)) },
                    supportingContent = {
                        Text(
                            if (isCheckingUpdates) stringResource(R.string.checking_updates)
                            else stringResource(R.string.extractor_version_label)
                        )
                    },
                    modifier = Modifier.clickable(enabled = !isCheckingUpdates) {
                        isCheckingUpdates = true
                        scope.launch {
                            onCheckUpdates.invoke().onSuccess { res ->
                                updateResult = res
                            }
                            isCheckingUpdates = false
                        }
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.extractor_version_label)) },
                supportingContent = { Text(stringResource(R.string.extractor_update_desc)) },
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/TeamNewPipe/NewPipeExtractor/releases")
                            )
                        )
                    }
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.clear_stream_cache)) },
                modifier = Modifier.clickable {
                    onClearStreamCache()
                    Toast.makeText(context, context.getString(R.string.cache_cleared), Toast.LENGTH_SHORT).show()
                }
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.open_source_licenses)) },
                supportingContent = { Text("GPL-3.0 • Apache-2.0 • SIL OFL-1.1") },
                modifier = Modifier.clickable { showLicensesDialog = true }
            )
        }
    }

    updateResult?.let { info ->
        AlertDialog(
            onDismissRequest = { updateResult = null },
            title = {
                Text(
                    stringResource(
                        if (info.appUpdateAvailable || info.extractorUpdateAvailable) R.string.update_available
                        else R.string.up_to_date
                    )
                )
            },
            text = {
                Text(
                    text = buildString {
                        append("App: ${info.currentAppVersion}")
                        if (info.latestAppVersion != null) append(" → Latest: ${info.latestAppVersion}")
                        append("\nNewPipeExtractor: ${info.currentExtractorVersion}")
                        if (info.latestExtractorVersion != null) append(" → Latest: ${info.latestExtractorVersion}")
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                val url = info.apkDownloadUrl ?: info.releasePageUrl
                if (info.appUpdateAvailable && !url.isNullOrBlank()) {
                    TextButton(
                        onClick = {
                            updateResult = null
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    ) {
                        Text(stringResource(R.string.download_update_apk))
                    }
                } else {
                    TextButton(onClick = { updateResult = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            },
            dismissButton = {
                if (info.appUpdateAvailable) {
                    TextButton(onClick = { updateResult = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text(stringResource(R.string.open_source_licenses)) },
            text = {
                Text(
                    text = """
                        • RedTube — GPL-3.0
                        • NewPipeExtractor (v0.27.2) — GPL-3.0
                        • QuackJS (v0.1.4, MetrolistGroup) — GPL-3.0
                        • AndroidX Compose, Media3, Room, DataStore, WorkManager, Navigation — Apache-2.0
                        • OkHttp (4.12.0) — Apache-2.0
                        • Coil 3 (3.1.0) — Apache-2.0
                        • Kotlin & kotlinx.serialization / Coroutines — Apache-2.0
                        • Vazirmatn Font (v33.003) — SIL OFL-1.1
                    """.trimIndent(),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        if (settings.saveAccountForQuickSignIn) R.string.sign_out_confirm_saved_body
                        else R.string.sign_out_confirm_body
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOutClick()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.sign_out_action),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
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

private fun sponsorCategoryLabel(category: String): Int = when (category) {
    "selfpromo" -> R.string.sb_cat_selfpromo
    "interaction" -> R.string.sb_cat_interaction
    "intro" -> R.string.sb_cat_intro
    "outro" -> R.string.sb_cat_outro
    else -> R.string.sb_cat_sponsor
}
