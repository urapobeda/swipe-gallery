@file:OptIn(ExperimentalFoundationApi::class)

package com.swipegallery.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun TrashTab(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadTrash() }
    var preview by remember { mutableStateOf<MediaItem?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val sel = vm.trashSelected

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Недавно удалённые", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.loadTrash() }) { Icon(Icons.Default.Refresh, "Обновить") }
        }
        Text(
            "Удалённое лежит в корзине Android около 30 дней, потом стирается само. Тап — выбрать, удержать — посмотреть.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (vm.trashLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))

        if (!vm.trashLoading && vm.trashItems.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("Корзина пуста") }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(vm.trashItems, key = { it.id }) { m ->
                    val s = m.id in sel
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                onClick = { if (s) sel.remove(m.id) else sel.add(m.id) },
                                onLongClick = { preview = m },
                            ),
                    ) {
                        Thumb(m, Modifier.matchParentSize())
                        if (m.expires > 0) {
                            Text(
                                "${daysLeft(m.expires)} дн.",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        if (s) {
                            Box(
                                Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.3f))
                                    .border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), RoundedCornerShape(8.dp)),
                            )
                            Text(
                                "✓", color = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                                    .padding(horizontal = 7.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }

        if (vm.trashItems.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val allSelected = sel.size == vm.trashItems.size
                OutlinedButton(onClick = {
                    sel.clear()
                    if (!allSelected) sel.addAll(vm.trashItems.map { it.id })
                }) { Text(if (allSelected) "Снять" else "Все") }
                Button(onClick = { vm.restoreSelected() }, enabled = sel.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text("Восстановить (${sel.size})")
                }
                OutlinedButton(onClick = { confirm = true }, enabled = sel.isNotEmpty()) { Text("Стереть") }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Стереть навсегда ${sel.size}?") },
            text = { Text("Это уже нельзя будет отменить.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.deleteForeverSelected() }) { Text("Стереть", color = DeleteRed) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
        )
    }
    preview?.let { PreviewDialog(it) { preview = null } }
}
