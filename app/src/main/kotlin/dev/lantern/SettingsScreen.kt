package dev.lantern

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.lantern.core.Repo

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(label: String, value: T, options: List<Pair<String, T>>, change: (T) -> Unit) {
    Text(label, Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (name, option) -> FilterChip(value == option, { change(option) }, { Text(name) }) }
    }
}

@Composable
fun SettingsScreen(s: Settings, repos: List<Repo>, back: () -> Unit, setRepos: (List<Repo>) -> Unit) {
    val app = LocalContext.current.app
    fun set(change: Settings.() -> Settings) = app.store.update(change)
    var input by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        FilledTonalIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text("Settings", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
        Group("Repositories") {
            Text("Only add sources you trust, with content you are allowed to watch.")
            repos.forEach { repo ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(repo.toString(), Modifier.weight(1f))
                    TextButton({ setRepos(repos - repo) }) { Text("Remove") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("owner/repo or owner/repo@tag") }, singleLine = true)
                val parsed = Repo.parse(input)
                TextButton({ parsed?.let { setRepos((repos + it).distinct()) }; input = "" }, enabled = parsed != null) { Text("Add") }
            }
        }

        Group("Appearance") {
            Choice("Theme", s.theme, listOf("System" to "system", "Light" to "light", "Dark" to "dark")) { set { copy(theme = it) } }
            Toggle("Pure black in dark theme", s.amoled) { set { copy(amoled = it) } }
            Toggle("Wallpaper colors (Android 12+)", s.dynamicColor) { set { copy(dynamicColor = it) } }
            Choice(
                "Accent", s.accent,
                listOf("Periwinkle" to 0xFFAEC6FF.toInt(), "Lime" to 0xFFD3D97A.toInt(), "Teal" to 0xFF26A69A.toInt(), "Blue" to 0xFF64B5F6.toInt(), "Rose" to 0xFFF06292.toInt()),
            ) { set { copy(accent = it) } }
            Choice("Search grid columns", s.columns, listOf("1" to 1, "2" to 2, "3" to 3, "4" to 4)) { set { copy(columns = it) } }
        }

        Group("Subtitles and captions") {
            Choice("Size", s.subScale, listOf("Small" to 0.75f, "Normal" to 1f, "Large" to 1.35f, "Huge" to 1.75f)) { set { copy(subScale = it) } }
            Choice("Text color", s.subColor, listOf("White" to -1, "Yellow" to 0xFFFFEB3B.toInt(), "Cyan" to 0xFF80DEEA.toInt())) { set { copy(subColor = it) } }
            Choice("Background", s.subBackground, listOf("None" to 0, "Dim" to 0x99000000.toInt(), "Solid" to 0xFF000000.toInt())) { set { copy(subBackground = it) } }
            // Values are CaptionStyleCompat edge types.
            Choice("Edge", s.subEdge, listOf("None" to 0, "Outline" to 1, "Shadow" to 2)) { set { copy(subEdge = it) } }
            Choice("Height from bottom", s.subBottom, listOf("Low" to 0.02f, "Normal" to 0.08f, "High" to 0.2f)) { set { copy(subBottom = it) } }
            Toggle("Bold", s.subBold) { set { copy(subBold = it) } }
        }

        Group("Downloads") {
            Toggle("Download on Wi-Fi only", s.wifiOnly) { set { copy(wifiOnly = it) }; app.media.applyNetworkRule() }
        }

        Group("Peer to peer") {
            Toggle("Allow P2P", s.p2p) { set { copy(p2p = it) } }
            Choice("Upload limit", s.uploadKbps, listOf("64 KB/s" to 64, "256 KB/s" to 256, "1 MB/s" to 1024)) { set { copy(uploadKbps = it) } }
        }

    }
}
