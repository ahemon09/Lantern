package dev.lantern.core

import java.net.URI

data class Subtitle(val url: String, val lang: String, val label: String)

data class MediaEntry(
    val id: String,
    val title: String,
    val url: String,
    val description: String = "",
    val poster: String? = null,
    val subtitles: List<Subtitle> = emptyList(),
    val fileIndex: Int? = null,
) {
    val isTorrent get() = url.startsWith("magnet:")
}

data class Plugin(val id: String, val name: String, val version: Int, val items: List<MediaEntry>)

data class LoadResult(val name: String, val plugins: List<Plugin>, val errors: List<String>)

data class Repo(val owner: String, val name: String, val ref: String = "HEAD") {
    val indexUrl get() = "https://raw.githubusercontent.com/$owner/$name/$ref/plugins.json"
    override fun toString() = if (ref == "HEAD") "$owner/$name" else "$owner/$name@$ref"

    companion object {
        private val PATTERN = Regex("""^(?:https://github\.com/)?([A-Za-z0-9-]+)/([A-Za-z0-9._-]+?)(?:\.git)?(?:@([A-Za-z0-9._/-]+))?/?$""")

        fun parse(input: String): Repo? {
            val (owner, name, ref) = PATTERN.matchEntire(input.trim())?.destructured ?: return null
            if (name == "." || name == ".." || ".." in ref) return null
            return Repo(owner, name, ref.ifEmpty { "HEAD" })
        }
    }
}

/** Only https and magnet links are accepted, so a repository cannot point at local files or cleartext hosts. */
fun resolveUrl(base: String, value: String): String? {
    if (value.startsWith("magnet:?")) return value.takeIf { "xt=urn:bt" in it }
    return runCatching {
        val resolved = URI(base).resolve(URI(value.replace(" ", "%20")))
        resolved.toString().takeIf { resolved.scheme == "https" && resolved.host != null }
    }.getOrNull()
}

private fun Any?.obj(): Map<*, *> = requireNotNull(this as? Map<*, *>) { "Expected an object" }
private fun Map<*, *>.text(key: String) = (this[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
private fun Map<*, *>.need(key: String) = requireNotNull(text(key)) { "Missing \"$key\"" }
private fun Map<*, *>.int(key: String) = (this[key] as? Double)?.toInt()
private fun Map<*, *>.list(key: String) = this[key] as? List<*> ?: emptyList<Any?>()

fun parseEntry(value: Any?, base: String): MediaEntry {
    val o = value.obj()
    return MediaEntry(
        id = o.need("id"),
        title = o.need("title"),
        url = requireNotNull(resolveUrl(base, o.need("url"))) { "Unsupported url" },
        description = o.text("description").orEmpty(),
        poster = o.text("poster")?.let { resolveUrl(base, it) },
        subtitles = o.list("subtitles").mapNotNull { raw ->
            val s = raw as? Map<*, *> ?: return@mapNotNull null
            val url = s.text("url")?.let { resolveUrl(base, it) } ?: return@mapNotNull null
            val lang = s.text("lang") ?: "und"
            Subtitle(url, lang, s.text("label") ?: lang)
        },
        fileIndex = o.int("fileIndex")?.takeIf { it >= 0 },
    )
}

/** Loads a repository. A broken plugin or entry is reported and skipped; it never takes down the rest. */
class RepositoryLoader(private val fetch: (String) -> String) {
    fun load(repo: Repo): LoadResult {
        val index = Json.parse(fetch(repo.indexUrl)).obj()
        require(index.int("schema") == 1) { "Unsupported repository schema" }
        val errors = mutableListOf<String>()
        val plugins = index.list("plugins").take(MAX_PLUGINS).mapNotNull { path ->
            runCatching {
                val url = requireNotNull((path as? String)?.let { resolveUrl(repo.indexUrl, it) }) { "Bad plugin path" }
                val o = Json.parse(fetch(url)).obj()
                val id = o.need("id")
                val items = o.list("items").take(MAX_ITEMS).mapNotNull { raw ->
                    runCatching { parseEntry(raw, url) }
                        .onFailure { errors += "$id: ${it.message}" }.getOrNull()
                }.distinctBy { it.id }
                Plugin(id, o.need("name"), o.int("version") ?: 1, items)
            }.onFailure { errors += "$path: ${it.message}" }.getOrNull()
        }.distinctBy { it.id }
        return LoadResult(index.text("name") ?: repo.toString(), plugins, errors)
    }

    private companion object {
        const val MAX_PLUGINS = 50
        const val MAX_ITEMS = 2000
    }
}
