package dev.lantern

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.IBinder
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DataSpec
import dev.lantern.core.MediaEntry
import dev.lantern.core.PieceMap
import dev.lantern.core.pickVideo
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.Executors

class TorrentFile(val handle: TorrentHandle, val file: File, val map: PieceMap)

/** One libtorrent session shared by playback and downloads. All calls block: keep them off the main thread. */
class Torrents(private val context: Context) {
    private val session by lazy { SessionManager().apply { start() } }
    private val streamDir = File(context.cacheDir, "stream")
    private val saveDir = File(context.filesDir, "torrents")
    private val prefs = context.getSharedPreferences("torrents", Context.MODE_PRIVATE)
    private val open = java.util.concurrent.ConcurrentHashMap<String, TorrentFile>()

    /** Magnet link to entry JSON, for every torrent the user chose to keep. */
    val saved: Map<String, String> get() = prefs.all.mapValues { it.value as String }

    /** Not synchronized, so the UI never waits behind a metadata fetch. */
    fun progress(url: String): Float? = open[url]?.let { runCatching { it.handle.status().progress() }.getOrNull() }

    @Synchronized
    fun open(entry: MediaEntry): TorrentFile {
        open[entry.url]?.let { return it }
        val settings = context.app.store.settings.value
        if (!settings.p2p) throw IOException("P2P is turned off in Settings")
        session.uploadRateLimit(settings.uploadKbps * 1024)

        val dir = dirFor(entry.url, entry.url in saved).apply { mkdirs() }
        // Keeping the metadata lets a finished download open without any peers.
        val meta = File(dir, "metadata.torrent")
        val bytes = if (meta.exists()) meta.readBytes() else
            (session.fetchMagnet(entry.url, 60, context.cacheDir)
                ?: throw IOException("No peers found for this torrent")).also { meta.writeBytes(it) }
        val info = TorrentInfo.bdecode(bytes)
        session.download(info, dir)

        var handle: TorrentHandle? = null
        repeat(50) {
            handle = session.find(info.infoHash())
            if (handle == null) Thread.sleep(100)
        }
        val found = handle ?: throw IOException("Could not start torrent")

        val files = info.files()
        val list = (0 until files.numFiles()).map { files.filePath(it) to files.fileSize(it) }
        val index = pickVideo(list, entry.fileIndex) ?: throw IOException("Torrent has no video file")
        found.prioritizeFiles(Array(list.size) { if (it == index) Priority.DEFAULT else Priority.IGNORE })
        found.unsetFlags(TorrentFlags.AUTO_MANAGED)
        found.resume()

        val map = PieceMap(files.fileOffset(index), files.fileSize(index), info.pieceLength())
        return TorrentFile(found, File(files.filePath(index, dir.absolutePath)), map).also { open[entry.url] = it }
    }

    /** Stops sharing a streamed torrent once the player closes. Downloads keep running. */
    @Synchronized
    fun release(url: String) {
        if (url in saved) return
        val torrent = open.remove(url) ?: return
        session.remove(torrent.handle)
        dirFor(url, false).deleteRecursively()
    }

    private fun dirFor(url: String, keep: Boolean) =
        File(if (keep) saveDir else streamDir, Integer.toHexString(url.hashCode()))

    @Synchronized
    fun pauseDownloads() = open.filterKeys { it in saved }.values.forEach { it.handle.pause() }

    fun keep(entry: MediaEntry) {
        release(entry.url)
        prefs.edit().putString(entry.url, entry.toJson()).apply()
        context.startForegroundService(Intent(context, TorrentDownloadService::class.java))
    }

    @Synchronized
    fun delete(url: String) {
        val torrent = open.remove(url)
        prefs.edit().remove(url).apply()
        if (torrent != null) session.remove(torrent.handle)
        dirFor(url, true).deleteRecursively()
    }
}

/** Plays a torrent while it downloads: asks for the pieces at the playhead and waits for them. */
class TorrentDataSource(private val torrents: Torrents, private val entry: MediaEntry) : BaseDataSource(true) {
    private var torrent: TorrentFile? = null
    private var input: RandomAccessFile? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var requested = -1

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val t = torrents.open(entry).also { torrent = it }
        position = dataSpec.position
        if (position > t.map.fileSize) throw IOException("Position out of range")
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) t.map.fileSize - position else dataSpec.length
        requested = -1
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val t = torrent ?: throw IOException("Not open")
        val piece = t.map.pieceAt(position)
        if (piece != requested) {
            t.map.window(position, WINDOW).forEachIndexed { i, p -> t.handle.setPieceDeadline(p, i * 500) }
            requested = piece
        }
        var waited = 0
        while (!t.handle.havePiece(piece)) {
            try {
                Thread.sleep(100)
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
            if (++waited > TIMEOUT_TICKS) throw IOException("Timed out waiting for peers")
        }
        val file = input ?: RandomAccessFile(t.file, "r").also { input = it }
        file.seek(position)
        val wanted = minOf(length.toLong(), remaining, t.map.readable(position).toLong()).toInt()
        val n = file.read(buffer, offset, wanted)
        if (n < 0) throw IOException("Torrent data missing on disk")
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri() = uri

    override fun close() {
        input?.close()
        input = null
        if (torrent != null) {
            torrent = null
            transferEnded()
        }
    }

    private companion object {
        const val WINDOW = 8
        const val TIMEOUT_TICKS = 900 // 90 seconds
    }
}

/** Sends magnet links to the torrent engine and everything else (such as subtitles) to [other]. */
class RoutingDataSource(private val torrent: DataSource, private val other: DataSource) : DataSource {
    private var active: DataSource? = null

    override fun addTransferListener(listener: TransferListener) {
        torrent.addTransferListener(listener)
        other.addTransferListener(listener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (dataSpec.uri.scheme == "magnet") torrent else other
        active = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = checkNotNull(active).read(buffer, offset, length)
    override fun getUri() = active?.uri
    override fun close() {
        active?.close()
        active = null
    }
}

/** Keeps kept torrents downloading in the background, then stops seeding them. */
class TorrentDownloadService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("p2p", "P2P downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(2, notification("Finding peers"))
        if (!running) {
            running = true
            worker.execute(::loop)
        }
        return START_STICKY
    }

    private fun loop() {
        val torrents = app.torrents
        val network = getSystemService(ConnectivityManager::class.java)
        while (running) {
            val blocked = app.store.settings.value.wifiOnly && network.isActiveNetworkMetered
            var pending = 0
            if (blocked) {
                torrents.pauseDownloads()
                pending = torrents.saved.size
            } else for (json in torrents.saved.values) {
                runCatching {
                    val entry = entryFromJson(json)
                    val t = torrents.open(entry)
                    val done = t.handle.status().isFinished
                    if (done) t.handle.pause() else t.handle.resume()
                    if (!done) pending++
                }.onFailure { pending++ }
            }
            if (pending == 0) break
            val text = if (blocked) "Waiting for Wi-Fi" else "$pending downloading"
            getSystemService(NotificationManager::class.java).notify(2, notification(text))
            try { Thread.sleep(3000) } catch (e: InterruptedException) { break }
        }
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(text: String) = Notification.Builder(this, "p2p")
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("Lantern")
        .setContentText(text)
        .setOngoing(true)
        .build()

    // Android 15 limits how long a dataSync service may run.
    override fun onTimeout(startId: Int, fgsType: Int) {
        running = false
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        worker.shutdownNow()
    }
}
