package com.swipegallery.app

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val bucketId: Long,
    val bucket: String,
    /** мс */
    val date: Long,
    /** сек, DATE_MODIFIED — для кэша хэшей */
    val modified: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val duration: Long,
    val name: String,
    val isFavorite: Boolean,
    /** сек, когда файл окончательно сотрётся из корзины */
    val expires: Long = 0L,
) {
    val pixels: Long get() = width.toLong() * height
}

object Decision {
    const val KEEP = 0
    const val DELETE = 1
    const val FAVORITE = 2

    /** Свайпнуто, но ещё не отправлено в корзину / избранное (ждёт пакетного подтверждения). */
    const val PENDING_DELETE = 3
    const val PENDING_FAV = 4
}

enum class MediaFilter(val label: String) {
    ALL("Всё"), PHOTO("Фото"), VIDEO("Видео");

    fun matches(m: MediaItem) = when (this) {
        ALL -> true
        PHOTO -> !m.isVideo
        VIDEO -> m.isVideo
    }
}

/** id == null — «все папки» */
data class BucketSel(val id: Long?, val name: String)

data class BucketInfo(val sel: BucketSel, val total: Int, val remaining: Int, val cover: MediaItem?)

private val ru = Locale("ru")

fun formatSize(b: Long): String = when {
    b >= 1L shl 30 -> String.format(ru, "%.1f ГБ", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(ru, "%.1f МБ", b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> String.format(ru, "%d КБ", b / (1L shl 10))
    else -> "$b Б"
}

fun formatDate(ms: Long): String =
    if (ms <= 0) "" else SimpleDateFormat("d MMM yyyy, HH:mm", ru).format(Date(ms))

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(ru, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(ru, "%d:%02d", s / 60, s % 60)
}

fun daysLeft(expiresSec: Long): Long =
    ((expiresSec * 1000 - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
