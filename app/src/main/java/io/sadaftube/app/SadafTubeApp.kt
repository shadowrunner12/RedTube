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
import okhttp3.Dns
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // googlevideo links are tied to the IP that asked for them; trying IPv4 first keeps the
            // player request and the stream request on the same address family
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    Dns.SYSTEM.lookup(hostname).let { all ->
                        // Proxy/VPN clients (v2rayNG etc.) often egress IPv4 and IPv6 through different
                        // exits; signed googlevideo URLs then 403. Stick to one family (IPv4 when possible).
                        val v4 = all.filterIsInstance<Inet4Address>()
                        if (v4.isNotEmpty()) v4 else all
                    }
            })
            .retryOnConnectionFailure(true)
            .build()
    }

    val sessionStore: EncryptedSessionStore by lazy {
        EncryptedSessionStore(application)
    }

    val cipherSolver: io.sadaftube.app.data.extractor.YouTubeCipherSolver by lazy {
        io.sadaftube.app.data.extractor.YouTubeCipherSolver(okHttpClient, application.cacheDir)
    }

    val accountClient: InnerTubeAccountClient by lazy {
        InnerTubeAccountClient(okHttpClient, sessionStore, cipherSolver)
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
            commentClient = commentClient,
            isSignedIn = { sessionStore.session.value != null && !isIncognitoActive }
        )
    }
}

class SadafTubeApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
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
