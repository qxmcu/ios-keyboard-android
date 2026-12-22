package org.iosclone.keyboard.ui

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.UserDictionaryBackupHelper
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 learned-words database: per-language upgrade and a restore that never replays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearningMigrationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun taughtWordsStayLearnedOneOffsArePending() {
        val path = ctx.getDatabasePath("ios_user_dict.db")
        path.parentFile?.mkdirs(); path.delete()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE user_words (word TEXT PRIMARY KEY, frequency INTEGER, language TEXT, last_used INTEGER)")
            db.execSQL("CREATE TABLE user_bigrams (prev_word TEXT, next_word TEXT, frequency INTEGER, PRIMARY KEY (prev_word, next_word))")
            db.execSQL("CREATE TABLE user_ignored_words (word TEXT PRIMARY KEY, timestamp INTEGER)")
            db.insert("user_words", null, ContentValues().apply { put("word", "zorbly"); put("frequency", 100 + DictionaryEngine.LEARN_AFTER - 1); put("language", "QWERTY"); put("last_used", 1L) })
            db.insert("user_words", null, ContentValues().apply { put("word", "tpyo"); put("frequency", 100); put("language", "QWERTY"); put("last_used", 1L) })
            db.insert("user_bigrams", null, ContentValues().apply { put("prev_word", "see"); put("next_word", "zorbly"); put("frequency", 2) })
            db.version = 2
        }
        val db = UserDictionaryDb(ctx)
        val words = db.getAllWordsForLanguage("QWERTY").toMap()
        assertTrue("taught word still counts as learned", words.getValue("zorbly") >= DictionaryEngine.LEARN_AFTER_TYPO)
        assertEquals("one-off word is pending again", 1, words.getValue("tpyo"))
        assertTrue(db.getAllBigrams("QWERTY").isNotEmpty())
        db.close()
    }

    @Test fun backupIsNotRestoredOverExistingWords() {
        val db = UserDictionaryDb(ctx)
        db.insertOrIncrementWord("mine", "QWERTY", 5)
        // A backup with a different word exists.
        val other = UserDictionaryDb(ctx)
        UserDictionaryBackupHelper.restoreJson("""{"version":2,"user_words":[{"word":"stale","lang":"QWERTY","freq":9}],"user_bigrams":[]}""", other)
        UserDictionaryBackupHelper.backup(ctx, other, publicExport = false)
        other.writableDatabase.execSQL("DELETE FROM user_words WHERE word = 'stale'")
        UserDictionaryDb.restoreOnceIfEmpty(ctx, db)
        val words = db.getAllWordsForLanguage("QWERTY").map { it.first }
        assertTrue("mine" in words)
        assertFalse("nothing restored over existing words", "stale" in words)
        assertTrue(ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).getBoolean("dict_restored", false))
    }

    @Test fun freshInstallRestoresOnce() {
        val db = UserDictionaryDb(ctx)
        assertTrue(db.isEmpty())
        UserDictionaryBackupHelper.restoreJson("""{"version":2,"user_words":[{"word":"backedup","lang":"QWERTY","freq":9}],"user_bigrams":[]}""", db)
        UserDictionaryBackupHelper.backup(ctx, db, publicExport = false)
        db.writableDatabase.execSQL("DELETE FROM user_words")
        assertTrue(db.isEmpty())
        UserDictionaryDb.restoreOnceIfEmpty(ctx, db)
        assertTrue("backedup" in db.getAllWordsForLanguage("QWERTY").map { it.first })
        // Never again, even if emptied.
        db.writableDatabase.execSQL("DELETE FROM user_words")
        UserDictionaryDb.restoreOnceIfEmpty(ctx, db)
        assertTrue(db.isEmpty())
    }
}
