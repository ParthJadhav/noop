package com.noop.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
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
        val templateName = "restore-candidate-template-${java.util.UUID.randomUUID()}.db"
        val template = context.getDatabasePath(templateName)
        val source = java.io.File(context.cacheDir, "malformed-restore-candidate.db")
        template.delete()
        source.delete()
        java.io.File(source.path + "-wal").delete()
        java.io.File(source.path + "-shm").delete()
        val templateDb = Room.databaseBuilder(context, WhoopDatabase::class.java, templateName).build()
        try {
            templateDb.openHelper.writableDatabase // create the exact current Room schema in an isolated file
        } finally {
            templateDb.close()
        }

        try {
            template.copyTo(source, overwrite = true)
            SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("DROP TABLE `hrSample`")
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
            }

            val identityBefore = roomIdentity(source)
            assertNotNull(identityBefore)
            val complaint = WhoopDatabase.validateRestoreCandidate(context, source)

            assertNotNull("Room should reject a same-version candidate with a missing entity table", complaint)
            assertTrue("The source candidate must remain malformed as supplied", !hasTable(source, "hrSample"))
            assertTrue("The source candidate must retain its original Room metadata", hasTable(source, "room_master_table"))
            assertEquals("Validation must not rewrite the source identity hash", identityBefore, roomIdentity(source))
        } finally {
            source.delete()
            java.io.File(source.path + "-wal").delete()
            java.io.File(source.path + "-shm").delete()
            template.delete()
            java.io.File(template.path + "-wal").delete()
            java.io.File(template.path + "-shm").delete()
        }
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
