package dev.lantern

import android.content.Context
import dev.lantern.core.MediaEntry
import org.json.JSONObject

data class Watched(val entry: MediaEntry, val position: Long, val duration: Long, val at: Long) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val unfinished get() = fraction > 0.01f && fraction < 0.95f
    val minutesLeft get() = ((duration - position) / 60_000).coerceAtLeast(1)
}

/** Watch history and saved titles, stored on the device only. */
class Library(context: Context) {
    private val history = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val saved = context.getSharedPreferences("saved", Context.MODE_PRIVATE)

    fun record(entry: MediaEntry, position: Long, duration: Long) {
        if (duration <= 0) return
        val json = JSONObject().put("entry", entry.toJson()).put("position", position)
            .put("duration", duration).put("at", System.currentTimeMillis())
        history.edit().putString(entry.url, json.toString()).apply()
    }

    fun watched(): List<Watched> = history.all.values.mapNotNull { value ->
        runCatching {
            val o = JSONObject(value as String)
            Watched(entryFromJson(o.getString("entry")), o.getLong("position"), o.getLong("duration"), o.getLong("at"))
        }.getOrNull()
    }.sortedByDescending { it.at }

    /** Where to resume, or 0 to start over. */
    fun resumeAt(url: String) = watched().firstOrNull { it.entry.url == url && it.unfinished }?.position ?: 0L

    fun isSaved(url: String) = saved.contains(url)

    fun toggleSaved(entry: MediaEntry) {
        if (isSaved(entry.url)) saved.edit().remove(entry.url).apply()
        else saved.edit().putString(entry.url, entry.toJson()).apply()
    }

    fun savedEntries() = saved.all.values.mapNotNull { runCatching { entryFromJson(it as String) }.getOrNull() }
        .sortedBy { it.title }
}
