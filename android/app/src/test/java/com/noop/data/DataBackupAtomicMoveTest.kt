package com.noop.data

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataBackupAtomicMoveTest {
    @Test fun atomicReplaceReplacesDestinationAndConsumesSiblingStage() {
        val directory = Files.createTempDirectory("noop-atomic-restore").toFile()
        try {
            val live = File(directory, "noop_whoop.db")
            val staged = File(directory, "noop_whoop.db.import-new")
            live.writeText("old")
            staged.writeText("new")

            DataBackup.atomicReplace(staged, live)

            assertEquals("new", live.readText())
            assertFalse(staged.exists())
            assertTrue(live.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun preActivationMarkerCompletesVerifiedStagedRestore() = withDirectory { directory ->
        val files = RecoveryFiles(directory)
        files.live.writeText("healthy:old")
        files.backup.writeText("healthy:old")
        files.activation.writeText("healthy:new")
        files.marker.writeText("activating")

        files.recover()

        assertEquals("healthy:new", files.live.readText())
        assertFalse(files.backup.exists())
        assertFalse(files.marker.exists())
    }

    @Test fun freshInstallMarkerActivatesVerifiedStagedRestore() = withDirectory { directory ->
        val files = RecoveryFiles(directory)
        files.activation.writeText("healthy:new")
        files.marker.writeText("activating")

        files.recover()

        assertEquals("healthy:new", files.live.readText())
        assertFalse(files.marker.exists())
    }

    @Test fun postActivationMarkerKeepsVerifiedLiveAndRetiresSnapshot() = withDirectory { directory ->
        val files = RecoveryFiles(directory)
        files.live.writeText("healthy:new")
        files.backup.writeText("healthy:old")
        files.marker.writeText("activating")

        files.recover()

        assertEquals("healthy:new", files.live.readText())
        assertFalse(files.backup.exists())
        assertFalse(files.marker.exists())
    }

    @Test fun uncommittedArtifactsWithoutMarkerAreRetiredForNextImport() = withDirectory { directory ->
        val files = RecoveryFiles(directory)
        files.live.writeText("healthy:old")
        files.backup.writeText("healthy:old")
        files.activation.writeText("partial stage")
        files.settings.writeText("profile.weightKg=68")

        files.recover()

        assertEquals("healthy:old", files.live.readText())
        assertFalse(files.backup.exists())
        assertFalse(files.activation.exists())
        assertFalse(files.settings.exists())
        assertFalse(files.marker.exists())
    }

    @Test fun interruptedRestoreReplaysDurableSettingsBeforeRetiringMarker() = withDirectory { directory ->
        val files = RecoveryFiles(directory)
        files.live.writeText("healthy:new")
        files.backup.writeText("healthy:old")
        files.settings.writeText("profile.weightKg=68")
        files.marker.writeText("activating")
        var attempts = 0

        try {
            files.recover { pending ->
                attempts++
                assertEquals("profile.weightKg=68", pending.readText())
                throw IllegalStateException("simulated preference commit failure")
            }
            throw AssertionError("failed settings commit must preserve recovery state")
        } catch (_: IllegalStateException) { }
        assertTrue(files.marker.exists())
        assertTrue(files.settings.exists())

        files.recover { pending ->
            attempts++
            assertEquals("profile.weightKg=68", pending.readText())
        }

        assertEquals(2, attempts)
        assertFalse(files.marker.exists())
        assertFalse(files.settings.exists())
        assertEquals("healthy:new", files.live.readText())
    }

    @Test fun databaseAccessIsRejectedDuringExclusiveMaintenance() {
        WhoopDatabase.withExclusiveMaintenance {
            assertTrue(WhoopDatabase.isMaintenanceActive())
            try {
                WhoopDatabase.withDatabaseAccess { }
                throw AssertionError("database access should be rejected during replacement")
            } catch (_: IllegalStateException) { }
            WhoopDatabase.close() // maintenance owner may close the Room singleton without reacquiring the gate
        }
        assertFalse(WhoopDatabase.isMaintenanceActive())
        WhoopDatabase.assertDatabaseAvailable()
    }

    @Test fun concurrentNormalDatabaseAccessWaitsInsteadOfFailingAsRestore() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val first = Thread {
            runCatching {
                WhoopDatabase.withDatabaseAccess {
                    entered.countDown()
                    check(release.await(2, TimeUnit.SECONDS))
                }
            }.onFailure(failure::set)
        }
        val second = Thread {
            runCatching { WhoopDatabase.withDatabaseAccess { } }
                .onFailure(failure::set)
            secondDone.countDown()
        }

        first.start()
        assertTrue(entered.await(1, TimeUnit.SECONDS))
        second.start()
        release.countDown()
        assertTrue(secondDone.await(2, TimeUnit.SECONDS))
        first.join()
        second.join()
        assertEquals(null, failure.get())
    }

    private fun withDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("noop-restore-recovery").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private class RecoveryFiles(directory: File) {
        val live = File(directory, "noop_whoop.db")
        val backup = File(directory, "noop_whoop.db.import-bak")
        val activation = File(directory, "noop_whoop.db.import-new")
        val marker = File(directory, "noop_whoop.db.import-state")
        val settings = File(directory, "noop_whoop.db.import-settings")

        fun recover(applySettings: (File) -> Unit = {}) = DataBackup.recoverInterruptedImportBeforeOpen(
            live,
            { it.exists() && it.readText().startsWith("healthy:") },
            applySettings,
        )
    }
}
