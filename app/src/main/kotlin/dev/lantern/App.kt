package dev.lantern

import android.app.Application
import android.content.Context
import dev.lantern.core.LoadResult
import dev.lantern.core.Repo
import dev.lantern.core.RepositoryLoader
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Settings(
    val theme: String = "dark",
    val amoled: Boolean = false,
    val dynamicColor: Boolean = false,
    val accent: Int = 0xFFAEC6FF.toInt(),
    val columns: Int = 2,
    val subScale: Float = 1f,
    val subColor: Int = -1,
    val subBackground: Int = 0x99000000.toInt(),
    val subEdge: Int = 1,
    val subBottom: Float = 0.08f,
    val subBold: Boolean = false,
    val wifiOnly: Boolean = true,
    val p2p: Boolean = true,
    val uploadKbps: Int = 256,
)

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("lantern", Context.MODE_PRIVATE)
    private val d = Settings()

    val settings = MutableStateFlow(
        Settings(
            prefs.getString("theme", d.theme)!!,
            prefs.getBoolean("amoled", d.amoled),
            prefs.getBoolean("dynamicColor", d.dynamicColor),
            prefs.getInt("accent", d.accent),
            prefs.getInt("columns", d.columns),
            prefs.getFloat("subScale", d.subScale),
            prefs.getInt("subColor", d.subColor),
            prefs.getInt("subBackground", d.subBackground),
            prefs.getInt("subEdge", d.subEdge),
            prefs.getFloat("subBottom", d.subBottom),
            prefs.getBoolean("subBold", d.subBold),
            prefs.getBoolean("wifiOnly", d.wifiOnly),
            prefs.getBoolean("p2p", d.p2p),
            prefs.getInt("uploadKbps", d.uploadKbps),
        )
    )

    fun update(change: Settings.() -> Settings) {
        val s = settings.value.change()
        settings.value = s
        prefs.edit()
            .putString("theme", s.theme).putBoolean("amoled", s.amoled)
            .putBoolean("dynamicColor", s.dynamicColor).putInt("accent", s.accent)
            .putInt("columns", s.columns).putFloat("subScale", s.subScale)
            .putInt("subColor", s.subColor).putInt("subBackground", s.subBackground)
            .putInt("subEdge", s.subEdge).putFloat("subBottom", s.subBottom)
            .putBoolean("subBold", s.subBold).putBoolean("wifiOnly", s.wifiOnly)
            .putBoolean("p2p", s.p2p).putInt("uploadKbps", s.uploadKbps)
            .apply()
    }

    var repos: List<Repo>
        get() = prefs.getStringSet("repos", emptySet())!!.mapNotNull(Repo::parse).sortedBy { it.toString() }
        set(value) = prefs.edit().putStringSet("repos", value.map { it.toString() }.toSet()).apply()
}

/** Network first, last good copy when offline. */
class Repositories(context: Context) {
    private val cache = File(context.filesDir, "repos").apply { mkdirs() }
    private val loader = RepositoryLoader(::fetch)

    fun load(repo: Repo): LoadResult = loader.load(repo)

    private fun fetch(url: String): String {
        val name = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val saved = File(cache, name)
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            try {
                check(connection.responseCode == 200) { "HTTP ${connection.responseCode} for $url" }
                connection.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        check(out.size() <= MAX_BYTES) { "File too large: $url" }
                    }
                    out.toString("UTF-8").also { saved.writeText(it) }
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: java.io.IOException) {
            if (saved.exists()) saved.readText() else throw e
        }
    }

    private companion object { const val MAX_BYTES = 2_000_000 }
}

class App : Application() {
    val store by lazy { Store(this) }
    val repositories by lazy { Repositories(this) }
    val library by lazy { Library(this) }
    val media by lazy { Media(this) }
    val torrents by lazy { Torrents(this) }
}

val Context.app get() = applicationContext as App
