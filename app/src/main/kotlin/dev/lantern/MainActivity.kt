package dev.lantern

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import coil.compose.AsyncImage
import dev.lantern.core.LoadResult
import dev.lantern.core.MediaEntry
import dev.lantern.core.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        // Picks up downloads that were unfinished when the app last closed.
        DownloadService.start(this, VideoDownloadService::class.java)
        app.media.applyNetworkRule()
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle()
            LanternTheme(settings) { Surface(Modifier.fillMaxSize()) { Root(settings) } }
        }
    }
}

@Composable
private fun LanternTheme(s: Settings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (s.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    var colors = when {
        s.dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(s.accent), onPrimary = Color.Black)
        else -> lightColorScheme(primary = Color(s.accent), onPrimary = Color.Black)
    }
    if (dark && s.amoled) colors = colors.copy(background = Color.Black, surface = Color.Black)
    MaterialTheme(colorScheme = colors, content = content)
}

private val TABS = listOf("Browse", "Downloads", "Settings")

@Composable
private fun Root(settings: Settings) {
    var tab by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<MediaEntry?>(null) }
    val context = LocalContext.current
    var repos by remember { mutableStateOf(context.app.store.repos) }

    playing?.let { entry ->
        BackHandler { playing = null }
        PlayerScreen(entry)
        return
    }
    BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(bottomBar = {
        NavigationBar {
            TABS.forEachIndexed { i, label ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = {}, label = { Text(label) })
            }
        }
    }) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> Browse(repos, settings) { playing = it }
                1 -> DownloadList { playing = it }
                else -> SettingsScreen(settings, repos) { repos = it; context.app.store.repos = it }
            }
        }
    }
}

@Composable
private fun Browse(repos: List<Repo>, settings: Settings, play: (MediaEntry) -> Unit) {
    val context = LocalContext.current
    var results by remember { mutableStateOf<List<LoadResult>>(emptyList()) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(repos, reload) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            repos.map { it to runCatching { context.app.repositories.load(it) } }
        }
        results = loaded.mapNotNull { it.second.getOrNull() }
        errors = results.flatMap { it.errors } +
            loaded.mapNotNull { (repo, r) -> r.exceptionOrNull()?.let { "$repo: ${it.message}" } }
        loading = false
    }

    val shown = results.flatMap { it.plugins }.flatMap { it.items }.distinctBy { it.url }
        .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), placeholder = { Text("Search") }, singleLine = true)
            TextButton({ reload++ }) { Text("Refresh") }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        errors.take(3).forEach { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 2) }
        if (repos.isEmpty()) Text("Add a GitHub repository in Settings.", Modifier.padding(24.dp))
        LazyVerticalGrid(
            GridCells.Fixed(settings.columns),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(shown, key = { it.url }) { item ->
                Card(Modifier.clickable { selected = item }) {
                    AsyncImage(item.poster, null, Modifier.fillMaxWidth().aspectRatio(16f / 9), contentScale = ContentScale.Crop)
                    Text(item.title, Modifier.padding(8.dp), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    val scope = rememberCoroutineScope()
    selected?.let { item ->
        var message by remember(item) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(item.title) },
            text = {
                Column {
                    Text(item.description)
                    if (item.isTorrent) Text("P2P: other peers can see your IP address, and you upload while downloading.")
                    message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                }
            },
            confirmButton = { TextButton({ selected = null; play(item) }) { Text("Play") } },
            dismissButton = {
                TextButton({
                    message = "Added to downloads"
                    if (!item.isTorrent) context.app.media.download(item) { message = it }
                    else if (!settings.p2p) message = "P2P is turned off"
                    else scope.launch(Dispatchers.IO) { context.app.torrents.keep(item) }
                }) { Text("Download") }
            },
        )
    }
}

private class DownloadRow(val entry: MediaEntry, val status: String, val remove: () -> Unit)

@Composable
private fun DownloadList(play: (MediaEntry) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<DownloadRow>>(emptyList()) }

    LaunchedEffect(Unit) {
        // Resume anything left over from the last run.
        if (context.app.torrents.saved.isNotEmpty()) {
            context.startForegroundService(android.content.Intent(context, TorrentDownloadService::class.java))
        }
        while (true) {
            rows = withContext(Dispatchers.IO) {
                val web = context.app.media.list().map { d ->
                    val entry = entryFromJson(String(d.request.data))
                    val status = when (d.state) {
                        Download.STATE_COMPLETED -> "Ready"
                        Download.STATE_FAILED -> "Failed"
                        Download.STATE_QUEUED, Download.STATE_STOPPED -> "Waiting"
                        else -> "${d.percentDownloaded.coerceAtLeast(0f).toInt()}%"
                    }
                    DownloadRow(entry, status) { context.app.media.remove(d.request.id) }
                }
                val torrents = context.app.torrents.saved.map { (url, json) ->
                    DownloadRow(entryFromJson(json), "P2P") {
                        scope.launch(Dispatchers.IO) { context.app.torrents.delete(url) }
                    }
                }
                web + torrents
            }
            delay(1500)
        }
    }

    if (rows.isEmpty()) Text("Nothing downloaded yet.", Modifier.padding(24.dp))
    LazyColumn(Modifier.fillMaxSize()) {
        items(rows) { row ->
            ListItem(
                headlineContent = { Text(row.entry.title) },
                supportingContent = { Text(row.status) },
                trailingContent = { TextButton(row.remove) { Text("Delete") } },
                modifier = Modifier.clickable { play(row.entry) },
            )
        }
    }
}
