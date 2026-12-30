package dev.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.lantern.core.MediaEntry

/** Space kept free at the bottom of scrolling screens for the floating navigation bar. */
val NavSpace = 120.dp

private val TINTS = listOf(0xFF5B3A8E, 0xFF8A3B12, 0xFF0B3D91, 0xFF0F5C4A, 0xFF8E1F45, 0xFF6B5200).map { Color(it) }

fun tint(key: String) = TINTS[key.hashCode().mod(TINTS.size)]

/** Poster over a coloured title card, so missing or slow artwork still looks deliberate. */
@Composable
fun Artwork(entry: MediaEntry, modifier: Modifier = Modifier) {
    val color = tint(entry.title)
    Box(modifier.background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.35f)))), Alignment.Center) {
        Text(
            entry.title, Modifier.padding(12.dp), Color.White, textAlign = TextAlign.Center,
            fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        AsyncImage(entry.poster, entry.title, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)

@Composable
fun BigTitle(text: String) = Text(
    text, Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 20.dp),
    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black,
)

@Composable
fun Poster(entry: MediaEntry, modifier: Modifier = Modifier, open: (MediaEntry) -> Unit) {
    Column(modifier.clickable { open(entry) }) {
        Artwork(entry, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(24.dp)))
        Text(
            entry.title, Modifier.padding(top = 8.dp, start = 4.dp), maxLines = 2,
            style = MaterialTheme.typography.titleSmall, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Shelf(title: String, entries: List<MediaEntry>, open: (MediaEntry) -> Unit) {
    if (entries.isEmpty()) return
    Title(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(entries) { Poster(it, Modifier.width(140.dp), open) }
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick, Modifier.size(60.dp), shape = CircleShape) { Icon(icon, label) }
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Note(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
