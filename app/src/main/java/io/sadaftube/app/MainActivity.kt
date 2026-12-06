package io.sadaftube.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.ui.components.FullPlayerOverlay
import io.sadaftube.app.ui.components.MiniPlayerBar
import io.sadaftube.app.ui.screens.ChannelScreen
import io.sadaftube.app.ui.screens.HomeScreen
import io.sadaftube.app.ui.screens.LibraryScreen
import io.sadaftube.app.ui.screens.SearchScreen
import io.sadaftube.app.ui.screens.SettingsScreen
import io.sadaftube.app.ui.screens.ShortsPlaceholderScreen
import io.sadaftube.app.ui.screens.SubscriptionsScreen
import io.sadaftube.app.ui.theme.SadafTubeTheme
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val SHORTS = "shorts"
    const val SUBSCRIPTIONS = "subscriptions"
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val CHANNEL = "channel/{channelId}"
    fun channelRoute(channelId: String) = "channel/${Uri.encode(channelId)}"
}

private data class BottomNavTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector
)

class MainActivity : AppCompatActivity() {

    private val appContainer: AppContainer
        get() = (application as SadafTubeApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLink(intent)

        setContent {
            val settings by appContainer.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
            val playerState by appContainer.playerController.uiState.collectAsState()

            LaunchedEffect(settings) {
                appContainer.playerController.updateSettings(settings)
            }

            SadafTubeTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor
            ) {
                SadafTubeRoot(
                    container = appContainer,
                    settings = settings,
                    playerState = playerState,
                    onApplyLanguage = { tag -> applyLanguage(tag) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        val videoId = appContainer.extractorService.extractVideoId(data) ?: return
        appContainer.playerController.playVideo(
            VideoItem(
                id = videoId,
                title = "",
                channelName = "",
                thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            )
        )
    }

    private fun applyLanguage(tag: String) {
        val locales = if (tag.isBlank()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

@Composable
private fun SadafTubeRoot(
    container: AppContainer,
    settings: AppSettings,
    playerState: io.sadaftube.app.player.PlayerUiState,
    onApplyLanguage: (String) -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val tabs = buildList {
        add(BottomNavTab(Routes.HOME, R.string.nav_home, Icons.Rounded.Home))
        if (settings.showShorts) {
            add(BottomNavTab(Routes.SHORTS, R.string.nav_shorts, Icons.Rounded.Whatshot))
        }
        add(BottomNavTab(Routes.SUBSCRIPTIONS, R.string.nav_subscriptions, Icons.Rounded.Subscriptions))
        add(BottomNavTab(Routes.LIBRARY, R.string.nav_library, Icons.Rounded.VideoLibrary))
    }

    val showBottomBar = currentRoute in setOf(Routes.HOME, Routes.SHORTS, Routes.SUBSCRIPTIONS, Routes.LIBRARY)

    BackHandler(enabled = playerState.isExpanded) {
        if (playerState.isFullscreen) {
            container.playerController.toggleFullscreen()
        } else {
            container.playerController.minimizePlayer()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    AnimatedVisibility(
                        visible = playerState.currentVideo != null && !playerState.isExpanded,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut()
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            onExpand = { container.playerController.expandPlayer() },
                            onTogglePlayPause = { container.playerController.togglePlayPause() },
                            onClose = { container.playerController.closePlayer() }
                        )
                    }
                    if (showBottomBar) {
                        NavigationBar {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        extractorService = container.extractorService,
                        settings = settings,
                        onToggleMusicMode = { active ->
                            scope.launch { container.settingsRepository.setMusicModeActive(active) }
                        },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(
                                video = video,
                                audioOnly = settings.musicModeActive
                            )
                        }
                    )
                }
                composable(Routes.SHORTS) {
                    ShortsPlaceholderScreen()
                }
                composable(Routes.SUBSCRIPTIONS) {
                    SubscriptionsScreen(
                        libraryRepository = container.libraryRepository,
                        rssFeedFetcher = container.rssFeedFetcher,
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        }
                    )
                }
                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        libraryRepository = container.libraryRepository,
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        }
                    )
                }
                composable(Routes.SEARCH) {
                    SearchScreen(
                        extractorService = container.extractorService,
                        musicMode = settings.musicModeActive,
                        onBack = { navController.popBackStack() },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        }
                    )
                }
                composable(
                    route = Routes.CHANNEL,
                    arguments = listOf(navArgument("channelId") { type = NavType.StringType })
                ) { entry ->
                    val chId = Uri.decode(entry.arguments?.getString("channelId").orEmpty())
                    ChannelScreen(
                        channelIdOrUrl = chId,
                        extractorService = container.extractorService,
                        libraryRepository = container.libraryRepository,
                        onBack = { navController.popBackStack() },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        }
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        onBack = { navController.popBackStack() },
                        onThemeModeChange = { scope.launch { container.settingsRepository.setThemeMode(it) } },
                        onDynamicColorChange = { scope.launch { container.settingsRepository.setDynamicColor(it) } },
                        onLanguageChange = { tag ->
                            scope.launch { container.settingsRepository.setLanguageTag(tag) }
                            onApplyLanguage(tag)
                        },
                        onShowShortsChange = { scope.launch { container.settingsRepository.setShowShorts(it) } },
                        onShowMusicModeChange = { scope.launch { container.settingsRepository.setShowMusicMode(it) } },
                        onShowDislikesChange = { scope.launch { container.settingsRepository.setShowDislikes(it) } },
                        onSponsorBlockChange = { scope.launch { container.settingsRepository.setSponsorBlockEnabled(it) } },
                        onOriginalAudioLockChange = { scope.launch { container.settingsRepository.setOriginalAudioLock(it) } }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = playerState.currentVideo != null && playerState.isExpanded,
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut()
        ) {
            FullPlayerOverlay(
                state = playerState,
                settings = settings,
                exoPlayer = container.playerController.exoPlayer,
                libraryRepository = container.libraryRepository,
                onMinimize = { container.playerController.minimizePlayer() },
                onToggleFullscreen = { container.playerController.toggleFullscreen() },
                onSelectQuality = { container.playerController.selectQuality(it) },
                onSelectSpeed = { container.playerController.setPlaybackSpeed(it) },
                onSeekBy = { delta -> container.playerController.seekBy(delta) },
                onToggleOriginalAudio = { locked ->
                    scope.launch { container.settingsRepository.setOriginalAudioLock(locked) }
                },
                onUndoSponsorSkip = { container.playerController.undoSponsorSkip() },
                onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                onPlayRelated = { related ->
                    container.playerController.playVideo(related, audioOnly = settings.musicModeActive)
                },
                onRetry = { container.playerController.retryCurrent() },
                onOpenSettings = {
                    container.playerController.minimizePlayer()
                    navController.navigate(Routes.SETTINGS)
                }
            )
        }
    }
}
