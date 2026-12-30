package dev.lantern

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.DownloadService
import dev.lantern.core.MediaEntry
import dev.lantern.core.Repo
import dev.lantern.core.parseEntry
import dev.lantern.core.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        // Picks up downloads that were unfinished when the app last closed.
        DownloadService.start(this, VideoDownloadService::class.java)
        app.media.applyNetworkRule()
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle()
            LanternTheme(settings) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Root(settings) } }
        }
    }
}

@Composable
private fun LanternTheme(s: Settings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (s.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val accent = Color(s.accent)
    var colors = when {
        s.dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = accent, onPrimary = Color(0xFF111218), background = Color(0xFF121318), surface = Color(0xFF121318),
            secondaryContainer = Color(0xFF2C2E3A), surfaceContainerHigh = Color(0xFF1E2028), surfaceContainerHighest = Color(0xFF282A33),
        )
        else -> lightColorScheme(primary = accent, onPrimary = Color(0xFF111218))
    }
    if (dark && s.amoled) colors = colors.copy(background = Color.Black, surface = Color.Black)
    // Keep status bar icons readable when the app theme differs from the system theme.
    SideEffect {
        val bars = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(bars) else SystemBarStyle.light(bars, bars)
        (context as ComponentActivity).enableEdgeToEdge(style, style)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Titles shipped with the app. archive.json is generated at build time and may be absent in local builds. */
private fun builtIn(context: android.content.Context): List<Section> {
    fun read(name: String) = runCatching {
        Json.parse(context.assets.open(name).bufferedReader().use { it.readText() }) as Map<*, *>
    }.getOrNull()
    fun section(o: Map<*, *>) = Section(
        o["name"] as String,
        (o["items"] as List<*>).mapNotNull { runCatching { parseEntry(it, "https://invalid.invalid/") }.getOrNull() },
    )
    val archive = (read("archive.json")?.get("sections") as? List<*>).orEmpty().map { section(it as Map<*, *>) }
    return listOfNotNull(read("builtin.json")?.let(::section)) + archive
}

private fun describe(error: Throwable) = when {
    error.message?.startsWith("HTTP 404") == true -> "Not a Lantern repository (no plugins.json)."
    error is java.io.IOException -> "Could not connect. Check your internet."
    else -> "This repository could not be read."
}

@Composable
private fun Root(settings: Settings) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<MediaEntry?>(null) }
    var details by remember { mutableStateOf<MediaEntry?>(null) }
    var inSettings by remember { mutableStateOf(false) }
    var repos by remember { mutableStateOf(context.app.store.repos) }
    var sections by remember { mutableStateOf(builtIn(context)) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf<List<Pair<Repo, String>>>(emptyList()) }

    LaunchedEffect(repos) {
        loading = true
        val loaded = withContext(Dispatchers.IO) { repos.map { it to runCatching { context.app.repositories.load(it) } } }
        val results = loaded.mapNotNull { it.second.getOrNull() }
        sections = results.flatMap { it.plugins }.map { Section(it.name, it.items) }.filter { it.items.isNotEmpty() } + builtIn(context)
        broken = loaded.filter { it.second.isFailure }
            .map { (repo, r) -> repo to describe(r.exceptionOrNull()!!) }
        errors = results.flatMap { it.errors }
        loading = false
    }

    playing?.let { entry ->
        BackHandler { playing = null }
        PlayerScreen(entry)
        return
    }
    if (inSettings) {
        BackHandler { inSettings = false }
        SettingsScreen(settings, repos, { inSettings = false }) { repos = it; context.app.store.repos = it }
        return
    }
    details?.let { entry ->
        BackHandler { details = null }
        val related = sections.firstOrNull { section -> section.items.any { it.url == entry.url } }?.items.orEmpty()
        key(entry.url) { Details(entry, related, { details = null }, { details = it }) { playing = it } }
        return
    }
    BackHandler(enabled = tab != 0) { tab = 0 }

    Box(Modifier.fillMaxSize()) {
        when (tab) {
            0 -> Home(
                sections, errors, broken, loading, { repo -> repos = repos - repo; context.app.store.repos = repos },
                { details = it }, { playing = it },
            ) { inSettings = true }
            1 -> Search(sections, settings.columns) { details = it }
            else -> YourStuff({ details = it }) { playing = it }
        }
        FloatingNav(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
    }
}

@Composable
private fun FloatingNav(selected: Int, modifier: Modifier, select: (Int) -> Unit) {
    val items = listOf("Home" to Icons.Rounded.Home, "Search" to Icons.Rounded.Search, "Your stuff" to Icons.Rounded.VideoLibrary)
    Surface(
        modifier.navigationBarsPadding().padding(bottom = 16.dp), shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 12.dp,
    ) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { i, (label, icon) ->
                val active = i == selected
                Surface(color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent, shape = CircleShape) {
                    Row(
                        Modifier.clip(CircleShape).clickable { select(i) }.animateContentSize()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, label)
                        if (active) Text(label, Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
