@file:OptIn(ExperimentalFoundationApi::class)

package com.swipegallery.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun DuplicatesTab(vm: AppViewModel) {
    var preview by remember { mutableStateOf<MediaItem?>(null) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) {
            Text("Копии", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Искать и похожие", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "пересжатые копии, из мессенджеров, одинаковые скриншоты",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = vm.includeSimilar, onCheckedChange = { vm.includeSimilar = it }, enabled = !vm.dupScanning)
            }
        }

        when {
            vm.dupScanning -> Column(Modifier.padding(16.dp)) {
                Text(vm.dupPhase)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { vm.dupProgress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(
                    "Первый раз может занять пару минут, дальше — быстро.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { vm.cancelScan() }) { Text("Остановить") }
            }

            !vm.dupScanned -> Column(Modifier.padding(16.dp)) {
                Text(
                    "Найду одинаковые фото и видео и предложу удалить лишние. В каждой группе лучшая копия (самая большая) остаётся. Фото, которые ты уже решил оставить, на удаление не предлагаются.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { vm.scanDuplicates() }) { Text("Найти копии") }
            }

            vm.dupGroups.isEmpty() -> Column(Modifier.padding(16.dp)) {
                Text("Копий не найдено 👍", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { vm.scanDuplicates() }) { Text("Искать снова") }
            }

            else -> {
                val marked = vm.dupGroups.flatMap { g -> g.items.filter { g.marked[it.id] == true } }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Групп: ${vm.dupGroups.size}. Отмечено ${marked.size} — ${formatSize(marked.sumOf { it.size })}\nТап — отметить/снять, удержать — посмотреть",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.scanDuplicates() }) { Text("Обновить") }
                }
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(vm.dupGroups, key = { it.key }) { g ->
                        DupGroupCard(g, onPreview = { preview = it }, onKeepAll = { vm.keepAllInGroup(g) })
                    }
                }
                Button(
                    onClick = { vm.deleteSelectedDuplicates() },
                    enabled = marked.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = DeleteRed, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("Удалить отмеченные: ${marked.size}") }
            }
        }
    }
    preview?.let { PreviewDialog(it) { preview = null } }
}

@Composable
private fun DupGroupCard(g: DupGroup, onPreview: (MediaItem) -> Unit, onKeepAll: () -> Unit) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (g.exact) "Точные копии · ${g.items.size}" else "Похожие · ${g.items.size}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onKeepAll) { Text("Оставить все") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(g.items, key = { it.id }) { m ->
                    val marked = g.marked[m.id] == true
                    Column(Modifier.width(120.dp)) {
                        Box(
                            Modifier.size(120.dp).clip(RoundedCornerShape(12.dp))
                                .combinedClickable(onClick = { g.marked[m.id] = !marked }, onLongClick = { onPreview(m) }),
                        ) {
                            Thumb(m, Modifier.matchParentSize())
                            if (marked) Box(Modifier.matchParentSize().background(DeleteRed.copy(alpha = 0.35f)))
                            Text(
                                if (marked) "🗑" else "✓",
                                color = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                    .background(if (marked) DeleteRed else KeepGreen, CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            if (m.id in g.protectedIds) {
                                Text(
                                    "оставлено",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            formatSize(m.size) + if (m.width > 0) " · ${m.width}×${m.height}" else "",
                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        )
                        Text(
                            m.bucket, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
