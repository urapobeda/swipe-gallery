package com.swipegallery.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage

val KeepGreen = Color(0xFF2ECC71)
val DeleteRed = Color(0xFFFF4D4D)
val FavPink = Color(0xFFFF4D9A)
val ShareBlue = Color(0xFF4DA3FF)

/** Стандартное меню «Поделиться» Android (Telegram, WhatsApp, Instagram…). */
fun shareMedia(ctx: Context, items: List<MediaItem>) {
    if (items.isEmpty()) return
    val type = when {
        items.all { it.isVideo } -> "video/*"
        items.none { it.isVideo } -> "image/*"
        else -> "*/*"
    }
    val intent = if (items.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, items[0].uri)
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
    }.apply {
        setType(type)
        clipData = ClipData.newRawUri(null, items[0].uri).also { c -> items.drop(1).forEach { c.addItem(ClipData.Item(it.uri)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        ctx.startActivity(Intent.createChooser(intent, "Поделиться").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: Exception) {
        Toast.makeText(ctx, "Не получилось открыть «Поделиться»", Toast.LENGTH_SHORT).show()
    }
}

/** Квадратная миниатюра. */
@Composable
fun Thumb(item: MediaItem?, modifier: Modifier = Modifier) {
    var failed by remember(item?.id) { mutableStateOf(false) }
    Box(modifier.background(Color(0xFF222222))) {
        if (item != null) {
            AsyncImage(
                model = item.uri, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(), onError = { failed = true },
            )
            if (failed) {
                Text(
                    item.name, color = Color.LightGray, style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(4.dp),
                )
            }
            if (item.isVideo) {
                Icon(
                    Icons.Default.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(28.dp)
                        .background(Color.Black.copy(alpha = 0.4f), CircleShape),
                )
            }
        }
    }
}

/** Фото/видео целиком, с подписью снизу. */
@Composable
fun MediaContent(item: MediaItem, playing: Boolean, modifier: Modifier = Modifier, rounded: Boolean = true, showInfo: Boolean = true) {
    Box(
        (if (rounded) modifier.clip(RoundedCornerShape(24.dp)) else modifier)
            .background(Color(0xFF111111)),
    ) {
        if (item.isVideo && playing) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(item.uri)
                        setOnPreparedListener { it.isLooping = true; start() }
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = item.uri, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.isVideo) {
                Icon(
                    Icons.Default.PlayArrow, "Воспроизвести", tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(72.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(12.dp),
                )
            }
        }
        if (showInfo) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    (if (item.isFavorite) "❤ " else "") + formatDate(item.date),
                    color = Color.White, style = MaterialTheme.typography.titleSmall,
                )
                val parts = buildList {
                    add(item.bucket)
                    add(formatSize(item.size))
                    if (item.width > 0) add("${item.width}×${item.height}")
                    if (item.isVideo && item.duration > 0) add(formatDuration(item.duration))
                }
                Text(
                    parts.joinToString(" · "), color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Полноэкранный просмотр. Тап — играть/пауза для видео, закрыть для фото. */
@Composable
fun PreviewDialog(item: MediaItem, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var playing by remember { mutableStateOf(item.isVideo) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            MediaContent(item, playing, Modifier.fillMaxSize(), rounded = false)
            Box(
                Modifier.matchParentSize().pointerInput(item.id) {
                    detectTapGestures(onTap = { if (item.isVideo) playing = !playing else onDismiss() })
                },
            )
            val ctx = LocalContext.current
            IconButton(onClick = { shareMedia(ctx, listOf(item)) }, modifier = Modifier.align(Alignment.TopStart).padding(16.dp)) {
                Icon(Icons.Default.Share, "Поделиться", tint = Color.White)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                Icon(Icons.Default.Close, "Закрыть", tint = Color.White)
            }
        }
    }
}
