package com.swipegallery.app

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.MediaStore.MediaColumns

class MediaRepo(context: Context) {
    private val resolver = context.contentResolver
    private val imagesUri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videoUri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private val projection = arrayOf(
        FileColumns._ID, FileColumns.MEDIA_TYPE, MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME,
        MediaColumns.DATE_TAKEN, MediaColumns.DATE_MODIFIED, MediaColumns.SIZE, MediaColumns.WIDTH,
        MediaColumns.HEIGHT, MediaColumns.DURATION, MediaColumns.DISPLAY_NAME, MediaColumns.IS_FAVORITE,
        MediaColumns.DATE_EXPIRES,
    )

    /** Все фото и видео (без корзины), новые сверху. */
    fun loadAll(): List<MediaItem> = query(trashed = false)

    /** Содержимое системной корзины. */
    fun loadTrash(): List<MediaItem> = query(trashed = true)

    private fun query(trashed: Boolean): List<MediaItem> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${FileColumns.MEDIA_TYPE} IN (?, ?)")
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(FileColumns.MEDIA_TYPE_IMAGE.toString(), FileColumns.MEDIA_TYPE_VIDEO.toString()),
            )
            if (trashed) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
        }
        val out = ArrayList<MediaItem>()
        resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), projection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(FileColumns._ID)
            val iType = c.getColumnIndexOrThrow(FileColumns.MEDIA_TYPE)
            val iBucketId = c.getColumnIndexOrThrow(MediaColumns.BUCKET_ID)
            val iBucket = c.getColumnIndexOrThrow(MediaColumns.BUCKET_DISPLAY_NAME)
            val iTaken = c.getColumnIndexOrThrow(MediaColumns.DATE_TAKEN)
            val iMod = c.getColumnIndexOrThrow(MediaColumns.DATE_MODIFIED)
            val iSize = c.getColumnIndexOrThrow(MediaColumns.SIZE)
            val iW = c.getColumnIndexOrThrow(MediaColumns.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaColumns.HEIGHT)
            val iDur = c.getColumnIndexOrThrow(MediaColumns.DURATION)
            val iName = c.getColumnIndexOrThrow(MediaColumns.DISPLAY_NAME)
            val iFav = c.getColumnIndexOrThrow(MediaColumns.IS_FAVORITE)
            val iExp = c.getColumnIndexOrThrow(MediaColumns.DATE_EXPIRES)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val video = c.getInt(iType) == FileColumns.MEDIA_TYPE_VIDEO
                val modified = c.getLong(iMod)
                val taken = c.getLong(iTaken)
                out += MediaItem(
                    id = id,
                    uri = ContentUris.withAppendedId(if (video) videoUri else imagesUri, id),
                    isVideo = video,
                    bucketId = c.getLong(iBucketId),
                    bucket = c.getString(iBucket) ?: "Без папки",
                    date = if (taken > 0) taken else modified * 1000,
                    modified = modified,
                    size = c.getLong(iSize),
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    duration = c.getLong(iDur),
                    name = c.getString(iName) ?: "",
                    isFavorite = c.getInt(iFav) == 1,
                    expires = c.getLong(iExp),
                )
            }
        }
        out.sortByDescending { it.date }
        return out
    }

    /** value=true — в корзину, false — восстановить. */
    suspend fun trash(items: List<MediaItem>, value: Boolean): Boolean = runChunked(items) {
        MediaStore.createTrashRequest(resolver, it, value)
    }

    suspend fun favorite(items: List<MediaItem>, value: Boolean): Boolean = runChunked(items) {
        MediaStore.createFavoriteRequest(resolver, it, value)
    }

    suspend fun deleteForever(items: List<MediaItem>): Boolean = runChunked(items) {
        MediaStore.createDeleteRequest(resolver, it)
    }

    private suspend fun runChunked(
        items: List<MediaItem>,
        make: (List<android.net.Uri>) -> android.app.PendingIntent,
    ): Boolean {
        for (chunk in items.map { it.uri }.chunked(500)) {
            if (!RequestRunner.run(make(chunk))) return false
        }
        return true
    }
}
