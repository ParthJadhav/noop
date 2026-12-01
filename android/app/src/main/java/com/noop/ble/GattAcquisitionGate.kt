package com.noop.ble

import java.util.concurrent.atomic.AtomicReference

/** Identity check shared with disconnect handling; BluetoothGatt equality is object identity. */
object GattConnectionIdentity {
    fun isCurrent(sourceGatt: Any?, activeGatt: Any?): Boolean =
        sourceGatt != null && sourceGatt === activeGatt
}

enum class InvalidGattCallbackAction { CLOSE_RETIRED_HANDLE, TEARDOWN_CURRENT_LINK }

object InvalidGattCallbackPolicy {
    fun action(sourceGatt: Any?, activeGatt: Any?): InvalidGattCallbackAction? = when {
        sourceGatt == null -> null
        sourceGatt === activeGatt -> InvalidGattCallbackAction.TEARDOWN_CURRENT_LINK
        else -> InvalidGattCallbackAction.CLOSE_RETIRED_HANDLE
    }
}

/** Testable gate for service-discovery side effects, which must match both active GATT and snapshot. */
object GattDiscoveryGuard {
    fun accepts(sourceGatt: Any?, activeGatt: Any?, snapshotIsCurrent: Boolean): Boolean =
        GattConnectionIdentity.isCurrent(sourceGatt, activeGatt) && snapshotIsCurrent
}

/** Immutable ownership/configuration captured by one GATT callback before it parses any bytes. */
data class GattAcquisitionSnapshot<G : Any, F, D>(
    val gatt: G,
    val ownerId: String,
    val family: F,
    val decoder: D,
    val accepting: Boolean,
)

/** Atomically publishes the current GATT's owner and decoder configuration for binder callbacks. */
class GattAcquisitionGate<G : Any, F, D> {
    private val current = AtomicReference<GattAcquisitionSnapshot<G, F, D>?>(null)

    fun publish(gatt: G, ownerId: String, family: F, decoder: D) {
        current.set(GattAcquisitionSnapshot(gatt, ownerId, family, decoder, accepting = true))
    }

    fun snapshotForCallback(gatt: G): GattAcquisitionSnapshot<G, F, D>? {
        val snapshot = current.get() ?: return null
        return snapshot.takeIf { it.accepting && it.gatt === gatt }
    }

    /** True only while this exact ownership/configuration snapshot remains the published one. */
    fun isCurrent(snapshot: GattAcquisitionSnapshot<G, F, D>): Boolean {
        val active = current.get() ?: return false
        return active.accepting && active.gatt === snapshot.gatt &&
            active.ownerId == snapshot.ownerId && active.family == snapshot.family &&
            active.decoder === snapshot.decoder
    }

    fun retarget(gatt: G, ownerId: String): Boolean = update(gatt) { it.copy(ownerId = ownerId) }

    fun updateConfiguration(gatt: G, family: F, decoder: D): Boolean =
        update(gatt) { it.copy(family = family, decoder = decoder) }

    fun invalidate() {
        while (true) {
            val old = current.get() ?: return
            if (!old.accepting || current.compareAndSet(old, old.copy(accepting = false))) return
        }
    }

    /** Retire only the snapshot belonging to [gatt]; a delayed A callback cannot invalidate B. */
    fun invalidate(gatt: G): Boolean {
        while (true) {
            val old = current.get() ?: return false
            if (old.gatt !== gatt) return false
            if (!old.accepting || current.compareAndSet(old, old.copy(accepting = false))) return true
        }
    }

    private inline fun update(
        gatt: G,
        transform: (GattAcquisitionSnapshot<G, F, D>) -> GattAcquisitionSnapshot<G, F, D>,
    ): Boolean {
        while (true) {
            val old = current.get() ?: return false
            if (!old.accepting || old.gatt !== gatt) return false
            if (current.compareAndSet(old, transform(old))) return true
        }
    }
}
