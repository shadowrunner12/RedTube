package io.sadaftube.app

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.LocaleListCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil3.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import io.sadaftube.app.domain.model.AppSettings
import io.sadaftube.app.domain.model.VideoItem
import io.sadaftube.app.player.PlaybackService
import io.sadaftube.app.ui.components.FullPlayerOverlay
import io.sadaftube.app.ui.components.MiniPlayerBar
import io.sadaftube.app.ui.screens.ChannelScreen
import io.sadaftube.app.ui.screens.DownloadsTabContent
import io.sadaftube.app.ui.screens.GoogleSignInScreen
import io.sadaftube.app.ui.screens.HomeScreen
import io.sadaftube.app.ui.screens.LibraryScreen
import io.sadaftube.app.ui.screens.PlaylistScreen
import io.sadaftube.app.ui.screens.SearchScreen
import io.sadaftube.app.ui.screens.SettingsScreen
import io.sadaftube.app.ui.screens.ShortsScreen
import io.sadaftube.app.ui.screens.SubscriptionsScreen
import io.sadaftube.app.ui.theme.BidiUtils
import io.sadaftube.app.ui.theme.SadafTubeTheme
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val SHORTS = "shorts"
    const val SUBSCRIPTIONS = "subscriptions"
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val SIGN_IN = "sign_in"
    const val CHANNEL = "channel/{channelId}"
    const val PLAYLIST = "playlist/{playlistId}"
    fun channelRoute(channelId: String) = "channel/${Uri.encode(channelId)}"
    fun playlistRoute(playlistId: String) = "playlist/${Uri.encode(playlistId)}"
}

private data class BottomNavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : AppCompatActivity() {

    private val appContainer: AppContainer
        get() = (application as SadafTubeApp).container

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val inPipState = mutableStateOf(false)
    private val pendingPlaylistDeepLinkState = mutableStateOf<String?>(null)

    @OptIn(UnstableApi::class)
    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLink(intent)

        setContent {
            val settings by appContainer.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
            val playerState by appContainer.playerController.uiState.collectAsState()
            val isInPip by inPipState
            val pendingPlaylistId by pendingPlaylistDeepLinkState

            LaunchedEffect(settings) {
                appContainer.isIncognitoActive = settings.incognitoMode
                appContainer.playerController.updateSettings(settings)
            }

            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            var lastOrientation by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableIntStateOf(configuration.orientation)
            }
            LaunchedEffect(configuration.orientation, playerState.currentVideo != null, playerState.isExpanded) {
                val curOrient = configuration.orientation
                if (curOrient != lastOrientation) {
                    lastOrientation = curOrient
                    if (playerState.currentVideo != null && playerState.isExpanded) {
                        if (curOrient == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
                            appContainer.playerController.setFullscreen(true)
                        } else if (curOrient == android.content.res.Configuration.ORIENTATION_PORTRAIT) {
                            appContainer.playerController.setFullscreen(false)
                        }
                    }
                }
            }

            LaunchedEffect(playerState.isFullscreen, settings.autoRotateFullscreen) {
                requestedOrientation = if (playerState.isFullscreen && settings.autoRotateFullscreen) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }

                // True edge-to-edge immersive fullscreen (hide system bars + extend into cutout area)
                val insetsController = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
                if (playerState.isFullscreen) {
                    insetsController.systemBarsBehavior =
                        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    insetsController.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                } else {
                    insetsController.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                    }
                }
            }

            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    baseDensity.density, baseDensity.fontScale * settings.textScale
                )
            ) {
                SadafTubeTheme(
                    themeMode = settings.themeMode,
                    dynamicColor = settings.dynamicColor
                ) {
                    if (isInPip) {
                        PipVideoSurface(exoPlayer = appContainer.playerController.exoPlayer)
                    } else {
                        SadafTubeRoot(
                            container = appContainer,
                            settings = settings,
                            playerState = playerState,
                            pendingPlaylistDeepLink = pendingPlaylistId,
                            onConsumePlaylistDeepLink = { pendingPlaylistDeepLinkState.value = null },
                            onApplyLanguage = { tag -> applyLanguage(tag) },
                            onEnterPip = { enterPipIfPossible() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = appContainer.playerController.uiState.value
        if (state.isExpanded && state.isPlaying && !state.audioOnlyMode) {
            enterPipIfPossible()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipState.value = isInPictureInPictureMode
    }

    private fun enterPipIfPossible() {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
        }
        runCatching { enterPictureInPictureMode(builder.build()) }
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        val videoId = appContainer.extractorService.extractVideoId(data)
        if (videoId != null) {
            appContainer.playerController.playVideo(
                VideoItem(
                    id = videoId,
                    title = "",
                    channelName = "",
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                )
            )
            return
        }
        val playlistId = appContainer.extractorService.extractPlaylistId(data)
        if (playlistId != null) {
            pendingPlaylistDeepLinkState.value = playlistId
        }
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

@OptIn(UnstableApi::class)
@Composable
private fun PipVideoSurface(exoPlayer: androidx.media3.exoplayer.ExoPlayer) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                }
            },
            update = { if (it.player !== exoPlayer) it.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SadafTubeRoot(
    container: AppContainer,
    settings: AppSettings,
    playerState: io.sadaftube.app.player.PlayerUiState,
    pendingPlaylistDeepLink: String? = null,
    onConsumePlaylistDeepLink: () -> Unit = {},
    onApplyLanguage: (String) -> Unit,
    onEnterPip: () -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val session by container.sessionStore.session.collectAsState()
    val savedSession by container.sessionStore.savedSession.collectAsState()
    val recentSearches by container.settingsRepository.recentSearchesFlow.collectAsState(initial = emptyList())
    val localPlaylists by container.libraryRepository.observePlaylists().collectAsState(initial = emptyList())
    val watchHistory by container.libraryRepository.observeHistory().collectAsState(initial = emptyList())
    var accountHistoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val watchedVideoIds = remember(watchHistory, accountHistoryIds) {
        val merged = HashSet<String>(watchHistory.size + accountHistoryIds.size)
        watchHistory.forEach { merged.add(it.id) }
        merged.addAll(accountHistoryIds)
        merged
    }

    LaunchedEffect(pendingPlaylistDeepLink) {
        if (!pendingPlaylistDeepLink.isNullOrBlank()) {
            container.playerController.minimizePlayer()
            navController.navigate(Routes.playlistRoute(pendingPlaylistDeepLink))
            onConsumePlaylistDeepLink()
        }
    }

    val signInOrRestoreSaved: () -> Unit = {
        if (savedSession != null) {
            scope.launch {
                if (container.sessionStore.restoreSavedSession()) {
                    container.extractorService.clearCache()
                    Toast.makeText(context, context.getString(R.string.quick_signed_in_toast), Toast.LENGTH_SHORT).show()
                } else {
                    navController.navigate(Routes.SIGN_IN)
                }
            }
        } else {
            navController.navigate(Routes.SIGN_IN)
        }
    }
    val isSignedIn = session != null && !settings.incognitoMode

    LaunchedEffect(session?.sapisid, session?.accountName) {
        if (session != null && session?.accountName.isNullOrBlank()) {
            container.accountClient.fetchAndStoreAccountProfile()
        }
    }

    // Automatically sync signed-in YouTube subscriptions and recent account watch history
    // so ChannelScreen/Player show "Subscribed" and Home hides videos watched in the official YouTube app too
    LaunchedEffect(isSignedIn, session?.sapisid) {
        if (isSignedIn) {
            launch {
                runCatching {
                    container.accountClient.getSubscribedChannels().onSuccess { channels ->
                        if (channels.isNotEmpty()) {
                            container.libraryRepository.importSubscriptions(channels)
                        }
                    }
                }
            }
            launch {
                runCatching {
                    container.accountClient.getHistoryFeed().onSuccess { historyVideos ->
                        if (historyVideos.isNotEmpty()) {
                            accountHistoryIds = historyVideos.map { it.id }.toHashSet()
                        }
                    }
                }
            }
        } else {
            accountHistoryIds = emptySet()
        }
    }

    var downloadTarget by remember { mutableStateOf<VideoItem?>(null) }
    var saveToPlaylistTarget by remember { mutableStateOf<VideoItem?>(null) }
    var createPlaylistForVideo by remember { mutableStateOf<VideoItem?>(null) }
    var newPlaylistTitle by remember { mutableStateOf("") }

    val enqueueVideoNext: (VideoItem) -> Unit = { video ->
        container.playerController.enqueueNext(video)
        Toast.makeText(context, context.getString(R.string.added_to_queue), Toast.LENGTH_SHORT).show()
    }
    val playVideoAudioOnly: (VideoItem) -> Unit = { video ->
        container.playerController.playVideo(video, audioOnly = true)
    }

    val tabs = buildList {
        add(BottomNavTab(Routes.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home))
        if (settings.showShorts) {
            add(BottomNavTab(Routes.SHORTS, R.string.nav_shorts, Icons.Rounded.Whatshot, Icons.Outlined.Whatshot))
        }
        add(
            BottomNavTab(
                Routes.SUBSCRIPTIONS,
                R.string.nav_subscriptions,
                Icons.Rounded.Subscriptions,
                Icons.Outlined.Subscriptions
            )
        )
        add(BottomNavTab(Routes.LIBRARY, R.string.nav_you, Icons.Rounded.Person, Icons.Outlined.Person))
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
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Column {
                    AnimatedVisibility(
                        visible = playerState.currentVideo != null && !playerState.isExpanded,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut()
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            positionMsFlow = container.playerController.positionMs,
                            onExpand = { container.playerController.expandPlayer() },
                            onTogglePlayPause = { container.playerController.togglePlayPause() },
                            onNext = { container.playerController.playNext() },
                            onClose = { container.playerController.closePlayer() }
                        )
                    }
                    if (showBottomBar) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.background,
                            tonalElevation = 0.dp
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        val userAvatar = session?.accountAvatarUrl
                                        if (tab.route == Routes.LIBRARY && isSignedIn && !userAvatar.isNullOrBlank()) {
                                            AsyncImage(
                                                model = userAvatar,
                                                contentDescription = stringResource(tab.labelRes),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .then(
                                                        if (selected) {
                                                            Modifier.border(
                                                                1.5.dp,
                                                                MaterialTheme.colorScheme.onBackground,
                                                                CircleShape
                                                            )
                                                        } else Modifier
                                                    )
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(tab.labelRes),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            maxLines = 1
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                        selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = Color.Transparent
                                    )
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
                enterTransition = { fadeIn(androidx.compose.animation.core.tween(180)) },
                exitTransition = { fadeOut(androidx.compose.animation.core.tween(140)) },
                popEnterTransition = { fadeIn(androidx.compose.animation.core.tween(180)) },
                popExitTransition = { fadeOut(androidx.compose.animation.core.tween(140)) },
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        extractorService = container.extractorService,
                        settings = settings,
                        onToggleMusicMode = { active ->
                            scope.launch { container.settingsRepository.setMusicModeActive(active) }
                        },
                        onToggleIncognito = { enabled ->
                            scope.launch { container.settingsRepository.setIncognitoMode(enabled) }
                        },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(
                                video = video,
                                audioOnly = settings.musicModeActive
                            )
                        },
                        onPlayAudioOnly = playVideoAudioOnly,
                        onPlayNext = enqueueVideoNext,
                        onDownloadVideo = { downloadTarget = it },
                        onSaveToPlaylist = { saveToPlaylistTarget = it },
                        onPlaylistClick = { plId -> navController.navigate(Routes.playlistRoute(plId)) },
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        accountHomeLoader = { token -> container.accountClient.getAccountHomePage(token) },
                        accountFeedLoader = { container.accountClient.getHomeFeed() },
                        watchedVideoIds = watchedVideoIds,
                        accountAvatarUrl = if (isSignedIn) session?.accountAvatarUrl else null,
                        isSignedIn = isSignedIn
                    )
                }
                composable(Routes.SHORTS) {
                    ShortsScreen(
                        extractorService = container.extractorService,
                        okHttpClient = container.okHttpClient,
                        onOpenFullPlayer = { video ->
                            container.playerController.playVideo(video, audioOnly = false)
                        },
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onSignIn = signInOrRestoreSaved
                    )
                }
                composable(Routes.SUBSCRIPTIONS) {
                    SubscriptionsScreen(
                        libraryRepository = container.libraryRepository,
                        rssFeedFetcher = container.rssFeedFetcher,
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onPlayNext = enqueueVideoNext,
                        onPlayAudioOnly = playVideoAudioOnly,
                        onDownloadVideo = { downloadTarget = it },
                        onSaveToPlaylist = { saveToPlaylistTarget = it },
                        isSignedIn = isSignedIn,
                        accountSubsLoader = { container.accountClient.getSubscriptionsFeed() }
                    )
                }
                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        libraryRepository = container.libraryRepository,
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        },
                        onPlayPlaylist = { title, videos, startIndex, shuffle ->
                            container.playerController.playPlaylist(
                                title = title,
                                videos = videos,
                                startIndex = startIndex,
                                shuffle = shuffle,
                                audioOnly = settings.musicModeActive
                            )
                        },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onSignInClick = signInOrRestoreSaved,
                        incognitoMode = settings.incognitoMode,
                        onToggleIncognito = { enabled ->
                            scope.launch { container.settingsRepository.setIncognitoMode(enabled) }
                        },
                        accountName = session?.accountName,
                        accountHandle = session?.accountHandle,
                        accountAvatarUrl = session?.accountAvatarUrl,
                        downloadsContent = {
                            DownloadsTabContent(
                                libraryRepository = container.libraryRepository,
                                downloadManager = container.downloadManager,
                                onPlayOffline = { video, path, audioOnly ->
                                    container.playerController.playLocalFile(video, path, audioOnly)
                                }
                            )
                        },
                        isSignedIn = isSignedIn,
                        accountHistoryLoader = { container.accountClient.getHistoryFeed() }
                    )
                }
                composable(Routes.SEARCH) {
                    SearchScreen(
                        extractorService = container.extractorService,
                        musicMode = settings.musicModeActive,
                        recentSearches = recentSearches,
                        onRecordSearch = { q ->
                            scope.launch {
                                container.settingsRepository.recordSearchQuery(q, settings.incognitoMode)
                            }
                        },
                        onRemoveSearch = { q ->
                            scope.launch { container.settingsRepository.removeSearchQuery(q) }
                        },
                        onBack = { navController.popBackStack() },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onVideoClick = { video ->
                            container.playerController.playVideo(video, audioOnly = settings.musicModeActive)
                        },
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        onPlaylistClick = { plId -> navController.navigate(Routes.playlistRoute(plId)) },
                        onPlayNext = enqueueVideoNext,
                        onPlayAudioOnly = playVideoAudioOnly,
                        onDownloadVideo = { downloadTarget = it },
                        onSaveToPlaylist = { saveToPlaylistTarget = it }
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
                        },
                        onPlaylistClick = { plId -> navController.navigate(Routes.playlistRoute(plId)) },
                        onPlayNext = enqueueVideoNext,
                        onPlayAudioOnly = playVideoAudioOnly,
                        onDownloadVideo = { downloadTarget = it },
                        onSaveToPlaylist = { saveToPlaylistTarget = it },
                        onToggleSubscribe = { targetChId, sub ->
                            if (isSignedIn) {
                                scope.launch { container.accountClient.setChannelSubscribed(targetChId, sub) }
                            }
                        },
                        accountChannelSubscribedLoader = if (isSignedIn) {
                            { targetChId -> container.accountClient.isChannelSubscribed(targetChId) }
                        } else null
                    )
                }
                composable(
                    route = Routes.PLAYLIST,
                    arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
                ) { entry ->
                    val plId = Uri.decode(entry.arguments?.getString("playlistId").orEmpty())
                    PlaylistScreen(
                        playlistIdOrUrl = plId,
                        extractorService = container.extractorService,
                        libraryRepository = container.libraryRepository,
                        onBack = { navController.popBackStack() },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                        onPlayPlaylist = { title, videos, startIndex, shuffle ->
                            container.playerController.playPlaylist(
                                title = title,
                                videos = videos,
                                startIndex = startIndex,
                                shuffle = shuffle,
                                audioOnly = settings.musicModeActive
                            )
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
                        onSponsorBlockCategoriesChange = { scope.launch { container.settingsRepository.setSponsorBlockCategories(it) } },
                        onOriginalAudioLockChange = { scope.launch { container.settingsRepository.setOriginalAudioLock(it) } },
                        onDefaultQualityChange = { scope.launch { container.settingsRepository.setDefaultQualityHeight(it) } },
                        onDefaultSpeedChange = { scope.launch { container.settingsRepository.setDefaultPlaybackSpeed(it) } },
                        onAutoRotateFullscreenChange = { scope.launch { container.settingsRepository.setAutoRotateFullscreen(it) } },
                        onDoubleTapSeekChange = { scope.launch { container.settingsRepository.setDoubleTapSeekSeconds(it) } },
                        onTextScaleChange = { scope.launch { container.settingsRepository.setTextScale(it) } },
                        onAutoplayNextChange = { scope.launch { container.settingsRepository.setAutoplayNext(it) } },
                        onKeepScreenOnChange = { scope.launch { container.settingsRepository.setKeepScreenOn(it) } },
                        onClearStreamCache = { container.extractorService.clearCache() },
                        session = session,
                        savedSession = savedSession,
                        onSaveAccountToggle = { enabled ->
                            scope.launch {
                                container.settingsRepository.setSaveAccountForQuickSignIn(enabled)
                                if (!enabled) container.sessionStore.forgetSavedSession()
                            }
                        },
                        onRestoreSavedAccountClick = signInOrRestoreSaved,
                        onForgetSavedAccountClick = {
                            scope.launch {
                                container.sessionStore.forgetSavedSession()
                            }
                        },
                        onSignInClick = { navController.navigate(Routes.SIGN_IN) },
                        onRefreshAccountClick = {
                            container.accountClient.fetchAndStoreAccountProfile().isSuccess
                        },
                        onSignOutClick = {
                            scope.launch {
                                container.sessionStore.signOut(keepSavedAccount = settings.saveAccountForQuickSignIn)
                                container.extractorService.clearCache()
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.signed_out_toast),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onCheckUpdates = { container.updateChecker.checkForUpdates() }
                    )
                }
                composable(Routes.SIGN_IN) {
                    GoogleSignInScreen(
                        sessionStore = container.sessionStore,
                        onSignedIn = {
                            container.extractorService.clearCache()
                            navController.popBackStack()
                        },
                        onBack = { navController.popBackStack() }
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
                positionMsFlow = container.playerController.positionMs,
                bufferedPositionMsFlow = container.playerController.bufferedPositionMs,
                onMinimize = { container.playerController.minimizePlayer() },
                onToggleFullscreen = { container.playerController.toggleFullscreen() },
                onEnterPip = onEnterPip,
                onTogglePlayPause = { container.playerController.togglePlayPause() },
                onSelectQuality = { container.playerController.selectQuality(it) },
                onSetSleepTimer = { container.playerController.setSleepTimer(it) },
                onToggleLoopVideo = { container.playerController.toggleLoopVideo() },
                onToggleCaptions = { container.playerController.toggleCaptions() },
                onSelectSubtitleTrack = { container.playerController.selectSubtitleTrack(it) },
                onSelectSpeed = { container.playerController.setPlaybackSpeed(it) },
                onSeekBy = { delta -> container.playerController.seekBy(delta) },
                onToggleOriginalAudio = { locked ->
                    scope.launch { container.settingsRepository.setOriginalAudioLock(locked) }
                },
                onUndoSponsorSkip = { container.playerController.undoSponsorSkip() },
                onDownloadClick = { video -> downloadTarget = video },
                onChannelClick = { chId -> navController.navigate(Routes.channelRoute(chId)) },
                onPlayRelated = { related ->
                    container.playerController.playVideo(related, audioOnly = settings.musicModeActive)
                },
                onPlayNextInQueue = enqueueVideoNext,
                onPlayAudioOnlyRelated = playVideoAudioOnly,
                onSaveRelatedToPlaylist = { saveToPlaylistTarget = it },
                onPlayQueueIndex = { idx -> container.playerController.playQueueIndex(idx) },
                onNextTrack = { container.playerController.playNext() },
                onPreviousTrack = { container.playerController.playPrevious() },
                onClearQueue = { container.playerController.clearQueue() },
                onRetry = { container.playerController.retryCurrent() },
                onOpenSettings = {
                    container.playerController.minimizePlayer()
                    navController.navigate(Routes.SETTINGS)
                },
                onSignIn = {
                    if (savedSession != null) {
                        scope.launch {
                            if (container.sessionStore.restoreSavedSession()) {
                                container.extractorService.clearCache()
                                container.playerController.retryCurrent()
                                Toast.makeText(context, context.getString(R.string.quick_signed_in_toast), Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        container.playerController.minimizePlayer()
                        navController.navigate(Routes.SIGN_IN)
                    }
                },
                onToggleLike = { videoId, liked ->
                    if (isSignedIn) {
                        scope.launch { container.accountClient.setVideoLiked(videoId, liked) }
                    }
                },
                onToggleSubscribe = { chId, sub ->
                    container.playerController.setSubscribedState(sub)
                    if (isSignedIn) {
                        scope.launch { container.accountClient.setChannelSubscribed(chId, sub) }
                    }
                },
                onToggleAutoplay = { enabled ->
                    scope.launch { container.settingsRepository.setAutoplayNext(enabled) }
                },
                onSeekTo = { ms -> container.playerController.seekTo(ms) },
                onLoadComments = { container.playerController.loadComments() },
                onLoadMoreComments = { container.playerController.loadMoreComments() },
                onToggleReplies = { container.playerController.toggleReplies(it) },
                onLoadMoreReplies = { container.playerController.loadMoreReplies(it) },
                onLikeComment = { container.playerController.toggleCommentLike(it) },
                onPostComment = { container.playerController.postComment(it) },
                onClearPostResult = { container.playerController.clearCommentPostResult() }
            )
        }
    }

    saveToPlaylistTarget?.let { targetVideo ->
        ModalBottomSheet(onDismissRequest = { saveToPlaylistTarget = null }) {
            Text(
                text = stringResource(R.string.add_to_playlist),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.create_playlist)) },
                leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                modifier = Modifier.clickable {
                    saveToPlaylistTarget = null
                    createPlaylistForVideo = targetVideo
                }
            )
            localPlaylists.forEach { pl ->
                ListItem(
                    headlineContent = { Text(BidiUtils.isolate(pl.name)) },
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    modifier = Modifier.clickable {
                        scope.launch {
                            container.libraryRepository.addToPlaylist(pl.id, targetVideo)
                            Toast.makeText(
                                context,
                                context.getString(R.string.added_to_playlist, pl.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        saveToPlaylistTarget = null
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    createPlaylistForVideo?.let { targetVideo ->
        AlertDialog(
            onDismissRequest = { createPlaylistForVideo = null },
            title = { Text(stringResource(R.string.create_playlist)) },
            text = {
                OutlinedTextField(
                    value = newPlaylistTitle,
                    onValueChange = { newPlaylistTitle = it },
                    placeholder = { Text(stringResource(R.string.playlist_name_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newPlaylistTitle.trim()
                        if (trimmed.isNotEmpty()) {
                            scope.launch {
                                val id = container.libraryRepository.createPlaylist(trimmed)
                                container.libraryRepository.addToPlaylist(id, targetVideo)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.added_to_playlist, trimmed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            newPlaylistTitle = ""
                            createPlaylistForVideo = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { createPlaylistForVideo = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    downloadTarget?.let { video ->
        val muxedQualities = playerState.streamDetails?.muxedStreams
            ?.filter { it.height > 0 }
            ?.distinctBy { it.height }
            ?.sortedByDescending { it.height }
            .orEmpty()
        val qualityHeights = if (muxedQualities.isNotEmpty()) {
            muxedQualities.map { it.height }
        } else {
            listOf(720, 480, 360)
        }

        ModalBottomSheet(onDismissRequest = { downloadTarget = null }) {
            Text(
                text = stringResource(R.string.choose_download_quality),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            qualityHeights.forEach { height ->
                ListItem(
                    headlineContent = { Text("${BidiUtils.ltr("${height}p")} • MP4") },
                    leadingContent = { Icon(Icons.Rounded.VideoFile, contentDescription = null) },
                    modifier = Modifier.clickable {
                        container.downloadManager.enqueueDownload(video, audioOnly = false, preferredHeight = height)
                        Toast.makeText(context, context.getString(R.string.download_started), Toast.LENGTH_SHORT).show()
                        downloadTarget = null
                    }
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.download_audio)) },
                leadingContent = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                modifier = Modifier.clickable {
                    container.downloadManager.enqueueDownload(video, audioOnly = true, preferredHeight = 0)
                    Toast.makeText(context, context.getString(R.string.download_started), Toast.LENGTH_SHORT).show()
                    downloadTarget = null
                }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
