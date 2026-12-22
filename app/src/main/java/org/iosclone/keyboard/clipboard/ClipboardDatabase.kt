package org.iosclone.keyboard.clipboard

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/**
 * Clipboard history. Version 2 (1.7.0) adds photos, names and the pinned order; the
 * upgrade only adds columns, so nobody loses their clips.
 * Photos live in filesDir/clips: every delete removes their files too.
 * (Full Backup doesn't include the photos: they're too big.)
 */
class ClipboardDatabase(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
    private val appContext = context.applicationContext
    private val settings = appContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

    /** Where copied photos are kept. */
    val clipsDir: File get() = File(appContext.filesDir, "clips")

    /** Settings › Clipboard › Delete Old Items: removes unpinned clips older than that (0 = keep). */
    fun removeExpired(now: Long = System.currentTimeMillis()) {
        val minutes = settings.getInt("clipboard_expiry_minutes", 0)
        if (minutes <= 0) return
        try {
            deleteWhere(writableDatabase, "$COLUMN_PINNED = 0 AND $COLUMN_TIMESTAMP < ?", arrayOf((now - minutes * 60_000L).toString()))
        } catch (_: Exception) {}
    }

    companion object {
        private const val DATABASE_NAME = "ios_clipboard.db"
        private const val DATABASE_VERSION = 2
        private const val TABLE_NAME = "clips"
        private const val COLUMN_ID = "id"
        private const val COLUMN_TEXT = "text"
        private const val COLUMN_TIMESTAMP = "timestamp"
        private const val COLUMN_PINNED = "is_pinned"
        private const val COLUMN_KIND = "kind"
        private const val COLUMN_IMAGE = "image_path"
        private const val COLUMN_MIME = "mime"
        private const val COLUMN_LABEL = "label"
        private const val COLUMN_WIDTH = "width"
        private const val COLUMN_HEIGHT = "height"
        private const val COLUMN_ORDER = "sort_order"
        /** Unpinned photos kept at most. */
        const val MAX_PHOTOS = 30
        val KEEP_CHOICES = listOf(50, 100, 200, 500)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_NAME (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_TEXT TEXT NOT NULL,
                $COLUMN_TIMESTAMP INTEGER,
                $COLUMN_PINNED INTEGER DEFAULT 0,
                $COLUMN_KIND TEXT NOT NULL DEFAULT 'text',
                $COLUMN_IMAGE TEXT,
                $COLUMN_MIME TEXT,
                $COLUMN_LABEL TEXT,
                $COLUMN_WIDTH INTEGER DEFAULT 0,
                $COLUMN_HEIGHT INTEGER DEFAULT 0,
                $COLUMN_ORDER INTEGER DEFAULT 0
            )
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Never drop the table: people's pinned clips live here.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_KIND TEXT NOT NULL DEFAULT 'text'")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_IMAGE TEXT")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_MIME TEXT")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_LABEL TEXT")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_WIDTH INTEGER DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_HEIGHT INTEGER DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_ORDER INTEGER DEFAULT 0")
        }
    }

    /** Settings › Clipboard › Keep Up To (unpinned clips). */
    private fun keepUpTo(): Int = settings.getInt("clipboard_max_items", 50).takeIf { it in KEEP_CHOICES } ?: 50

    fun addClip(text: String): Long {
        if (text.isBlank()) return -1
        val db = writableDatabase

        // If identical text exists, update timestamp and move to top
        val cursor = db.query(TABLE_NAME, arrayOf(COLUMN_ID, COLUMN_PINNED), "$COLUMN_TEXT = ? AND $COLUMN_KIND = 'text'", arrayOf(text), null, null, null)
        val id = if (cursor.moveToFirst()) {
            val existingId = cursor.getLong(0)
            cursor.close()
            val values = ContentValues().apply {
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }
            db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(existingId.toString()))
            existingId
        } else {
            cursor.close()
            val values = ContentValues().apply {
                put(COLUMN_TEXT, text)
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
                put(COLUMN_PINNED, 0)
            }
            db.insert(TABLE_NAME, null, values)
        }

        pruneOldClips(db)
        return id
    }

    /** A copied photo, already saved at [path]. The same file again only moves it to the top. */
    fun addImage(path: String, mime: String, width: Int, height: Int): Long {
        val db = writableDatabase
        val existing = db.query(TABLE_NAME, arrayOf(COLUMN_ID), "$COLUMN_IMAGE = ?", arrayOf(path), null, null, null).use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        }
        val id = if (existing >= 0) {
            db.update(TABLE_NAME, ContentValues().apply { put(COLUMN_TIMESTAMP, System.currentTimeMillis()) },
                "$COLUMN_ID = ?", arrayOf(existing.toString()))
            existing
        } else db.insert(TABLE_NAME, null, ContentValues().apply {
            put(COLUMN_TEXT, "")
            put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            put(COLUMN_PINNED, 0)
            put(COLUMN_KIND, "image")
            put(COLUMN_IMAGE, path)
            put(COLUMN_MIME, mime)
            put(COLUMN_WIDTH, width)
            put(COLUMN_HEIGHT, height)
        })
        pruneOldClips(db)
        return id
    }

    private fun pruneOldClips(db: SQLiteDatabase) {
        // At most MAX_PHOTOS unpinned photos, then at most Keep Up To unpinned clips in all.
        deleteWhere(db, """
            $COLUMN_PINNED = 0 AND $COLUMN_KIND = 'image' AND $COLUMN_ID NOT IN (
                SELECT $COLUMN_ID FROM $TABLE_NAME WHERE $COLUMN_PINNED = 0 AND $COLUMN_KIND = 'image'
                ORDER BY $COLUMN_TIMESTAMP DESC LIMIT $MAX_PHOTOS)
        """.trimIndent(), null)
        deleteWhere(db, """
            $COLUMN_PINNED = 0 AND $COLUMN_ID NOT IN (
                SELECT $COLUMN_ID FROM $TABLE_NAME WHERE $COLUMN_PINNED = 0
                ORDER BY $COLUMN_TIMESTAMP DESC LIMIT ${keepUpTo()})
        """.trimIndent(), null)
    }

    /** Deletes rows and then the photo files they pointed to. */
    private fun deleteWhere(db: SQLiteDatabase, where: String, args: Array<String>?) {
        val files = db.query(TABLE_NAME, arrayOf(COLUMN_IMAGE), "($where) AND $COLUMN_IMAGE IS NOT NULL", args, null, null, null).use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) c.getString(0)?.let { out += it }
            out
        }
        db.delete(TABLE_NAME, where, args)
        for (f in files) deleteFileIfUnused(db, f)
    }

    private fun deleteFileIfUnused(db: SQLiteDatabase, path: String) {
        val used = db.query(TABLE_NAME, arrayOf(COLUMN_ID), "$COLUMN_IMAGE = ?", arrayOf(path), null, null, null, "1").use { it.moveToFirst() }
        if (!used) try { File(path).takeIf { it.parentFile == clipsDir || it.parentFile?.absolutePath == clipsDir.absolutePath }?.delete() } catch (_: Exception) {}
    }

    /** At startup: photo files no row points to are removed. */
    fun removeOrphanFiles() {
        try {
            val files = clipsDir.listFiles() ?: return
            val db = readableDatabase
            val used = HashSet<String>()
            db.query(TABLE_NAME, arrayOf(COLUMN_IMAGE), "$COLUMN_IMAGE IS NOT NULL", null, null, null, null).use { c ->
                while (c.moveToNext()) c.getString(0)?.let { used += it }
            }
            for (f in files) if (f.absolutePath !in used) f.delete()
        } catch (_: Exception) {}
    }

    fun getAllClips(): List<ClipboardEntry> {
        val result = mutableListOf<ClipboardEntry>()
        removeExpired()
        val db = readableDatabase
        // Pinned first (in the order picked with Move to Top), then newest to oldest.
        val cursor = db.query(TABLE_NAME, null, null, null, null, null,
            "$COLUMN_PINNED DESC, CASE WHEN $COLUMN_PINNED = 1 THEN $COLUMN_ORDER ELSE 0 END DESC, $COLUMN_TIMESTAMP DESC")
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(COLUMN_ID)
            val textCol = it.getColumnIndexOrThrow(COLUMN_TEXT)
            val timeCol = it.getColumnIndexOrThrow(COLUMN_TIMESTAMP)
            val pinnedCol = it.getColumnIndexOrThrow(COLUMN_PINNED)
            val kindCol = it.getColumnIndexOrThrow(COLUMN_KIND)
            val imageCol = it.getColumnIndexOrThrow(COLUMN_IMAGE)
            val mimeCol = it.getColumnIndexOrThrow(COLUMN_MIME)
            val labelCol = it.getColumnIndexOrThrow(COLUMN_LABEL)
            val wCol = it.getColumnIndexOrThrow(COLUMN_WIDTH)
            val hCol = it.getColumnIndexOrThrow(COLUMN_HEIGHT)
            val orderCol = it.getColumnIndexOrThrow(COLUMN_ORDER)
            while (it.moveToNext()) {
                result.add(ClipboardEntry(
                    id = it.getLong(idCol),
                    text = it.getString(textCol) ?: "",
                    timestamp = it.getLong(timeCol),
                    isPinned = it.getInt(pinnedCol) == 1,
                    kind = it.getString(kindCol) ?: "text",
                    imagePath = it.getString(imageCol),
                    mime = it.getString(mimeCol),
                    label = it.getString(labelCol),
                    width = it.getInt(wCol),
                    height = it.getInt(hCol),
                    sortOrder = it.getInt(orderCol),
                ))
            }
        }
        return result
    }

    fun setPinned(id: Long, isPinned: Boolean) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_PINNED, if (isPinned) 1 else 0)
        }
        db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    /** A name for the clip (blank removes it). */
    fun setLabel(id: Long, label: String?) {
        writableDatabase.update(TABLE_NAME, ContentValues().apply {
            if (label.isNullOrBlank()) putNull(COLUMN_LABEL) else put(COLUMN_LABEL, label.trim())
        }, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    /** Pinned clip: first in the Pinned list. */
    fun moveToTop(id: Long) {
        val db = writableDatabase
        val max = db.rawQuery("SELECT MAX($COLUMN_ORDER) FROM $TABLE_NAME", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        db.update(TABLE_NAME, ContentValues().apply { put(COLUMN_ORDER, max + 1) }, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    fun deleteClip(id: Long) {
        deleteWhere(writableDatabase, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    fun clearAll() {
        deleteWhere(writableDatabase, "$COLUMN_PINNED = 0", null)
    }
}
