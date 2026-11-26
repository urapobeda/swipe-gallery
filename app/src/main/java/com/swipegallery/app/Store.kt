package com.swipegallery.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class HashRow(val id: Long, val modified: Long, val size: Long, val md5: String?, val dhash: Long?)

/** Локальная база: что я уже решил по каждому фото + кэш хэшей для поиска копий. */
class Store(context: Context) : SQLiteOpenHelper(context, "swipe.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE decisions(id INTEGER PRIMARY KEY, decision INTEGER NOT NULL, ts INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE dupkeep(id INTEGER PRIMARY KEY)")
        db.execSQL("CREATE TABLE hashes(id INTEGER PRIMARY KEY, modified INTEGER, size INTEGER, md5 TEXT, dhash INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized
    fun loadDecisions(): Map<Long, Int> {
        val m = HashMap<Long, Int>()
        readableDatabase.rawQuery("SELECT id, decision FROM decisions", null).use { c ->
            while (c.moveToNext()) m[c.getLong(0)] = c.getInt(1)
        }
        return m
    }

    @Synchronized
    fun setDecisions(ids: Collection<Long>, decision: Int) = tx { db ->
        val now = System.currentTimeMillis()
        for (id in ids) {
            db.insertWithOnConflict("decisions", null, ContentValues().apply {
                put("id", id); put("decision", decision); put("ts", now)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    @Synchronized
    fun removeDecisions(ids: Collection<Long>) = tx { db ->
        for (id in ids) db.delete("decisions", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun loadDupKeep(): Set<Long> {
        val s = HashSet<Long>()
        readableDatabase.rawQuery("SELECT id FROM dupkeep", null).use { c -> while (c.moveToNext()) s += c.getLong(0) }
        return s
    }

    @Synchronized
    fun addDupKeep(ids: Collection<Long>) = tx { db ->
        for (id in ids) db.insertWithOnConflict("dupkeep", null, ContentValues().apply { put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    @Synchronized
    fun loadHashes(): Map<Long, HashRow> {
        val m = HashMap<Long, HashRow>()
        readableDatabase.rawQuery("SELECT id, modified, size, md5, dhash FROM hashes", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                m[id] = HashRow(
                    id, c.getLong(1), c.getLong(2),
                    if (c.isNull(3)) null else c.getString(3),
                    if (c.isNull(4)) null else c.getLong(4),
                )
            }
        }
        return m
    }

    @Synchronized
    fun saveHashes(rows: Collection<HashRow>) = tx { db ->
        for (r in rows) {
            db.insertWithOnConflict("hashes", null, ContentValues().apply {
                put("id", r.id); put("modified", r.modified); put("size", r.size)
                if (r.md5 != null) put("md5", r.md5) else putNull("md5")
                if (r.dhash != null) put("dhash", r.dhash) else putNull("dhash")
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private inline fun tx(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db); db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
