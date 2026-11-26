package app.melo

import android.app.Application
import app.melo.data.ExtractorDownloader
import app.melo.data.LibraryStore
import app.melo.data.MusicRepository
import app.melo.data.QueueStore
import app.melo.data.SourceInfoStore
import app.melo.data.LyricsRepository
import app.melo.data.DownloadRepository
import app.melo.data.AndroidDownloadGateway
import app.melo.data.DownloadSource
import app.melo.data.NetworkMonitor
import app.melo.data.CatalogueCache
import app.melo.data.PersonalDiscoveryRepository
import app.melo.playback.AudioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class MeloApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var library: LibraryStore; private set
    lateinit var music: MusicRepository; private set
    lateinit var audio: AudioEngine; private set
    lateinit var queue: QueueStore; private set
    lateinit var lyrics: LyricsRepository; private set
    lateinit var downloads: DownloadRepository; private set
    lateinit var network: NetworkMonitor; private set
    lateinit var discovery: PersonalDiscoveryRepository; private set
    override fun onCreate() {
        super.onCreate()
        val downloader = ExtractorDownloader()
        NewPipe.init(downloader, Localization("en", "GB"), ContentCountry("GB"))
        library = LibraryStore(this)
        network = NetworkMonitor(this)
        val sources = SourceInfoStore { network.state.value.network }
        val catalogueCache = CatalogueCache(java.io.File(filesDir, "catalogue"))
        music = MusicRepository(sources, catalogueCache) { network.state.value.online }
        // Keep personal mix snapshots separate so a busy search history cannot evict the week's discoveries.
        discovery = PersonalDiscoveryRepository(CatalogueCache(java.io.File(filesDir, "discovery")), music::radio, { network.state.value.online })
        audio = AudioEngine(this, downloader.client, library, sources)
        audio.online = { network.state.value.online }
        audio.networkId = { network.state.value.network }
        downloads = DownloadRepository(DownloadRepository.folder(this), java.io.File(filesDir, "downloads.json"), AndroidDownloadGateway(this),
            { track ->
                val resolved = audio.resolve(track.url, library.preferences.value.highQuality)
                DownloadSource(resolved.url, resolved.extension, resolved.mimeType)
            }, scope, { audio.invalidate(it.url) })
        audio.downloaded = { source ->
            // Media3 calls the resolver on its loading thread, including during cold-start queue restoration.
            kotlinx.coroutines.runBlocking { downloads.awaitLoaded() }
            downloads.localUri(source)
        }
        queue = QueueStore(this)
        lyrics = LyricsRepository(this, downloader.client)
        scope.launch { library.load() }
    }
}
