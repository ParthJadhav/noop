package com.noop.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GattAcquisitionGateTest {
    @Test
    fun callbackSnapshotKeepsOwnerWhenConnectionChangesBeforeParsingResumes() {
        val gate = GattAcquisitionGate<Any, String, String>()
        val gattA = Any()
        val gattB = Any()
        gate.publish(gattA, "strap-a", "WHOOP4", "decoder-a")

        // This models a binder callback preempted after its one atomic snapshot read.
        val callbackSnapshot = gate.snapshotForCallback(gattA)
        assertNotNull(callbackSnapshot)
        gate.publish(gattB, "strap-b", "WHOOP5", "decoder-b")

        assertEquals("strap-a", callbackSnapshot!!.ownerId)
        assertEquals("WHOOP4", callbackSnapshot.family)
        assertEquals("decoder-a", callbackSnapshot.decoder)
        assertNull(gate.snapshotForCallback(gattA))
        assertEquals("strap-b", gate.snapshotForCallback(gattB)!!.ownerId)
    }

    @Test
    fun inPlaceRetargetAffectsLaterCallbacksButNotAlreadyCapturedCallbacks() {
        val gate = GattAcquisitionGate<Any, String, String>()
        val gatt = Any()
        gate.publish(gatt, "my-whoop", "WHOOP4", "decoder")
        val captured = gate.snapshotForCallback(gatt)!!

        assertTrue(gate.retarget(gatt, "whoop-b"))
        assertEquals("my-whoop", captured.ownerId)
        assertEquals("whoop-b", gate.snapshotForCallback(gatt)!!.ownerId)

        gate.invalidate()
        assertNull(gate.snapshotForCallback(gatt))
    }

    @Test
    fun delayedDisconnectFromRetiredGattCannotInvalidateTheCurrentSnapshot() {
        val gate = GattAcquisitionGate<Any, String, String>()
        val oldGatt = Any()
        val currentGatt = Any()
        gate.publish(oldGatt, "strap-a", "WHOOP4", "decoder-a")
        gate.publish(currentGatt, "strap-b", "WHOOP5", "decoder-b")

        // A stale disconnect handler may close oldGatt, but invalidating the active gate is only
        // valid for the matching GATT; this remains the new connection's snapshot.
        assertNull(gate.snapshotForCallback(oldGatt))
        assertTrue(!gate.invalidate(oldGatt))
        assertEquals("strap-b", gate.snapshotForCallback(currentGatt)!!.ownerId)
        assertTrue(!GattConnectionIdentity.isCurrent(oldGatt, currentGatt))
        assertTrue(GattConnectionIdentity.isCurrent(currentGatt, currentGatt))
        assertTrue(!GattDiscoveryGuard.accepts(oldGatt, currentGatt, false))
        assertTrue(GattDiscoveryGuard.accepts(currentGatt, currentGatt, gate.isCurrent(gate.snapshotForCallback(currentGatt)!!)))
        assertTrue(gate.invalidate(currentGatt))
        assertNull(gate.snapshotForCallback(currentGatt))
    }

    @Test
    fun inadmissibleCallbackClosesOnlyRetiredHandlesAndTearsDownCurrentGatt() {
        val retired = Any()
        val current = Any()
        assertEquals(
            InvalidGattCallbackAction.CLOSE_RETIRED_HANDLE,
            InvalidGattCallbackPolicy.action(retired, current),
        )
        assertEquals(
            InvalidGattCallbackAction.TEARDOWN_CURRENT_LINK,
            InvalidGattCallbackPolicy.action(current, current),
        )
        assertNull(InvalidGattCallbackPolicy.action(null, current))
    }
}
