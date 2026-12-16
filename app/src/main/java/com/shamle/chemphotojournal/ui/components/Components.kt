package com.shamle.chemphotojournal.ui.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

/** Experiment code in a monospace pill. */
@Composable
fun CodeBadge(code: String, modifier: Modifier = Modifier, large: Boolean = false) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(if (large) 12.dp else 8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            code.ifBlank { "—" },
            style = if (large) CodeTextStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize)
            else CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
            modifier = Modifier.padding(horizontal = if (large) 14.dp else 8.dp, vertical = if (large) 8.dp else 4.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MetaPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier, shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), maxLines = 1)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(34.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(4.dp)); action() }
    }
}

@Composable
fun PhotoThumb(uri: String, modifier: Modifier = Modifier, contentDescription: String? = null) {
    SubcomposeAsyncImage(
        model = Uri.parse(uri),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        error = {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.outline)
            }
        },
    )
}

/** Small dot used in timeline rows. */
@Composable
fun Dot(color: Color = MaterialTheme.colorScheme.primary, size: Int = 8) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

object Formats {
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val dateTime = DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm:ss")
    private val day = DateTimeFormatter.ofPattern("EEEE d MMMM")
    private val shortDay = DateTimeFormatter.ofPattern("d MMM")

    private fun zoned(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    fun time(ms: Long): String = time.format(zoned(ms))
    fun dateTime(ms: Long): String = dateTime.format(zoned(ms))
    fun today(): String = day.format(LocalDate.now())
    fun relativeDay(ms: Long): String {
        val d = zoned(ms).toLocalDate()
        val now = LocalDate.now()
        return when (d) {
            now -> "Today ${time(ms)}"
            now.minusDays(1) -> "Yesterday ${time(ms)}"
            else -> "${shortDay.format(d)} ${time(ms)}"
        }
    }
    fun startOfToday(): Long = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
