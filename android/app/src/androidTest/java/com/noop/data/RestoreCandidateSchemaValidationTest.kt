package com.noop.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreCandidateSchemaValidationTest {
    @Test fun sameVersionRoomHashDoesNotHideMissingEntityTableAndSourceIsUntouched() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val live = WhoopDatabase.get(context)
        live.query("PRAGMA wal_checkpoint(TRUNCATE)", null).use { }

        val source = java.io.File(context.cacheDir, "malformed-restore-candidate.db")
        source.delete()
        context.getDatabasePath(WhoopDatabase.DB_NAME).copyTo(source, overwrite = true)
        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DROP TABLE `hrSample`")
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { }
        }

        val identityBefore = roomIdentity(source)
        assertNotNull(identityBefore)
        val complaint = WhoopDatabase.validateRestoreCandidate(context, source)

        assertNotNull("Room should reject a same-version candidate with a missing entity table", complaint)
        assertTrue("The source candidate must remain malformed as supplied", !hasTable(source, "hrSample"))
        assertTrue("The source candidate must retain its original Room metadata", hasTable(source, "room_master_table"))
        assertEquals("Validation must not rewrite the source identity hash", identityBefore, roomIdentity(source))
        source.delete()
    }

    private fun roomIdentity(file: java.io.File): String? =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT identity_hash FROM room_master_table LIMIT 1", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }

    private fun hasTable(file: java.io.File, table: String): Boolean =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { cursor ->
                cursor.moveToFirst()
            }
        }
}
