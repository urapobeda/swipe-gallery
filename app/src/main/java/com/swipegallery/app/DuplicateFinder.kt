package com.swipegallery.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DupResult(val items: List<MediaItem>, val exact: Boolean)

/**
 * 1) Точные копии: одинаковый размер файла -> MD5 содержимого.
 * 2) Похожие фото (пересжатые/уменьшенные копии): dHash по миниатюре, расстояние Хэмминга <= 4.
 * Хэши кэшируются в базе, поэтому повторный поиск быстрый.
 */
class DuplicateFinder(context: Context, private val store: Store) {
    private val resolver = context.contentResolver

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(4)

    suspend fun find(
        media: List<MediaItem>,
        similar: Boolean,
        progress: (String, Float) -> Unit,
    ): List<DupResult> = withContext(Dispatchers.Default) {
        val cache = store.loadHashes()
        val updated = ConcurrentHashMap<Long, HashRow>()
        fun row(m: MediaItem): HashRow {
            val c = updated[m.id] ?: cache[m.id]
            return if (c != null && c.modified == m.modified && c.size == m.size) c
            else HashRow(m.id, m.modified, m.size, null, null)
        }

        val n = media.size
        val uf = UnionFind(n)
        val md5s = arrayOfNulls<String>(n)

        // --- точные копии
        val sameSize = media.indices.filter { media[it].size > 0 }
            .groupBy { media[it].size }.values.filter { it.size >= 2 }.flatten()
        val done = AtomicInteger(0)
        parallel(sameSize) { i ->
            val m = media[i]
            var r = row(m)
            if (r.md5 == null) {
                val h = md5(m.uri)
                if (h != null) { r = r.copy(md5 = h); updated[m.id] = r }
            }
            md5s[i] = r.md5
            progress("Сравниваю файлы…", done.incrementAndGet().toFloat() / sameSize.size)
        }
        sameSize.filter { md5s[it] != null }.groupBy { md5s[it] }.values.forEach { g ->
            for (k in 1 until g.size) uf.union(g[0], g[k])
        }

        // --- похожие фото
        if (similar) {
            val photos = media.indices.filter { !media[it].isVideo }
            val hashes = LongArray(n)
            val has = BooleanArray(n)
            done.set(0)
            parallel(photos) { i ->
                val m = media[i]
                var r = row(m)
                if (r.dhash == null) {
                    val h = dhash(m.uri)
                    if (h != null) { r = r.copy(dhash = h); updated[m.id] = r }
                }
                r.dhash?.let { hashes[i] = it; has[i] = true }
                progress("Анализирую фото…", done.incrementAndGet().toFloat() / photos.size)
            }
            progress("Ищу похожие…", 1f)
            // однотонные картинки (чёрные экраны и т.п.) дают почти нулевой хэш — их не сравниваем
            val idx = photos.filter { has[it] && java.lang.Long.bitCount(hashes[it]) in 6..58 }.toIntArray()
            val hs = LongArray(idx.size) { hashes[idx[it]] }
            val ar = FloatArray(idx.size) {
                val m = media[idx[it]]
                if (m.width > 0 && m.height > 0) min(m.width, m.height).toFloat() / max(m.width, m.height) else -1f
            }
            for (a in idx.indices) {
                if (a % 256 == 0) ensureActive()
                val ha = hs[a]; val ra = ar[a]
                for (b in a + 1 until idx.size) {
                    if (java.lang.Long.bitCount(ha xor hs[b]) <= 4) {
                        val rb = ar[b]
                        if (ra < 0 || rb < 0 || abs(ra - rb) < 0.03f) uf.union(idx[a], idx[b])
                    }
                }
            }
        }

        if (updated.isNotEmpty()) store.saveHashes(updated.values)

        media.indices.groupBy { uf.find(it) }.values.filter { it.size >= 2 }.map { g ->
            val first = md5s[g[0]]
            DupResult(g.map { media[it] }, exact = first != null && g.all { md5s[it] == first })
        }
    }

    private suspend fun parallel(list: List<Int>, block: (Int) -> Unit) = coroutineScope {
        if (list.isEmpty()) return@coroutineScope
        list.chunked(max(1, list.size / 32 + 1)).map { ch ->
            launch(io) { for (i in ch) { ensureActive(); block(i) } }
        }.joinAll()
    }

    private fun md5(uri: Uri): String? = try {
        resolver.openInputStream(uri)?.use { ins ->
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(128 * 1024)
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (e: Exception) { null }

    private fun dhash(uri: Uri): Long? = try {
        var bmp = resolver.loadThumbnail(uri, Size(96, 96), null)
        if (bmp.config == Bitmap.Config.HARDWARE) bmp = bmp.copy(Bitmap.Config.ARGB_8888, false)
        val s = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            if (lum(s.getPixel(x, y)) > lum(s.getPixel(x + 1, y))) h = h or (1L shl (y * 8 + x))
        }
        if (s !== bmp) s.recycle()
        bmp.recycle()
        h
    } catch (e: Exception) { null }

    private fun lum(c: Int) = Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114

    private class UnionFind(n: Int) {
        private val p = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (p[r] != r) { p[r] = p[p[r]]; r = p[r] }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) p[rb] = ra
        }
    }
}
