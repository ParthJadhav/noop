package com.noop.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RollbackWalSnapshotTest {
    @Test fun committedWalFrameIsPresentInRollbackSnapshot() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbFile = File(context.cacheDir, "rollback-wal-source.db")
        val rollbackFile = File(context.cacheDir, "rollback-wal-snapshot.db")
        val walFile = File(dbFile.path + "-wal")
        dbFile.delete()
        rollbackFile.delete()
        walFile.delete()

        try {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                db.enableWriteAheadLogging()
                db.execSQL("CREATE TABLE wal_marker (value TEXT NOT NULL)")
                db.execSQL("INSERT INTO wal_marker(value) VALUES ('committed-in-wal')")
                assertTrue("The committed write should leave WAL frames", walFile.exists() && walFile.length() > 32L)

                // Snapshot while the source connection is still open. This keeps the test's setup
                // faithful: the helper itself must checkpoint the committed WAL frame before copying.
                DataBackup.createVerifiedRollbackSnapshot(dbFile, rollbackFile, walFile)
            }

            SQLiteDatabase.openDatabase(rollbackFile.path, null, SQLiteDatabase.OPEN_READONLY).use { snapshot ->
                snapshot.rawQuery("SELECT value FROM wal_marker", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("committed-in-wal", cursor.getString(0))
                }
            }
        } finally {
            dbFile.delete()
            rollbackFile.delete()
            walFile.delete()
            File(dbFile.path + "-shm").delete()
        }
    }
}
