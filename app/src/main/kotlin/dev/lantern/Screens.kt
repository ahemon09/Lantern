package dev.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import dev.lantern.core.MediaEntry
import dev.lantern.core.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Section(val name: String, val items: List<MediaEntry>)

@Composable
fun Home(
    sections: List<Section>, errors: List<String>, broken: List<Pair<Repo, String>>, loading: Boolean, remove: (Repo) -> Unit,
    open: (MediaEntry) -> Unit, play: (MediaEntry) -> Unit, settings: () -> Unit,
) {
    val context = LocalContext.current
    val resume = remember { context.app.library.watched().filter { it.unfinished } }
    val featured = sections.flatMap { it.items }.take(6)

    Box {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavSpace)) {
            if (featured.isNotEmpty()) item { Hero(featured, open, play) }
            else item { Spacer(Modifier.statusBarsPadding().height(80.dp)) }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp)) }
            items(errors.take(3)) { Text(it, Modifier.padding(horizontal = 20.dp), MaterialTheme.colorScheme.error, maxLines = 2) }
            items(broken) { (repo, reason) ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), shape = RoundedCornerShape(24.dp)) {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(repo.toString(), maxLines = 1, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis)
                            Text(reason, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton({ remove(repo) }) { Text("Remove") }
                    }
                }
            }
            if (resume.isNotEmpty()) item {
                Title("Pick up where you left off")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(resume) { w ->
                        Column(Modifier.width(260.dp).clickable { play(w.entry) }) {
                            Artwork(w.entry, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(24.dp)))
                            Text(w.entry.title, Modifier.padding(top = 8.dp), maxLines = 1, fontWeight = FontWeight.Bold)
                            Text("${w.minutesLeft} min left", style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator({ w.fraction }, Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                }
            }
            items(sections) { Shelf(it.name, it.items, open) }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Lantern", Modifier.weight(1f), Color.White.takeIf { featured.isNotEmpty() } ?: MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
            FilledTonalIconButton(settings) { Icon(Icons.Rounded.Settings, "Settings") }
        }
    }
}

@Composable
private fun Hero(entries: List<MediaEntry>, open: (MediaEntry) -> Unit, play: (MediaEntry) -> Unit) {
    val pager = rememberPagerState { entries.size }
    val background = MaterialTheme.colorScheme.background
    HorizontalPager(pager, Modifier.fillMaxWidth().height(520.dp)) { page ->
        val entry = entries[page]
        Box {
            Artwork(entry, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.5f), 0.3f to Color.Transparent, 0.6f to Color.Transparent, 1f to background,
            )))
            Column(Modifier.align(Alignment.BottomCenter).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(entry.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, maxLines = 2)
                Text(if (entry.isTorrent) "Peer to peer" else "Web stream", Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ play(entry) }, Modifier.height(52.dp)) { Icon(Icons.Rounded.PlayArrow, null); Text("  Play") }
                    FilledTonalButton({ open(entry) }, Modifier.height(52.dp)) { Icon(Icons.Rounded.Info, null); Text("  About") }
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(entries.size) { i ->
                        Box(Modifier.size(if (i == pager.currentPage) 22.dp else 6.dp, 6.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (i == pager.currentPage) 1f else 0.4f)))
                    }
                }
            }
        }
    }
}

@Composable
fun Details(entry: MediaEntry, related: List<MediaEntry>, back: () -> Unit, open: (MediaEntry) -> Unit, play: (MediaEntry) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(entry) { mutableStateOf(context.app.library.isSaved(entry.url)) }
    var message by remember(entry) { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Box {
            Artwork(entry, Modifier.fillMaxWidth().height(340.dp))
            FilledTonalIconButton(back, Modifier.statusBarsPadding().padding(12.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
        }
        Title(entry.title)
        Button({ play(entry) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp)) {
            Icon(Icons.Rounded.PlayArrow, null); Text("  Play")
        }
        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction(Icons.Rounded.Download, "Download") {
                val settings = context.app.store.settings.value
                message = "Added to downloads"
                if (!entry.isTorrent) context.app.media.download(entry) { message = it }
                else if (!settings.p2p) message = "P2P is turned off"
                else scope.launch(Dispatchers.IO) { context.app.torrents.keep(entry) }
            }
            RoundAction(if (saved) Icons.Rounded.Check else Icons.Rounded.BookmarkBorder, if (saved) "Saved" else "Save") {
                context.app.library.toggleSaved(entry)
                saved = !saved
            }
        }
        message?.let { Note(it) }
        if (entry.description.isNotEmpty()) Text(entry.description, Modifier.padding(horizontal = 20.dp))
        if (entry.isTorrent) Note("P2P: other peers can see your IP address, and you upload while downloading.")
        Shelf("More like this", related.filter { it.url != entry.url }, open)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun Search(sections: List<Section>, columns: Int, open: (MediaEntry) -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    val all = sections.flatMap { it.items }
    val results = (sections.firstOrNull { it.name == category }?.items ?: all)
        .filter { it.title.contains(query.trim(), ignoreCase = true) }

    LazyVerticalGrid(
        GridCells.Fixed(columns), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = NavSpace),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Search", Modifier.statusBarsPadding().padding(vertical = 20.dp),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                TextField(
                    query, { query = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)),
                    placeholder = { Text("What do you feel like watching?") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true,
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                )
            }
        }
        items(sections, span = { GridItemSpan(maxLineSpan) }) { section ->
            val selected = category == section.name
            Box(
                Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(28.dp)).background(tint(section.name))
                    .clickable { category = if (selected) null else section.name }.padding(20.dp),
                Alignment.CenterStart,
            ) {
                Text(if (selected) "✓ ${section.name}" else section.name, color = Color.White,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            }
        }
        items(results) { Poster(it, open = open) }
    }
}

private class StuffRow(val entry: MediaEntry, val status: String, val fraction: Float?, val remove: () -> Unit)

private val TABS = listOf("History", "Saved", "Downloads")

@Composable
fun YourStuff(open: (MediaEntry) -> Unit, play: (MediaEntry) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var downloads by remember { mutableStateOf<List<StuffRow>>(emptyList()) }
    val watched = remember { context.app.library.watched() }
    val saved = remember { context.app.library.savedEntries() }

    LaunchedEffect(Unit) {
        // Resume anything left over from the last run.
        if (context.app.torrents.saved.isNotEmpty()) {
            context.startForegroundService(android.content.Intent(context, TorrentDownloadService::class.java))
        }
        while (true) {
            downloads = withContext(Dispatchers.IO) {
                val web = context.app.media.list().map { d ->
                    val percent = d.percentDownloaded.coerceAtLeast(0f)
                    val status = when (d.state) {
                        Download.STATE_COMPLETED -> "Ready"
                        Download.STATE_FAILED -> "Failed"
                        Download.STATE_QUEUED, Download.STATE_STOPPED -> "Waiting"
                        else -> "${percent.toInt()}%"
                    }
                    StuffRow(entryFromJson(String(d.request.data)), status,
                        if (d.state == Download.STATE_COMPLETED) null else percent / 100) { context.app.media.remove(d.request.id) }
                }
                val torrents = context.app.torrents.saved.map { (url, json) ->
                    val progress = context.app.torrents.progress(url)
                    val status = progress?.let { if (it >= 1f) "Ready · P2P" else "${(it * 100).toInt()}% · P2P" } ?: "P2P"
                    StuffRow(entryFromJson(json), status, progress?.takeIf { it < 1f }) {
                        scope.launch(Dispatchers.IO) { context.app.torrents.delete(url) }
                    }
                }
                web + torrents
            }
            delay(1500)
        }
    }

    val rows = when (tab) {
        0 -> watched.map { StuffRow(it.entry, if (it.unfinished) "${it.minutesLeft} min left" else "Watched", it.fraction, {}) }
        1 -> saved.map { StuffRow(it, "Saved", null) {} }
        else -> downloads
    }
    val counts = listOf(watched.size, saved.size, downloads.size)
    val icons = listOf(Icons.Rounded.History, Icons.Rounded.BookmarkBorder, Icons.Rounded.Download)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = NavSpace)) {
        item { BigTitle("Your stuff") }
        item {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TABS.forEachIndexed { i, label ->
                    Card(
                        { tab = i }, Modifier.weight(1f).height(130.dp), shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.cardColors(containerColor = tint(label).copy(alpha = if (tab == i) 1f else 0.4f)),
                    ) {
                        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Icon(icons[i], null)
                            Column { Text(label, maxLines = 1, fontWeight = FontWeight.Bold); Text("${counts[i]}") }
                        }
                    }
                }
            }
        }
        item { Title(TABS[tab]) }
        if (rows.isEmpty()) item { Note("Nothing here yet.") }
        items(rows) { row ->
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(24.dp)).clickable { if (tab == 1) open(row.entry) else play(row.entry) },
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(row.entry, Modifier.size(112.dp, 72.dp).clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(row.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                        Text(row.status, style = MaterialTheme.typography.bodySmall)
                        row.fraction?.let { f -> LinearProgressIndicator({ f }, Modifier.fillMaxWidth().padding(top = 6.dp)) }
                    }
                    if (tab == 2) IconButton(row.remove) { Icon(Icons.Rounded.Delete, "Delete") }
                }
            }
        }
    }
}
