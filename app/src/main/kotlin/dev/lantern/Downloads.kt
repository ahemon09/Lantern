package dev.lantern

import android.app.Notification
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import dev.lantern.core.MediaEntry
import dev.lantern.core.parseEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Entries are stored with downloads so they still play after a repository is removed. */
fun MediaEntry.toJson(): String = JSONObject()
    .put("id", id).put("title", title).put("url", url).put("description", description)
    .putOpt("poster", poster).putOpt("fileIndex", fileIndex)
    .put("subtitles", JSONArray(subtitles.map { JSONObject().put("url", it.url).put("lang", it.lang).put("label", it.label) }))
    .toString()

fun entryFromJson(json: String): MediaEntry = parseEntry(dev.lantern.core.Json.parse(json), "https://invalid.invalid/")

fun MediaEntry.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(url)
    .setUri(url)
    .setSubtitleConfigurations(subtitleConfigurations())
    .build()

fun MediaEntry.subtitleConfigurations() = subtitles.map {
    MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url))
        .setMimeType(
            when (Uri.parse(it.url).path.orEmpty().substringAfterLast('.').lowercase()) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                "ttml", "xml" -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
        )
        .setLanguage(it.lang)
        .setLabel(it.label)
        .build()
}

class Media(private val context: Context) {
    private val database = StandaloneDatabaseProvider(context)
    private val cache = SimpleCache(File(context.filesDir, "offline"), NoOpCacheEvictor(), database)
    private val http = DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory())
    private val io = Executors.newFixedThreadPool(3)

    /** Reads downloaded data when present, the network otherwise. Only downloads write to the cache. */
    val dataSource = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(http)
        .setCacheWriteDataSinkFactory(null)

    val manager = DownloadManager(context, database, cache, DefaultHttpDataSource.Factory(), io)
        .apply { maxParallelDownloads = 2 }

    fun download(entry: MediaEntry, onError: (String) -> Unit) {
        applyNetworkRule()
        val helper = DownloadHelper.forMediaItem(context, entry.toMediaItem(), DefaultRenderersFactory(context), http)
        helper.prepare(object : DownloadHelper.Callback {
            override fun onPrepared(helper: DownloadHelper) {
                val request = helper.getDownloadRequest(entry.url, entry.toJson().toByteArray())
                helper.release()
                DownloadService.sendAddDownload(context, VideoDownloadService::class.java, request, false)
                cacheSubtitles(entry, onError)
            }

            override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                helper.release()
                onError(e.message ?: "Download failed")
            }
        })
    }

    private fun cacheSubtitles(entry: MediaEntry, onError: (String) -> Unit) = io.execute {
        val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http).createDataSource()
        entry.subtitles.forEach {
            runCatching { CacheWriter(source, DataSpec(Uri.parse(it.url)), null, null).cache() }
                .onFailure { _ -> Handler(Looper.getMainLooper()).post { onError("Subtitle ${it.label} not saved") } }
        }
    }

    fun applyNetworkRule() {
        val network = if (context.app.store.settings.value.wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK
        manager.requirements = Requirements(network)
    }

    fun list(): List<Download> = buildList {
        manager.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) add(cursor.download) }
    }

    fun remove(id: String) =
        DownloadService.sendRemoveDownload(context, VideoDownloadService::class.java, id, false)
}

private const val CHANNEL = "downloads"

class VideoDownloadService : DownloadService(1, 1000, CHANNEL, R.string.downloads, 0) {
    override fun getDownloadManager() = app.media.manager
    override fun getScheduler(): Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, CHANNEL).buildProgressNotification(
            this, android.R.drawable.stat_sys_download, null, null, downloads, notMetRequirements,
        )
}
