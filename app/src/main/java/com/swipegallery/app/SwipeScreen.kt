@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.swipegallery.app

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

// Направления по просьбе: влево — оставить, вправо — удалить, вверх — избранное.

@Composable
fun SwipeTab(vm: AppViewModel) {
    val sel = vm.currentBucket
    BackHandler(enabled = sel != null) { vm.closeBucket() }
    // ушли на другую вкладку — применяем очередь одним запросом
    DisposableEffect(Unit) { onDispose { vm.commitPending() } }
    if (sel == null) FolderList(vm) else DeckScreen(vm, sel)
}

@Composable
private fun FolderList(vm: AppViewModel) {
    val buckets = remember(vm.allMedia, vm.filter, vm.decisionsVersion) { vm.bucketInfos() }
    var resetTarget by remember { mutableStateOf<BucketInfo?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Разбор галереи", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.refreshAll() }) { Icon(Icons.Default.Refresh, "Обновить") }
            }
            Text(
                "← оставить  ·  удалить →  ·  ↑ избранное  ·  ↓ поделиться\nУдержи папку, чтобы начать её заново.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaFilter.entries.forEach { f ->
                    FilterChip(selected = vm.filter == f, onClick = { vm.filter = f }, label = { Text(f.label) })
                }
            }
        }
        if (vm.pendingDelete > 0) item { PendingBanner(vm) }
        if (!vm.canManage && Build.VERSION.SDK_INT >= 31) item { ManageMediaBanner() }
        if (vm.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        items(buckets, key = { it.sel.id ?: Long.MIN_VALUE }) { b ->
            BucketRow(b, onClick = { vm.openBucket(b.sel) }, onLongClick = { resetTarget = b })
        }
    }
    resetTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            title = { Text("Начать «${b.sel.name}» заново?") },
            text = { Text("Фото, которые ты оставил или добавил в избранное, снова появятся для свайпа. Удалённые останутся в корзине.") },
            confirmButton = { TextButton(onClick = { vm.resetBucket(b.sel); resetTarget = null }) { Text("Сбросить") } },
            dismissButton = { TextButton(onClick = { resetTarget = null }) { Text("Отмена") } },
        )
    }
}

@Composable
fun ManageMediaBanner() {
    val ctx = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text("Удаление совсем без вопросов", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Сейчас удаления копятся, и Android спрашивает один раз на всю пачку — при выходе из папки. Если разрешить «Управление медиафайлами», не будет спрашивать вообще.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { openManageMedia(ctx) }) { Text("Разрешить") }
        }
    }
}

@Composable
private fun PendingBanner(vm: AppViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = DeleteRed.copy(alpha = 0.18f))) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "В очереди на удаление: ${vm.pendingDelete} (${formatSize(vm.pendingDeleteBytes)})",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            DeleteNowButton(vm)
        }
    }
}

@Composable
private fun DeleteNowButton(vm: AppViewModel, label: String = "Удалить ${vm.pendingDelete}") {
    Button(
        onClick = { vm.commitPending() },
        enabled = !vm.committing,
        colors = ButtonDefaults.buttonColors(containerColor = DeleteRed, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) { Text(label) }
}

@Composable
private fun BucketRow(b: BucketInfo, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clip(CardDefaults.shape).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(b.cover, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(b.sel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (b.remaining == 0) "Готово ✓  · ${b.total}" else "Осталось ${b.remaining} из ${b.total}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (b.total > 0) {
                    LinearProgressIndicator(
                        progress = { (b.total - b.remaining).toFloat() / b.total },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

/** Свайп вниз — поделиться (карточка возвращается на место). */
private const val SHARE = -1

private class SwipeState {
    var offset by mutableStateOf(Offset.Zero)
    var w = 1f
    var h = 1f
    var busy = false

    suspend fun fling(decision: Int): Boolean {
        if (busy) return false
        busy = true
        val target = when (decision) {
            Decision.DELETE -> Offset(w * 1.6f, offset.y)
            Decision.KEEP -> Offset(-w * 1.6f, offset.y)
            else -> Offset(offset.x, -h * 1.4f)
        }
        animate(Offset.VectorConverter, offset, target, animationSpec = tween(200)) { v, _ -> offset = v }
        return true
    }

    suspend fun reset() {
        animate(Offset.VectorConverter, offset, Offset.Zero, animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f)) { v, _ ->
            offset = v
        }
    }

    fun decisionFor(o: Offset): Int? = when {
        o.y > h * 0.18f && o.y > abs(o.x) -> SHARE
        o.y < -h * 0.18f && -o.y > abs(o.x) -> Decision.FAVORITE
        o.x > w * 0.28f -> Decision.DELETE
        o.x < -w * 0.28f -> Decision.KEEP
        else -> null
    }
}

@Composable
private fun DeckScreen(vm: AppViewModel, sel: BucketSel) {
    val scope = rememberCoroutineScope()
    val deck = vm.deck
    val top = deck.firstOrNull()
    val state = remember(top?.id) { SwipeState() }
    val ctx = LocalContext.current

    fun act(d: Int) {
        val item = top ?: return
        scope.launch { if (state.fling(d)) vm.swipe(item, d) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.closeBucket() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Column(Modifier.weight(1f)) {
                Text(sel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Осталось ${deck.size}" + if (vm.pendingDelete > 0) "  ·  в очереди ${formatSize(vm.pendingDeleteBytes)}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Text("↶") }
            if (vm.pendingDelete > 0 && !vm.canManage) DeleteNowButton(vm, "🗑 ${vm.pendingDelete}")
            Spacer(Modifier.width(8.dp))
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            state.w = constraints.maxWidth.toFloat()
            state.h = constraints.maxHeight.toFloat()
            if (top == null) {
                DoneView(vm)
            } else {
                val next = deck.getOrNull(1)
                if (next != null) {
                    key(next.id) {
                        MediaContent(
                            next, playing = false, showInfo = false,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                val p = (abs(state.offset.x) / (state.w * 0.28f) + abs(state.offset.y) / (state.h * 0.18f))
                                    .coerceIn(0f, 1f)
                                scaleX = 0.92f + 0.08f * p
                                scaleY = 0.92f + 0.08f * p
                                alpha = 0.5f + 0.5f * p
                            },
                        )
                    }
                }
                key(top.id) { SwipeCard(top, state, onShare = { shareMedia(ctx, listOf(top)) }) { d -> vm.swipe(top, d) } }
            }
        }

        if (top != null) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton("✓", KeepGreen, 68) { act(Decision.KEEP) }
                RoundButton("❤", FavPink, 56) { act(Decision.FAVORITE) }
                RoundButton("↗", ShareBlue, 56) { top?.let { shareMedia(ctx, listOf(it)) } }
                RoundButton("🗑", DeleteRed, 68) { act(Decision.DELETE) }
            }
        }
    }
}

@Composable
private fun RoundButton(label: String, color: Color, sizeDp: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = CircleShape,
        color = color.copy(alpha = 0.15f), border = BorderStroke(2.dp, color),
        modifier = Modifier.size(sizeDp.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(label, fontSize = (sizeDp / 2.6).sp, color = color) }
    }
}

@Composable
private fun SwipeCard(item: MediaItem, state: SwipeState, onShare: () -> Unit, onDecided: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var playing by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            translationX = state.offset.x
            translationY = state.offset.y
            rotationZ = (state.offset.x / state.w) * 12f
        },
    ) {
        MediaContent(item, playing, Modifier.fillMaxSize())

        StampLabel("ОСТАВИТЬ", KeepGreen, Modifier.align(Alignment.TopEnd).padding(28.dp).graphicsLayer {
            alpha = (-state.offset.x / (state.w * 0.28f)).coerceIn(0f, 1f); rotationZ = 14f
        })
        StampLabel("УДАЛИТЬ", DeleteRed, Modifier.align(Alignment.TopStart).padding(28.dp).graphicsLayer {
            alpha = (state.offset.x / (state.w * 0.28f)).coerceIn(0f, 1f); rotationZ = -14f
        })
        StampLabel("ПОДЕЛИТЬСЯ", ShareBlue, Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp).graphicsLayer {
            val down = (state.offset.y / (state.h * 0.18f)).coerceIn(0f, 1f)
            alpha = if (state.offset.y > abs(state.offset.x)) down else 0f
        })
        Text("❤", fontSize = 120.sp, color = FavPink, modifier = Modifier.align(Alignment.Center).graphicsLayer {
            val up = (-state.offset.y / (state.h * 0.18f)).coerceIn(0f, 1f)
            alpha = if (-state.offset.y > abs(state.offset.x)) up else 0f
        })

        // слой жестов поверх всего (в т.ч. поверх видео)
        Box(
            Modifier.matchParentSize()
                .pointerInput(item.id) {
                    detectTapGestures(onTap = { if (item.isVideo) playing = !playing })
                }
                .pointerInput(item.id) {
                    val tracker = VelocityTracker()
                    var lastDecision: Int? = null
                    detectDragGestures(
                        onDragStart = { playing = false; tracker.resetTracking(); lastDecision = null },
                        onDragEnd = {
                            val v = tracker.calculateVelocity()
                            val projected = state.offset + Offset(v.x, v.y) * 0.12f
                            val d = state.decisionFor(projected)
                            scope.launch {
                                when (d) {
                                    null -> state.reset()
                                    SHARE -> { state.reset(); onShare() }
                                    else -> if (state.fling(d)) onDecided(d)
                                }
                            }
                        },
                        onDragCancel = { scope.launch { state.reset() } },
                    ) { change, drag ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        state.offset += drag
                        val d = state.decisionFor(state.offset)
                        if (d != null && d != lastDecision) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        lastDecision = d
                    }
                },
        )
    }
}

@Composable
private fun StampLabel(text: String, color: Color, modifier: Modifier) {
    Surface(
        modifier = modifier, color = Color.Black.copy(alpha = 0.25f),
        shape = RoundedCornerShape(10.dp), border = BorderStroke(3.dp, color),
    ) {
        Text(
            text, color = color, fontSize = 28.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DoneView(vm: AppViewModel) {
    // папка закончилась — сразу применяем очередь (один запрос)
    LaunchedEffect(Unit) { vm.commitPending() }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🎉", fontSize = 72.sp)
        Text("Здесь всё разобрано!", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "Оставлено: ${vm.statKept}\nВ избранное: ${vm.statFav}\nУдалено: ${vm.statDeleted} (${formatSize(vm.statFreed)})",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        if (vm.pendingDelete > 0) {
            DeleteNowButton(vm, "Удалить ${vm.pendingDelete} (${formatSize(vm.pendingDeleteBytes)})")
            Spacer(Modifier.height(8.dp))
        }
        Button(onClick = { vm.closeBucket() }) { Text("К папкам") }
        if (vm.canUndo) TextButton(onClick = { vm.undo() }) { Text("↶ Отменить последнее") }
    }
}
