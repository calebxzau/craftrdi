package calebxzau.craftrdi.client.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.game.Modpack

private val ModpackCardWidth = 320.dp
private val ModpackIconSize = 48.dp
private val ModpackIconShape = RoundedCornerShape(8.dp)

@Composable
fun ModpackCard(
    modpack: Modpack,
    playCount: Int,
    playDurationSeconds: Long,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val comment = modpack.comment?.takeIf { it.isNotBlank() }
    val fullTitle = if (comment == null) modpack.name else "${modpack.name}（$comment）"
    val icon = rememberIconImage(modpack.iconUrl, modpack.mcVer.icon)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val content: @Composable ColumnScope.() -> Unit = {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon == null) {
                Box(
                    modifier = Modifier
                        .size(ModpackIconSize)
                        .clip(ModpackIconShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            } else {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(ModpackIconSize)
                        .clip(ModpackIconShape)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = onSurface,
                                fontWeight = FontWeight.SemiBold
                            )
                        ) {
                            append(modpack.name)
                        }
                        if (comment != null) {
                            withStyle(
                                SpanStyle(
                                    color = onSurfaceVariant,
                                    fontWeight = FontWeight.Normal
                                )
                            ) {
                                append("（")
                                append(comment)
                                append("）")
                            }
                        }
                    },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "游玩 $playCount 次 · 累计 ${formatPlayDuration(playDurationSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
    val cardModifier = modifier.width(ModpackCardWidth)

    SimpleTooltip(fullTitle) {
        if (onClick == null) {
            Card(
                modifier = cardModifier,
                shape = MaterialTheme.shapes.medium,
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                content = content
            )
        } else {
            Card(
                onClick = onClick,
                modifier = cardModifier,
                shape = MaterialTheme.shapes.medium,
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                content = content
            )
        }
    }
}

private fun formatPlayDuration(seconds: Long): String {
    if (seconds == 0L) return "0 分钟"

    val totalMinutes = seconds / 60
    if (totalMinutes == 0L) return "不足 1 分钟"

    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours == 0L -> "$minutes 分钟"
        minutes == 0L -> "$hours 小时"
        else -> "$hours 小时 $minutes 分钟"
    }
}
