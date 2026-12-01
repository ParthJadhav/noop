package com.noop.ble

import com.noop.protocol.DeviceFamily
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackfillSessionCommitTest {
    @Test
    fun switchingToBWhileInsertAIsSuspendedDoesNotWriteCursorOrAckB() = runBlocking {
        val gattA = Any()
        val gattB = Any()
        val sessionA = BackfillSession(1, "strap-a", DeviceFamily.WHOOP4, gattA)
        val sessionB = BackfillSession(2, "strap-b", DeviceFamily.WHOOP5, gattB)
        var activeSession = sessionA
        val insertEntered = CompletableDeferred<Unit>()
        val resumeInsert = CompletableDeferred<Unit>()
        val insertedOwners = mutableListOf<String>()
        val cursorOwners = mutableListOf<String>()
        val ackTargets = mutableListOf<Any>()

        val endChunk = async {
            val inserted = BackfillSessionCommit.afterSuspension(sessionA, { activeSession === it }) {
                insertedOwners += sessionA.ownerId
                insertEntered.complete(Unit)
                resumeInsert.await()
                "persisted"
            } ?: return@async false

            val cursor = BackfillSessionCommit.afterSuspension(sessionA, { activeSession === it }) {
                cursorOwners += sessionA.ownerId
                Unit
            } ?: return@async false

            if (!BackfillAckTarget.accepts(
                    sessionA,
                    sessionIsCurrent = activeSession === sessionA,
                    activeGatt = activeSession.connectionToken,
                    activeOwnerId = activeSession.ownerId,
                    activeFamily = activeSession.family,
                )
            ) return@async false
            ackTargets += sessionA.connectionToken
            inserted == "persisted" && cursor == Unit
        }

        insertEntered.await()
        activeSession = sessionB
        resumeInsert.complete(Unit)

        assertFalse(endChunk.await())
        assertEquals(listOf("strap-a"), insertedOwners)
        assertTrue(cursorOwners.isEmpty())
        assertTrue(ackTargets.isEmpty())
        assertFalse(
            BackfillAckTarget.accepts(
                sessionA, true, gattB, "strap-b", DeviceFamily.WHOOP5,
            ),
        )
    }
}
