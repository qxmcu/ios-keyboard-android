package org.iosclone.keyboard.dictionary

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * SQLite Persistent Storage for user vocabulary, bigrams, and autocorrect habits.
 * Stored locally in app database directory so app updates never erase learned habits.
 * Export to Documents is explicit. Opening a keyboard must never replay a stale backup.
 */
class UserDictionaryDb(private val appContext: Context) :
    SQLiteOpenHelper(appContext.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        private const val TAG = "UserDictionaryDb"
        private const val DATABASE_NAME = "ios_user_dict.db"
        private const val DATABASE_VERSION = 4

        private const val TABLE_WORDS = "user_words"
        private const val COLUMN_WORD = "word"
        private const val COLUMN_FREQUENCY = "frequency"
        private const val COLUMN_LANGUAGE = "language"
        private const val COLUMN_LAST_USED = "last_used"

        private const val TABLE_BIGRAMS = "user_bigrams"
        private const val COLUMN_PREV_WORD = "prev_word"
        private const val COLUMN_NEXT_WORD = "next_word"
        private const val COLUMN_BIGRAM_FREQ = "frequency"

        private const val TABLE_IGNORED = "user_ignored_words"
        private const val COLUMN_IGNORED_WORD = "word"
        private const val COLUMN_TIMESTAMP = "timestamp"

        /** Words the user never wants suggested (1.7.2). */
        private const val TABLE_BLOCKED = "user_blocked_words"

        @Volatile
        private var instance: UserDictionaryDb? = null

        fun getInstance(context: Context): UserDictionaryDb {
            val app = context.applicationContext
            // Keyed to the app context: one database per process (and a fresh one per test app).
            return instance?.takeIf { it.appContext === app } ?: synchronized(this) {
                instance?.takeIf { it.appContext === app } ?: UserDictionaryDb(app).also {
                    instance = it
                    restoreOnceIfEmpty(app, it)
                }
            }
        }

        /** v2 counts (100 = first use, +1 per use) as v3 counts, in SQL. */
        fun migratedCountSql(col: String): String {
            val taught = 100 + DictionaryEngine.LEARN_AFTER - 1
            return "CASE WHEN $col >= $taught THEN max($col - 99, ${DictionaryEngine.LEARN_AFTER_TYPO}) " +
                "WHEN $col >= 100 THEN $col - 99 ELSE max(1, $col) END"
        }

        /** The same for one count (version 1 backups). */
        fun migratedCount(freq: Int): Int = when {
            freq >= 100 + DictionaryEngine.LEARN_AFTER - 1 -> maxOf(freq - 99, DictionaryEngine.LEARN_AFTER_TYPO)
            freq >= 100 -> freq - 99
            else -> maxOf(1, freq)
        }

        /**
         * A fresh install brings learned words back from the backup in Documents: only when
         * the database is empty, and only once (never replays an old backup over new words).
         */
        fun restoreOnceIfEmpty(context: Context, db: UserDictionaryDb) {
            val prefs = context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("dict_restored", false)) return
            try {
                if (db.isEmpty()) UserDictionaryBackupHelper.restoreIfAvailable(context, db)
            } catch (_: Exception) {}
            prefs.edit().putBoolean("dict_restored", true).apply()
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
    }

    /** No learned word and no habit yet. */
    fun isEmpty(): Boolean = try {
        val db = readableDatabase
        db.rawQuery("SELECT 1 FROM $TABLE_WORDS LIMIT 1", null).use { !it.moveToFirst() } &&
            db.rawQuery("SELECT 1 FROM $TABLE_BIGRAMS LIMIT 1", null).use { !it.moveToFirst() }
    } catch (_: Exception) { false }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            // Some v1 installations predate the pairs table.
            createTables(db)
            // v2 used 100 for the FIRST occurrence, then added one per use.
            db.execSQL("ALTER TABLE user_words RENAME TO words_v2")
            db.execSQL("ALTER TABLE user_bigrams RENAME TO pairs_v2")
            createTables(db)
            // Used LEARN_AFTER times or more (taught on purpose): stays learned (a count the
            // loader treats as learned). Typed once or twice: back to "not learned yet".
            db.execSQL("""INSERT INTO user_words(word, frequency, language, last_used)
                SELECT word, ${migratedCountSql("frequency")},
                coalesce(language,'QWERTY'), last_used FROM words_v2""")
            // Old pairs had no locale. The destination word is the best available hint.
            db.execSQL("""INSERT INTO user_bigrams(prev_word, next_word, frequency, language)
                SELECT b.prev_word, b.next_word, b.frequency, coalesce(w.language,'QWERTY')
                FROM pairs_v2 b LEFT JOIN words_v2 w ON w.word=b.next_word""")
            db.execSQL("DROP TABLE pairs_v2")
            db.execSQL("DROP TABLE words_v2")
            return
        }
        if (oldVersion < 4) createTables(db) // adds the blocked words
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_WORDS (
                $COLUMN_WORD TEXT NOT NULL,
                $COLUMN_FREQUENCY INTEGER,
                $COLUMN_LANGUAGE TEXT NOT NULL,
                $COLUMN_LAST_USED INTEGER,
                PRIMARY KEY ($COLUMN_LANGUAGE, $COLUMN_WORD)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_BIGRAMS (
                $COLUMN_PREV_WORD TEXT,
                $COLUMN_NEXT_WORD TEXT,
                $COLUMN_BIGRAM_FREQ INTEGER,
                $COLUMN_LANGUAGE TEXT NOT NULL,
                PRIMARY KEY ($COLUMN_LANGUAGE, $COLUMN_PREV_WORD, $COLUMN_NEXT_WORD)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_BLOCKED (
                $COLUMN_WORD TEXT PRIMARY KEY,
                $COLUMN_TIMESTAMP INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_IGNORED (
                $COLUMN_IGNORED_WORD TEXT PRIMARY KEY,
                $COLUMN_TIMESTAMP INTEGER
            )
        """.trimIndent())
    }

    // --- User Words ---

    @Synchronized
    fun insertOrIncrementWord(word: String, language: String, amount: Int = 1) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty() || amount < 1) return

        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val cursor = db.query(
                    TABLE_WORDS,
                    arrayOf(COLUMN_FREQUENCY),
                    "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?",
                    arrayOf(lower, language),
                    null, null, null
                )

                val now = System.currentTimeMillis()
                if (cursor.moveToFirst()) {
                    val currentFreq = cursor.getInt(0)
                    cursor.close()
                    val values = ContentValues().apply {
                        put(COLUMN_FREQUENCY, currentFreq + amount)
                        put(COLUMN_LAST_USED, now)
                    }
                    db.update(
                        TABLE_WORDS,
                        values,
                        "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?",
                        arrayOf(lower, language)
                    )
                } else {
                    cursor.close()
                    val values = ContentValues().apply {
                        put(COLUMN_WORD, lower)
                        put(COLUMN_FREQUENCY, amount)
                        put(COLUMN_LANGUAGE, language)
                        put(COLUMN_LAST_USED, now)
                    }
                    db.insertWithOnConflict(TABLE_WORDS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "insertOrIncrementWord error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllWordsForLanguage(language: String): List<Pair<String, Int>> {
        val result = mutableListOf<Pair<String, Int>>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_WORDS,
                arrayOf(COLUMN_WORD, COLUMN_FREQUENCY),
                "$COLUMN_LANGUAGE = ?",
                arrayOf(language),
                null, null, "$COLUMN_FREQUENCY DESC"
            )
            cursor.use {
                while (it.moveToNext()) {
                    val word = it.getString(0)
                    val freq = it.getInt(1)
                    result.add(Pair(word, freq))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllWordsForLanguage error: ${e.message}")
        }
        return result
    }

    // --- Bigram Habit Learning ---

    @Synchronized
    fun learnBigram(prevWord: String, nextWord: String, language: String = "QWERTY", amount: Int = 1) {
        val p = prevWord.trim().lowercase()
        val n = nextWord.trim().lowercase()
        if (p.isEmpty() || n.isEmpty() || amount < 1) return

        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val cursor = db.query(
                    TABLE_BIGRAMS,
                    arrayOf(COLUMN_BIGRAM_FREQ),
                    "$COLUMN_PREV_WORD = ? AND $COLUMN_NEXT_WORD = ? AND $COLUMN_LANGUAGE = ?",
                    arrayOf(p, n, language),
                    null, null, null
                )

                if (cursor.moveToFirst()) {
                    val freq = cursor.getInt(0)
                    cursor.close()
                    val values = ContentValues().apply {
                        put(COLUMN_BIGRAM_FREQ, freq + amount)
                    }
                    db.update(
                        TABLE_BIGRAMS,
                        values,
                        "$COLUMN_PREV_WORD = ? AND $COLUMN_NEXT_WORD = ? AND $COLUMN_LANGUAGE = ?",
                        arrayOf(p, n, language)
                    )
                } else {
                    cursor.close()
                    val values = ContentValues().apply {
                        put(COLUMN_PREV_WORD, p)
                        put(COLUMN_NEXT_WORD, n)
                        put(COLUMN_BIGRAM_FREQ, amount)
                        put(COLUMN_LANGUAGE, language)
                    }
                    db.insertWithOnConflict(TABLE_BIGRAMS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "learnBigram error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllBigrams(language: String = "QWERTY"): Map<String, List<Pair<String, Int>>> {
        val result = mutableMapOf<String, MutableList<Pair<String, Int>>>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_BIGRAMS,
                arrayOf(COLUMN_PREV_WORD, COLUMN_NEXT_WORD, COLUMN_BIGRAM_FREQ),
                "$COLUMN_LANGUAGE = ?", arrayOf(language), null, null, "$COLUMN_BIGRAM_FREQ DESC"
            )
            cursor.use {
                while (it.moveToNext()) {
                    val prev = it.getString(0)
                    val next = it.getString(1)
                    val freq = it.getInt(2)
                    result.getOrPut(prev) { mutableListOf() }.add(Pair(next, freq))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllBigrams error: ${e.message}")
        }
        return result
    }

    // --- Ignored Words (Never Autocorrect) ---

    @Synchronized
    fun addIgnoredWord(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return

        try {
            val db = writableDatabase
            val values = ContentValues().apply {
                put(COLUMN_IGNORED_WORD, lower)
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }
            db.insertWithOnConflict(TABLE_IGNORED, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) {
            Log.e(TAG, "addIgnoredWord error: ${e.message}")
        }
    }

    @Synchronized
    fun removeIgnoredWord(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return

        try {
            val db = writableDatabase
            db.delete(TABLE_IGNORED, "$COLUMN_IGNORED_WORD = ?", arrayOf(lower))
        } catch (e: Exception) {
            Log.e(TAG, "removeIgnoredWord error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllIgnoredWords(): Set<String> {
        val set = mutableSetOf<String>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_IGNORED,
                arrayOf(COLUMN_IGNORED_WORD),
                null, null, null, null, null
            )
            cursor.use {
                while (it.moveToNext()) {
                    set.add(it.getString(0))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllIgnoredWords error: ${e.message}")
        }
        return set
    }

    // --- Blocked words (never suggested) and forgetting one word ---

    @Synchronized
    fun addBlockedWord(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        try {
            writableDatabase.insertWithOnConflict(TABLE_BLOCKED, null, ContentValues().apply {
                put(COLUMN_WORD, lower)
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) { Log.e(TAG, "addBlockedWord error: ${e.message}") }
    }

    @Synchronized
    fun removeBlockedWord(word: String) {
        try {
            writableDatabase.delete(TABLE_BLOCKED, "$COLUMN_WORD = ?", arrayOf(word.trim().lowercase()))
        } catch (e: Exception) { Log.e(TAG, "removeBlockedWord error: ${e.message}") }
    }

    /** Newest first. */
    @Synchronized
    fun getAllBlockedWords(): List<String> = try {
        readableDatabase.query(TABLE_BLOCKED, arrayOf(COLUMN_WORD), null, null, null, null, "$COLUMN_TIMESTAMP DESC").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
    } catch (e: Exception) { Log.e(TAG, "getAllBlockedWords error: ${e.message}"); emptyList() }

    /** Forgets one learned word in [language], and the phrases that end in it. */
    @Synchronized
    fun forgetWord(word: String, language: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        try {
            val db = writableDatabase
            db.delete(TABLE_WORDS, "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?", arrayOf(lower, language))
            db.delete(TABLE_BIGRAMS, "$COLUMN_NEXT_WORD = ? AND $COLUMN_LANGUAGE = ?", arrayOf(lower, language))
        } catch (e: Exception) { Log.e(TAG, "forgetWord error: ${e.message}") }
    }

    /** Forgets everything learned: words, phrases and corrections the user undid. */
    @Synchronized
    fun clearAll() {
        try {
            val db = writableDatabase
            db.delete(TABLE_WORDS, null, null)
            db.delete(TABLE_BIGRAMS, null, null)
            db.delete(TABLE_IGNORED, null, null)
            db.delete(TABLE_BLOCKED, null, null)
        } catch (e: Exception) {
            Log.e(TAG, "clearAll error: ${e.message}")
        }
    }

    /** How many words the user has taught the keyboard (all languages). */
    @Synchronized
    fun learnedWordCount(): Int = try {
        android.database.DatabaseUtils.queryNumEntries(readableDatabase, TABLE_WORDS).toInt()
    } catch (_: Exception) { 0 }
}
