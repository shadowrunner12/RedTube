package io.sadaftube.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.sadaftube.app.data.auth.EncryptedSessionStore
import io.sadaftube.app.data.auth.InnerTubeAccountClient
import io.sadaftube.app.data.download.OfflineDownloadManager
import io.sadaftube.app.data.extractor.YouTubeExtractorService
import io.sadaftube.app.data.local.SadafDatabase
import io.sadaftube.app.data.network.ReturnYouTubeDislikeClient
import io.sadaftube.app.data.network.RssFeedFetcher
import io.sadaftube.app.data.network.SponsorBlockClient
import io.sadaftube.app.data.preferences.SettingsRepository
import io.sadaftube.app.data.repository.LibraryRepository
import io.sadaftube.app.player.PlayerController
import io.sadaftube.app.data.network.GoogleVideoDns
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val googleVideoDns = GoogleVideoDns()

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            // IPv4 first, and googlevideo hosts resolved over HTTPS so they follow the VPN exit
            .dns(googleVideoDns)
            .retryOnConnectionFailure(true)
            .build()
    }

    val sessionStore: EncryptedSessionStore by lazy {
        EncryptedSessionStore(application)
    }

    val cipherSolver: io.sadaftube.app.data.extractor.YouTubeCipherSolver by lazy {
        io.sadaftube.app.data.extractor.YouTubeCipherSolver(okHttpClient, application.cacheDir)
    }

    val poTokenProvider: io.sadaftube.app.data.auth.WebViewPoTokenProvider by lazy {
        io.sadaftube.app.data.auth.WebViewPoTokenProvider(application, okHttpClient)
    }

    val accountClient: InnerTubeAccountClient by lazy {
        InnerTubeAccountClient(okHttpClient, sessionStore, cipherSolver, poTokenProvider)
    }

    val commentClient: io.sadaftube.app.data.auth.InnerTubeCommentClient by lazy {
        io.sadaftube.app.data.auth.InnerTubeCommentClient(okHttpClient, sessionStore)
    }

    val database: SadafDatabase by lazy {
        SadafDatabase.create(application)
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            subscriptionDao = database.subscriptionDao(),
            watchHistoryDao = database.watchHistoryDao(),
            playlistDao = database.playlistDao(),
            downloadDao = database.downloadDao()
        )
    }

    val downloadManager: OfflineDownloadManager by lazy {
        OfflineDownloadManager(application, libraryRepository)
    }

    @Volatile
    var isIncognitoActive: Boolean = false

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(application)
    }

    val extractorService: YouTubeExtractorService by lazy {
        YouTubeExtractorService(
            okHttpClient = okHttpClient,
            sessionProvider = { sessionStore.session.value },
            isIncognitoProvider = { isIncognitoActive },
            signedInStreamFallback = { videoId ->
                accountClient.getSignedInVideoDetails(videoId, allowCookies = !isIncognitoActive)
            },
            liveSearchFallback = { query ->
                accountClient.searchLiveStreams(query)
            }
        )
    }

    val rssFeedFetcher: RssFeedFetcher by lazy {
        RssFeedFetcher(okHttpClient)
    }

    val sponsorBlockClient: SponsorBlockClient by lazy {
        SponsorBlockClient(okHttpClient)
    }

    val dislikeClient: ReturnYouTubeDislikeClient by lazy {
        ReturnYouTubeDislikeClient(okHttpClient)
    }

    val updateChecker: io.sadaftube.app.data.network.UpdateChecker by lazy {
        io.sadaftube.app.data.network.UpdateChecker(okHttpClient)
    }

    val playerController: PlayerController by lazy {
        PlayerController(
            context = application,
            okHttpClient = okHttpClient,
            extractorService = extractorService,
            sponsorBlockClient = sponsorBlockClient,
            dislikeClient = dislikeClient,
            libraryRepository = libraryRepository,
            watchNextFallback = { videoId ->
                accountClient.getWatchNext(videoId, allowCookies = !isIncognitoActive).relatedVideos
            },
            watchNextMetaFallback = { videoId ->
                accountClient.getWatchNext(videoId, allowCookies = !isIncognitoActive)
            },
            commentClient = commentClient,
            isSignedIn = { sessionStore.session.value != null && !isIncognitoActive },
            onReportWatchStart = { videoId ->
                if (!isIncognitoActive) accountClient.reportPlaybackStart(videoId) else null
            },
            onReportWatchProgress = { tracking, posSec, durSec, isFinal ->
                if (!isIncognitoActive) accountClient.reportWatchProgress(tracking, posSec, durSec, isFinal = isFinal)
            },
            onResetNetworkState = {
                accountClient.resetNetworkState()
                googleVideoDns.clear()
            },
            onRotateNetworkFamily = { googleVideoDns.rotate() }
        )
    }
}

class SadafTubeApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    private val appScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Pre-warm InnerTube visitor tokens & TLS connections in background for instant 1st-video playback
        appScope.launch {
            kotlin.runCatching { container.accountClient.prewarm() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache").toOkioPath())
                    .maxSizeBytes(120L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
