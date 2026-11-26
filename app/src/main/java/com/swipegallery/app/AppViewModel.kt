package com.swipegallery.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DupGroup(val key: Long, val items: List<MediaItem>, val exact: Boolean, val protectedIds: Set<Long>) {
    /** id -> true, если отмечено на удаление */
    val marked = mutableStateMapOf<Long, Boolean>()
}

class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repo = MediaRepo(app)
    private val store = Store(app)
    private val finder = DuplicateFinder(app, store)

    val messages = Channel<String>(Channel.BUFFERED)
    private fun say(s: String) { messages.trySend(s) }

    // ---- решения (что уже разобрано)
    private val decisions = HashMap<Long, Int>()
    private val dupKeep = HashSet<Long>()
    private var decisionsLoaded = false
    var decisionsVersion by mutableIntStateOf(0); private set

    // ---- библиотека
    var allMedia by mutableStateOf<List<MediaItem>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var canManage by mutableStateOf(false); private set
    var filter by mutableStateOf(MediaFilter.ALL)
    private var loadedOnce = false

    // ---- свайп
    var currentBucket by mutableStateOf<BucketSel?>(null); private set
    val deck = mutableStateListOf<MediaItem>()
    private val history = ArrayDeque<Pair<MediaItem, Int>>()
    var canUndo by mutableStateOf(false); private set
    var statKept by mutableIntStateOf(0); private set
    var statDeleted by mutableIntStateOf(0); private set
    var statFav by mutableIntStateOf(0); private set
    var statFreed by mutableLongStateOf(0L); private set

    // ---- очередь: свайпнуто, но ещё не применено
    var pendingDelete by mutableIntStateOf(0); private set
    var pendingDeleteBytes by mutableLongStateOf(0L); private set
    var pendingFav by mutableIntStateOf(0); private set
    var committing by mutableStateOf(false); private set

    // ---- копии
    var includeSimilar by mutableStateOf(true)
    var dupScanning by mutableStateOf(false); private set
    var dupScanned by mutableStateOf(false); private set
    var dupPhase by mutableStateOf(""); private set
    var dupProgress by mutableFloatStateOf(0f); private set
    val dupGroups = mutableStateListOf<DupGroup>()
    private var scanJob: Job? = null

    // ---- корзина
    val trashItems = mutableStateListOf<MediaItem>()
    val trashSelected = mutableStateListOf<Long>()
    var trashLoading by mutableStateOf(false); private set

    fun onResume() { canManage = canManageMedia(app) }

    fun ensureLoaded() {
        if (!loadedOnce) { loadedOnce = true; refreshAll() }
    }

    fun refreshAll() {
        viewModelScope.launch {
            loading = true
            if (!decisionsLoaded) {
                val (d, k) = withContext(Dispatchers.IO) { store.loadDecisions() to store.loadDupKeep() }
                decisions.putAll(d); dupKeep.addAll(k); decisionsLoaded = true
            }
            allMedia = try {
                withContext(Dispatchers.IO) { repo.loadAll() }
            } catch (e: Exception) {
                say("Не удалось прочитать галерею: ${e.message}"); allMedia
            }
            loading = false
            decisionsVersion++
            updatePending()
            if (currentBucket != null && deck.isEmpty()) rebuildDeck()
        }
    }

    private fun isAlive(m: MediaItem): Boolean {
        val d = decisions[m.id]
        return d != Decision.DELETE && d != Decision.PENDING_DELETE
    }

    private fun persist(id: Long, d: Int) {
        viewModelScope.launch(Dispatchers.IO) { store.setDecisions(listOf(id), d) }
    }

    private fun updatePending() {
        val byId = allMedia.associateBy { it.id }
        var n = 0; var bytes = 0L; var f = 0
        for ((id, d) in decisions) {
            if (d == Decision.PENDING_DELETE) { n++; bytes += byId[id]?.size ?: 0 }
            else if (d == Decision.PENDING_FAV) f++
        }
        pendingDelete = n; pendingDeleteBytes = bytes; pendingFav = f
    }

    /**
     * Применяет очередь одним системным запросом на удаление (+ один на избранное).
     * С разрешением «Управление медиафайлами» Android ничего не спрашивает.
     */
    fun commitPending() {
        if (committing || !decisionsLoaded) return
        committing = true
        viewModelScope.launch {
            try {
                while (true) {
                    val byId = allMedia.associateBy { it.id }
                    val favIds = decisions.filterValues { it == Decision.PENDING_FAV }.keys.toList()
                    val delIds = decisions.filterValues { it == Decision.PENDING_DELETE }.keys.toList()
                    if (favIds.isEmpty() && delIds.isEmpty()) break
                    // файлы, которых уже нет в галерее, просто убираем из очереди
                    val gone = (favIds + delIds).filter { it !in byId }
                    if (gone.isNotEmpty()) {
                        gone.forEach { decisions.remove(it) }
                        withContext(Dispatchers.IO) { store.removeDecisions(gone) }
                    }
                    var failed = false

                    val fav = favIds.mapNotNull { byId[it] }
                    if (fav.isNotEmpty()) {
                        val toFav = fav.filter { !it.isFavorite }
                        val ok = toFav.isEmpty() || runCatching { repo.favorite(toFav, true) }.getOrDefault(false)
                        // даже если отказались — фото всё равно «оставлено»
                        val d = if (ok) Decision.FAVORITE else Decision.KEEP
                        fav.forEach { decisions[it.id] = d }
                        withContext(Dispatchers.IO) { store.setDecisions(fav.map { it.id }, d) }
                        if (!ok) { say("Избранное не добавлено"); failed = true }
                    }

                    val del = delIds.mapNotNull { byId[it] }
                    if (del.isNotEmpty()) {
                        val ok = runCatching { repo.trash(del, true) }.getOrDefault(false)
                        if (ok) {
                            del.forEach { decisions[it.id] = Decision.DELETE }
                            withContext(Dispatchers.IO) { store.setDecisions(del.map { it.id }, Decision.DELETE) }
                            if (!canManage) say("Удалено ${del.size} (${formatSize(del.sumOf { it.size })}). Можно вернуть в «Удалённых»")
                        } else {
                            say("Не удалено — фото остались в очереди")
                            failed = true
                        }
                    }
                    updatePending()
                    // без разрешения не спрашиваем повторно подряд
                    if (failed || !canManage) break
                }
            } finally {
                committing = false
                updatePending()
                decisionsVersion++
            }
        }
    }

    fun bucketInfos(): List<BucketInfo> {
        val list = allMedia.filter { filter.matches(it) && isAlive(it) }
        val undecided = { m: MediaItem -> !decisions.containsKey(m.id) }
        val all = BucketInfo(
            BucketSel(null, "Все фото и видео"), list.size, list.count(undecided),
            list.firstOrNull(undecided) ?: list.firstOrNull(),
        )
        val groups = list.groupBy { it.bucketId }.map { (id, ms) ->
            BucketInfo(BucketSel(id, ms[0].bucket), ms.size, ms.count(undecided), ms.firstOrNull(undecided) ?: ms[0])
        }.sortedByDescending { it.total }
        return listOf(all) + groups
    }

    // ================= свайп

    fun openBucket(sel: BucketSel) {
        currentBucket = sel
        history.clear(); canUndo = false
        statKept = 0; statDeleted = 0; statFav = 0; statFreed = 0
        rebuildDeck()
    }

    fun closeBucket() {
        commitPending()
        currentBucket = null
        deck.clear()
        decisionsVersion++
    }

    private fun inCurrent(m: MediaItem): Boolean {
        val b = currentBucket ?: return false
        return (b.id == null || b.id == m.bucketId) && filter.matches(m)
    }

    private fun rebuildDeck() {
        deck.clear()
        deck.addAll(allMedia.filter { inCurrent(it) && !decisions.containsKey(it.id) })
    }

    fun swipe(item: MediaItem, d: Int) {
        if (!deck.remove(item)) return
        val stored = when (d) {
            Decision.DELETE -> Decision.PENDING_DELETE
            Decision.FAVORITE -> Decision.PENDING_FAV
            else -> Decision.KEEP
        }
        decisions[item.id] = stored
        persist(item.id, stored)
        history.addLast(item to d)
        if (history.size > 100) history.removeFirst()
        canUndo = true
        when (d) {
            Decision.DELETE -> { statDeleted++; statFreed += item.size }
            Decision.FAVORITE -> statFav++
            else -> statKept++
        }
        updatePending()
        // с разрешением — применяем сразу и тихо; без него — копим и спрашиваем один раз
        if (canManage) commitPending()
    }

    fun undo() {
        val (item, d) = history.removeLastOrNull() ?: return
        canUndo = history.isNotEmpty()
        viewModelScope.launch {
            val ok = try {
                when (decisions[item.id]) {
                    Decision.DELETE -> repo.trash(listOf(item), false)
                    Decision.FAVORITE -> item.isFavorite || repo.favorite(listOf(item), false)
                    else -> true // ещё в очереди или «оставить» — системе ничего не отправляли
                }
            } catch (e: Exception) { say("Ошибка: ${e.message}"); false }
            if (!ok) { history.addLast(item to d); canUndo = true; return@launch }
            decisions.remove(item.id)
            withContext(Dispatchers.IO) { store.removeDecisions(listOf(item.id)) }
            when (d) {
                Decision.DELETE -> { statDeleted--; statFreed -= item.size }
                Decision.FAVORITE -> statFav--
                else -> statKept--
            }
            updatePending()
            if (inCurrent(item)) deck.add(0, item)
        }
    }

    /** Снова показать оставленные/избранные фото этой папки (удалённые остаются в корзине). */
    fun resetBucket(sel: BucketSel) {
        val ids = allMedia.filter { (sel.id == null || it.bucketId == sel.id) }
            .map { it.id }.filter { decisions[it] == Decision.KEEP || decisions[it] == Decision.FAVORITE }
        ids.forEach { decisions.remove(it) }
        decisionsVersion++
        viewModelScope.launch(Dispatchers.IO) { store.removeDecisions(ids) }
    }

    // ================= копии

    private fun isProtected(m: MediaItem): Boolean {
        val d = decisions[m.id]
        return d == Decision.KEEP || d == Decision.FAVORITE || d == Decision.PENDING_FAV ||
            m.isFavorite || m.id in dupKeep
    }

    fun scanDuplicates() {
        if (dupScanning) return
        scanJob = viewModelScope.launch {
            dupScanning = true; dupProgress = 0f; dupPhase = "Читаю галерею…"
            try {
                val media = withContext(Dispatchers.IO) { repo.loadAll() }
                allMedia = media
                val results = finder.find(media.filter { isAlive(it) }, includeSimilar) { phase, p ->
                    dupPhase = phase; dupProgress = p
                }
                dupGroups.clear()
                dupGroups.addAll(buildGroups(results))
                dupScanned = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Ошибка поиска: ${e.message}")
            } finally {
                dupScanning = false
            }
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    private fun buildGroups(results: List<DupResult>): List<DupGroup> = results.mapNotNull { r ->
        val items = r.items.filter { isAlive(it) }
        if (items.size < 2) return@mapNotNull null
        val sorted = items.sortedWith(
            compareByDescending<MediaItem> { isProtected(it) }
                .thenByDescending { it.pixels }
                .thenByDescending { it.size }
                .thenBy { it.date },
        )
        val toMark = sorted.drop(1).filter { !isProtected(it) }
        if (toMark.isEmpty()) return@mapNotNull null
        DupGroup(sorted[0].id, sorted, r.exact, items.filter { isProtected(it) }.map { it.id }.toSet())
            .also { g -> toMark.forEach { g.marked[it.id] = true } }
    }.sortedByDescending { g -> g.items.drop(1).sumOf { it.size } }

    fun keepAllInGroup(g: DupGroup) {
        val ids = g.items.map { it.id }
        dupKeep.addAll(ids)
        dupGroups.remove(g)
        viewModelScope.launch(Dispatchers.IO) { store.addDupKeep(ids) }
    }

    fun deleteSelectedDuplicates() {
        val groups = dupGroups.toList()
        val del = groups.flatMap { g -> g.items.filter { g.marked[it.id] == true } }.distinctBy { it.id }
        if (del.isEmpty()) return
        viewModelScope.launch {
            val ok = try { repo.trash(del, true) } catch (e: Exception) { say("Ошибка: ${e.message}"); false }
            if (!ok) { say("Отменено"); return@launch }
            val delIds = del.map { it.id }.toSet()
            val keepIds = groups.flatMap { it.items }.map { it.id }.filter { it !in delIds }
            delIds.forEach { decisions[it] = Decision.DELETE }
            dupKeep.addAll(keepIds)
            decisionsVersion++
            withContext(Dispatchers.IO) {
                store.setDecisions(delIds, Decision.DELETE)
                store.addDupKeep(keepIds)
            }
            dupGroups.clear()
            say("Удалено ${del.size} (${formatSize(del.sumOf { it.size })}). Можно вернуть в «Удалённых»")
        }
    }

    // ================= корзина

    fun loadTrash() {
        viewModelScope.launch {
            trashLoading = true
            val items = try {
                withContext(Dispatchers.IO) { repo.loadTrash() }
            } catch (e: Exception) { say("Не удалось открыть корзину: ${e.message}"); emptyList() }
            items.sortedByDescending { it.expires }.let { trashItems.clear(); trashItems.addAll(it) }
            trashSelected.retainAll(items.map { it.id }.toSet())
            trashLoading = false
        }
    }

    fun restoreSelected() {
        val sel = trashSelected.toSet()
        val items = trashItems.filter { it.id in sel }
        if (items.isEmpty()) return
        viewModelScope.launch {
            val ok = try { repo.trash(items, false) } catch (e: Exception) { say("Ошибка: ${e.message}"); false }
            if (!ok) { say("Отменено"); return@launch }
            val ids = items.map { it.id }
            // восстановленное считаем «оставить», чтобы оно больше не предлагалось на удаление
            ids.forEach { decisions[it] = Decision.KEEP }
            withContext(Dispatchers.IO) { store.setDecisions(ids, Decision.KEEP) }
            trashItems.removeAll { it.id in sel }
            trashSelected.clear()
            say("Восстановлено: ${items.size}")
            refreshAll()
        }
    }

    fun deleteForeverSelected() {
        val sel = trashSelected.toSet()
        val items = trashItems.filter { it.id in sel }
        if (items.isEmpty()) return
        viewModelScope.launch {
            val ok = try { repo.deleteForever(items) } catch (e: Exception) { say("Ошибка: ${e.message}"); false }
            if (!ok) { say("Отменено"); return@launch }
            trashItems.removeAll { it.id in sel }
            trashSelected.clear()
            say("Стёрто навсегда: ${items.size}")
        }
    }
}
