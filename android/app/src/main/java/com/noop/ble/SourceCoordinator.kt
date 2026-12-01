package com.noop.ble

import android.content.Context
import android.util.Log
import com.noop.data.DeviceRegistry
import com.noop.data.PairedDeviceRow
import com.noop.data.SourceKind
import com.noop.data.StreamBatch
import com.noop.data.WhoopRepository
import com.noop.oura.OuraRingGen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs exactly ONE device's live BLE at a time, driven by [DeviceRegistry]'s active device id.
 *
 * Faithful Kotlin twin of Strand/BLE/SourceCoordinator.swift.
 *
 * WHOOP-FIRST, ZERO REGRESSION
 * ----------------------------
 * This coordinator is a deliberate NO-OP whenever the active device is the WHOOP (id "my-whoop", any
 * `brand == "WHOOP"` row, OR an unknown id). That is the default state and EVERY state where no generic
 * strap is paired: WHOOP is active, the coordinator does nothing, and the existing WHOOP flow
 * ([WhoopBleClient.connect] via [AppViewModel.connect]) runs exactly as it does today. It only ever
 * *acts* when the active device is a NON-WHOOP generic HR strap:
 *
 *   • switching TO a generic strap → [stopWhoop] (WHOOP's existing disconnect), then start the isolated
 *     [StandardHrSource] for that strap's deviceId.
 *   • switching BACK to WHOOP     → stop the [StandardHrSource], then [startWhoop] (WHOOP's existing scan
 *     entry) — but only if we had actually been on a strap, so a plain launch with WHOOP active does NOT
 *     re-trigger a redundant WHOOP scan.
 *
 * It never imports or references [WhoopBleClient] internals: the WHOOP start/stop are injected closures
 * from the composition root, so the two BLE flows stay fully decoupled (mirrors [StandardHrSource]'s
 * isolation). Live HR from a strap is pushed as an owner-tagged event through [liveSink]; the app also
 * updates the shared display state, but workout capture consumes the event stream only.
 *
 * On Android the registry exposes the active id as a one-shot suspend read (not a published flow like
 * Swift's `@Published activeDeviceId`), so the app calls [onActiveDeviceChanged] after any registry
 * mutation that can change the active device (the Devices screen's setActive — the next task), and
 * [start] reconciles once against the current active id at launch (a no-op for a single-WHOOP install).
 */
class SourceCoordinator(
    /** Android [Context] for the strap source's own scanner/GATT. Non-null in production (set at the
     *  composition root); nullable ONLY so the registry-driven paths (e.g. identity adoption) are
     *  exercisable on the plain JVM without Android — required at the single strap-path use site. */
    private val context: Context?,
    private val registry: DeviceRegistry,
    /** The store the strap source persists into. Non-null in production; nullable for the same JVM-test
     *  reason as [context] — required at the single strap-path use site, untouched by the WHOOP/adoption
     *  paths. */
    private val repository: WhoopRepository?,
    /** Push a strap's live HR/R-R into whatever the UI observes (e.g. `ble::publishExternalLiveHr`). */
    private val liveSink: (HrMeasurementEvent) -> Unit,
    /** Re-trigger WHOOP's EXISTING scan/connect entry point (e.g. `AppViewModel.connect`). */
    private val startWhoop: () -> Unit,
    /** Pause WHOOP via its EXISTING teardown (e.g. `AppViewModel.disconnect` → `ble.disconnect`). */
    private val stopWhoop: () -> Unit,
    /**
     * Pin the WHOOP connection to ONE strap by its persisted `peripheralId` (the MAC address), or null to
     * clear the pin back to "connect to the first WHOOP found". Wraps [WhoopBleClient.preferredAddress].
     * Called only on a WHOOP transition; nil on the legacy "my-whoop" path (unchanged). Default no-op keeps
     * the existing `SourceCoordinator(...)` call sites compiling unchanged. (MW-2/MW-3)
     */
    private val setWhoopPreferredAddress: (String?) -> Unit = {},
    /**
     * Re-point which device id live WHOOP samples store under. Wraps [WhoopBleClient.setActiveDeviceId].
     * Called for every active WHOOP, including the seeded "my-whoop", so returning to legacy identity
     * cannot leave the previous WHOOP id attached to the GATT. Default no-op keeps existing call sites.
     */
    private val setWhoopActiveDeviceId: (String) -> Unit = {},
    /** Background scope for the suspend registry reads + persist. SupervisorJob keeps one failure from
     *  cancelling the others; IO keeps DB work off the main thread. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** Diagnostic sink for the multi-WHOOP identity-adoption "different strap connected" notice — the
     *  Android analogue of Swift's `live.append(log:)`. Defaults to logcat; tests inject a capturing
     *  closure to assert the wording. Inert on the single-WHOOP path (the message only fires on a
     *  registered-but-mismatched strap). */
    private val log: (String) -> Unit = { Log.i("SourceCoordinator", it) },
    /** Diagnostic sink for the ISOLATED generic-HR source's connect lifecycle. Wired at the composition
     *  root to [WhoopBleClient.externalLog] so generic-HR lines land in the SAME in-app strap log the user
     *  exports (issue #421 — the Polar/Wahoo/Coospo/Garmin-HRM path was previously invisible). Passed into
     *  [StandardHrSource] as its `log`; kept SEPARATE from [log] above (which defaults to logcat and only
     *  carries the multi-WHOOP adoption notice). Default no-op keeps existing call sites compiling. */
    private val straplog: (String) -> Unit = {},
    /** Push a strap's battery percent into the live state (e.g. `ble::publishExternalBattery`), so a
     *  generic strap / FTMS machine surfaces its charge where the WHOOP strap battery does. Default no-op
     *  keeps existing call sites + JVM tests compiling unchanged. */
    private val batterySink: (Int) -> Unit = {},
    /** Push the latest instantaneous speed/cadence/power from a connected standard fitness sensor
     *  (RSC/CSC/CPS), read ADDITIVELY alongside HR by [StandardHrSource], into the live state the in-workout
     *  UI observes (wired at the composition root to `ble::publishExternalSensorMetrics`). PURE ADDITIVE — it
     *  never touches HR/R-R/persistence/scoring, only the additive sensor readout. Forwarded only on the
     *  generic-HR strap path (a footpod / bike sensor / power meter rides StandardHrSource). Default no-op
     *  keeps existing call sites + JVM tests compiling unchanged. */
    private val sensorSink: (StandardHrSource.SensorMetrics) -> Unit = {},
    /** Current clickwrap state. WHOOP remains governed by its existing consent/startup flow; this gate
     *  applies only to non-WHOOP sources, which must not scan or reconnect before terms acceptance. */
    private val canRunNonWhoop: () -> Boolean = { true },
) {

    /** Latest instantaneous speed/cadence/power from the active standard fitness sensor (RSC/CSC/CPS),
     *  read ADDITIVELY alongside HR by [StandardHrSource]. The in-workout UI observes this to surface the
     *  values beside heart rate. PURE ADDITIVE — fed only by the generic-HR strap path; reset to empty when
     *  no strap source is live, so a stale readout can't outlive the link. Never carries HR / scoring. */
    private val _sensorMetrics = MutableStateFlow(StandardHrSource.SensorMetrics())
    val sensorMetrics: StateFlow<StandardHrSource.SensorMetrics> = _sensorMetrics.asStateFlow()

    /** The active Oura source's live adopt outcome, mirrored so the Add-Oura wizard can leave its Adopting
     *  step (success -> close, failed -> the honest Failed step). [AdoptPhase.Idle] whenever no Oura source
     *  is live, so a stale outcome never drives a wizard transition. Mirrors Swift `AppModel.ouraAdoptPhase`. */
    private val _ouraAdoptPhase = MutableStateFlow(OuraLiveSource.AdoptPhase.Idle)
    val ouraAdoptPhase: StateFlow<OuraLiveSource.AdoptPhase> = _ouraAdoptPhase.asStateFlow()

    /** The active Oura source's honest needs-pairing message (null when none). The wizard treats a non-null
     *  value during Adopting as an honest failure too (covers no-ack / ack!=OK paths). null whenever no Oura
     *  source is live. Mirrors Swift `AppModel.ouraNeedsPairing`. */
    private val _ouraNeedsPairing = MutableStateFlow<String?>(null)
    val ouraNeedsPairing: StateFlow<String?> = _ouraNeedsPairing.asStateFlow()

    /** Collects the active Oura source's adoptPhase / needsPairing into the mirrors above; cancelled and
     *  nulled on teardown so a forgotten ring never leaks a stale outcome. */
    private var ouraStateJob: kotlinx.coroutines.Job? = null

    /** The lazily-created generic-strap source. null until the first switch to a strap; reused after. */
    private var standardSource: StandardHrSource? = null
    /** The lazily-created FTMS gym-equipment source. null until the first switch to a gym machine. An FTMS
     *  device (sourceKind "ftms") is a non-WHOOP live source, so it runs through the SAME strap edge as
     *  [standardSource] — only the source object differs. Exactly one of the two is ever live at a time. */
    private var ftmsSource: FtmsSource? = null
    /** The lazily-created EXPERIMENTAL Huami source (Amazfit / Zepp / Mi Band). null until the first switch
     *  to a "huami" device. Like the others it's a non-WHOOP live source sharing the same strap edge —
     *  exactly one of the non-WHOOP sources is ever live at a time. */
    private var huamiSource: HuamiHrSource? = null
    /** The lazily-created EXPERIMENTAL Oura ring source (gen3 / gen4 / gen5). null until the first switch
     *  to an "oura" device. Like the others it's a non-WHOOP live source sharing the same strap edge:
     *  exactly one of the non-WHOOP sources is ever live at a time. Owns its OWN scanner/GATT and never
     *  touches the WHOOP BLE client; surfaces only the ring's OWN raw signals + open event tags (NOOP
     *  computes its own Charge/Rest), never Oura's encrypted readiness/sleep scores. */
    private var ouraSource: OuraLiveSource? = null
    /** The deviceId the active non-WHOOP source ([standardSource]/[ftmsSource]/[huamiSource]/[ouraSource])
     *  runs for. */
    private var activeStrapId: String? = null
    /** The WHOOP registry id we last pointed the connection at, so a WHOOP→WHOOP switch is detected and a
     *  repeat activation of the SAME WHOOP is a no-op. null until the first WHOOP activation. (MW-3) */
    private var activeWhoopId: String? = null
    /** True once we've transitioned onto a generic strap. While false (the default / WHOOP-active state)
     *  switching to WHOOP is a pure no-op — we never issue a redundant WHOOP (re)scan. */
    private var onStrap = false
    /** The last active id we reconciled, so a repeated [onActiveDeviceChanged] for the same id is a no-op
     *  (mirrors Swift's `removeDuplicates()` on the published active id). */
    private var lastSeenId: String? = null
    /** The address of the strap the WHOOP link is CURRENTLY connected to, learned from
     *  [connectedPeripheralChanged]. Lets a WHOOP→WHOOP make-active adopt IN PLACE when the newly-activated
     *  row is the same physical strap (#74 keep): a stop/start churn there would drop the live link and
     *  reconnect through the scan path. Cleared on disconnect (null address). */
    private var connectedWhoopAddress: String? = null

    /**
     * Reconcile once against the CURRENT active id (launch). For a single-WHOOP install this resolves to
     * the WHOOP and is a pure no-op, so the existing WHOOP startup is untouched.
     */
    fun start() {
        scope.launch {
            val id = registry.activeDeviceId() ?: WhoopBleClient.DEFAULT_DEVICE_ID
            reconcile(id)
        }
    }

    /**
     * Called by the app after a registry mutation that can change the active device (Devices-screen
     * setActive). Resolves the device for [id] and reconciles which live source runs. Idempotent: a
     * repeated call for the same id is dropped (the `removeDuplicates()` equivalent).
     */
    fun onActiveDeviceChanged(id: String) {
        scope.launch { reconcile(id) }
    }

    /** Retry the persisted active source after the terms gate is accepted. */
    fun onCurrentTermsAccepted() {
        scope.launch {
            // A prior launch or active-device change may have been held at the terms gate. Force the
            // current registry selection through reconciliation now that the gate has opened.
            lastSeenId = null
            val id = registry.activeDeviceId() ?: WhoopBleClient.DEFAULT_DEVICE_ID
            reconcile(id)
        }
    }

    /**
     * The BLE engine connected to a WHOOP strap at [address] (null on disconnect). Persist that stable
     * identity onto the CURRENTLY ACTIVE device when it's a WHOOP and hasn't adopted one yet — so the
     * legacy "my-whoop" learns its strap's address on first connect, and a freshly-paired WHOOP confirms
     * its identity. Faithful twin of macOS `SourceCoordinator.connectedPeripheralChanged(to:)` (the sink
     * fed by `BLEManager.connectedPeripheralUUID`), INCLUDING the different-strap guard.
     *
     * Guards (so this never corrupts the registry):
     *   • null address (a disconnect/never-connected republish) → ignore.
     *   • the active device is NOT a WHOOP (a generic strap is active) → ignore; this connection isn't ours.
     *   • the active WHOOP already has a DIFFERENT non-null peripheralId → a different strap connected; LOG
     *     it and do NOT clobber the stored identity (would mis-map another strap's samples onto this row).
     *   • it already matches → nothing to write.
     */
    fun connectedPeripheralChanged(address: String?) {
        // Track the live strap's address for the WHOOP->WHOOP adopt-in-place skip (#74). A null address is a
        // disconnect/never-connected republish: clear it so a later make-active can't wrongly match a stale
        // link, then fall through to the existing ignore.
        connectedWhoopAddress = address
        if (address == null) return
        scope.launch {
            val activeId = registry.activeDeviceId() ?: return@launch
            val devices = registry.all()
            val row = devices.firstOrNull { it.id == activeId }
            if (!isWhoop(activeId, devices) || row == null) return@launch

            val existing = row.peripheralId
            when {
                existing == null ->
                    // First connect for this WHOOP row → adopt the strap's stable identity (its address).
                    registry.setPeripheralId(activeId, address)
                existing.equals(address, ignoreCase = true) -> {
                    // Already adopted this exact strap → nothing to do.
                }
                else ->
                    // A DIFFERENT strap connected under this WHOOP row. Never silently overwrite — that would
                    // mis-map another physical strap's samples onto this device. Log and leave the stored id.
                    log(
                        "Multi-WHOOP: active device $activeId is registered to strap $existing but " +
                            "$address connected — not overwriting.",
                    )
            }
        }
    }

    private suspend fun reconcile(id: String) {
        if (id == lastSeenId) return
        val devices = registry.all()
        // Do not record the id while blocked: acceptance must reconcile even if this is the same
        // persisted active id. This check precedes switch/teardown so no non-WHOOP scanner or
        // reconnect schedule can be started while the current terms version is pending.
        if (!isWhoop(id, devices) && !canRunNonWhoop()) return
        lastSeenId = id
        // CONTAIN every device-switch failure here. reconcile is the single entry point for both
        // start() (launch, against the PERSISTED active id) and onActiveDeviceChanged(), and it runs
        // inside a bare `scope.launch {}` — a SupervisorJob does NOT stop an uncaught throw from
        // killing the process, so before this guard a throw while activating a generic strap crashed
        // the app, and because the active id is persisted it crash-LOOPED on every launch (#421
        // regression: making a Polar H10 active bricked the app). A strap switch must never crash the
        // app. We log the exception into the EXPORTABLE strap log too, so the next shared log reveals
        // the exact underlying throw, and reset lastSeenId so the user can retry after switching away.
        try {
            if (isWhoop(id, devices)) switchToWhoop(id, devices) else switchToStrap(id, devices)
        } catch (t: Throwable) {
            lastSeenId = null
            log("SourceCoordinator: device switch to '$id' failed: ${t.javaClass.simpleName}: ${t.message}")
            straplog("HR-strap: activating this device failed (${t.javaClass.simpleName}: ${t.message}) - " +
                "staying on the previous source. Please share this log so we can fix it.")
        }
    }

    /**
     * Active device is a WHOOP ([id]). Three churn-guarded sub-cases, mirroring macOS
     * `SourceCoordinator.switchToWhoop`:
     *   • Already streaming this exact WHOOP with no strap in between → pure no-op (the dormant default;
     *     the single-WHOOP launch lands here and touches nothing but the initial preferred-address).
     *   • Coming back from a generic strap → stop that source, point WHOOP at this id, resume its scan.
     *   • A DIFFERENT WHOOP → drop the current link, re-point (preferred address + deviceId), reconnect.
     */
    private fun switchToWhoop(id: String, devices: List<PairedDeviceRow>) {
        // Already streaming this exact WHOOP with no strap in between → nothing to do.
        if (!onStrap && activeWhoopId == id) return

        val peripheralId = devices.firstOrNull { it.id == id }?.peripheralId

        when {
            onStrap -> {
                // Coming back from a generic strap / FTMS machine: tear that source down first, then resume.
                tearDownNonWhoopSource()
                activeStrapId = null
                onStrap = false
                pointWhoop(id, peripheralId)
                startWhoop()
            }
            activeWhoopId == null -> {
                // First WHOOP activation of the session (the normal launch path). Set the targeting so the
                // existing WHOOP flow — kicked off elsewhere on launch — uses it. The owner id is always
                // synchronized, including seeded "my-whoop"; this path still performs NO scan/disconnect.
                pointWhoop(id, peripheralId)
            }
            peripheralId != null && peripheralId.equals(connectedWhoopAddress, ignoreCase = true) -> {
                // WHOOP → the SAME physical strap (make-active on the row we're already connected to, e.g. the
                // pick-same-strap Add flow): adopt IN PLACE. A stop/start churn here would drop the #74-kept
                // live link and force a scan reconnect (wrong-family default + OS-bond status=133). Just
                // re-point the targeting so samples land under this id; the connection is untouched.
                pointWhoop(id, peripheralId)
            }
            else -> {
                // WHOOP → a DIFFERENT WHOOP: drop the current link, re-point, and reconnect.
                stopWhoop()
                pointWhoop(id, peripheralId)
                startWhoop()
            }
        }
    }

    /**
     * Apply the WHOOP targeting for the now-active WHOOP [id]. Always sets the preferred address (null for
     * the legacy "my-whoop" → connect to any WHOOP, unchanged). Re-points the sample deviceId for every
     * active WHOOP, including "my-whoop", so returning to it cannot retain another strap's owner. Records
     * [activeWhoopId] for future change detection. Mirrors macOS
     * `pointWhoop`.
     */
    private fun pointWhoop(id: String, peripheralId: String?) {
        setWhoopPreferredAddress(peripheralId)
        setWhoopActiveDeviceId(id)
        activeWhoopId = id
    }

    /**
     * Active device is a generic strap. Pause WHOOP (once, on the WHOOP→strap edge) and run the isolated
     * [StandardHrSource] for this strap's deviceId. Re-running for the SAME id is a no-op.
     */
    private fun switchToStrap(id: String, devices: List<PairedDeviceRow>) {
        if (activeStrapId == id) return   // already streaming this source → no churn
        if (!onStrap) stopWhoop()         // leaving WHOOP for the first non-WHOOP source → pause its BLE
        tearDownNonWhoopSource()          // source→source: stop the previous source first

        // Non-null in production (set at the composition root); only the JVM-test paths that never reach a
        // strap switch leave it null. Fail loudly rather than silently no-op if that invariant breaks.
        val ctx = requireNotNull(context) { "SourceCoordinator.context is required to run a strap source" }
        val row = devices.firstOrNull { it.id == id }
        val address = row?.peripheralId

        // Route by sourceKind: an FTMS gym machine runs the FtmsSource; an EXPERIMENTAL Huami device
        // (Amazfit / Zepp / Mi Band) runs the HuamiHrSource; an EXPERIMENTAL Oura ring runs the
        // OuraLiveSource; everything else is a generic HR strap on StandardHrSource. All are non-WHOOP
        // live sources sharing this same strap edge.
        if (row?.sourceKind == SourceKind.ftms.name) {
            val source = FtmsSource(
                context = ctx,
                liveSink = { hr, timestampMillis -> liveSink(HrMeasurementEvent(id, timestampMillis, hr)) },
                onBattery = batterySink,                          // machine battery → the same live state
                log = straplog,
            )
            if (!address.isNullOrEmpty()) source.connect(address) else source.scan()
            ftmsSource = source
        } else if (row?.sourceKind == SourceKind.huami.name) {
            val repo = requireNotNull(repository) { "SourceCoordinator.repository is required to persist Huami samples" }
            val source = HuamiHrSource(
                context = ctx,
                deviceId = id,
                liveSink = { hr, timestampMillis -> liveSink(HrMeasurementEvent(id, timestampMillis, hr)) },
                persist = { batch: StreamBatch, deviceId: String ->
                    scope.launch { runCatching { repo.insert(batch, deviceId) } }
                },
                log = straplog,
                onBattery = batterySink,
            )
            if (!address.isNullOrEmpty()) source.connect(address) else source.scan()
            huamiSource = source
        } else if (row?.sourceKind == SourceKind.oura.name) {
            val repo = requireNotNull(repository) { "SourceCoordinator.repository is required to persist Oura samples" }
            // The ring generation is carried on the row's model ("Oura Ring 3/4/5"); recover it so the
            // transport clamps the MTU + picks the gen-appropriate live-HR enable command set. Defaults to
            // gen3 if the model is missing/unrecognised (OuraRingGen.from).
            val ringGen = OuraRingGen.from(row?.model ?: "")
            val source = OuraLiveSource(
                context = ctx,
                deviceId = id,
                ringGen = ringGen,
                liveSink = { hr, rr, timestampMillis -> liveSink(HrMeasurementEvent(id, timestampMillis, hr, rr)) },
                // The 16-byte application install key, read from the at-rest-encrypted key store keyed by
                // this ring's device id. INJECTED, never hardcoded; null drives OuraLiveSource's honest
                // needs-pairing path (no faked data). Read fresh on each connect so a key provisioned
                // mid-session (the adopt install) is picked up on the post-install re-auth.
                authKey = { OuraInstallKeyStore.load(ctx, id) },
                persist = { batch: StreamBatch, deviceId: String ->
                    scope.launch { runCatching { repo.insert(batch, deviceId) } }
                },
                log = straplog,           // Oura connect/auth/stream lifecycle → the SAME exported strap log (#421)
                onBattery = batterySink,  // ring battery → the same live state the WHOOP strap battery uses
            )
            // CONSUME the one-shot adopt-intent the wizard armed after its irreversible-consent gate AND its
            // second "Take over" confirm (and ONLY then). True permits the DANGEROUS post-factory-reset key
            // install for THIS session; the Advanced-key path and every later read-only reconnect read false,
            // so they NEVER provision a key (OURA_PROTOCOL.md s3.2). One-shot by design: a single consent
            // provisions ONE install. setAdoptIntent must run BEFORE connect (the driver is built per connect
            // with allowKeyInstall wired from it).
            if (OuraInstallKeyStore.consumePendingAdopt(ctx, id)) {
                source.setAdoptIntent(true)
                straplog("Oura: adopt consent granted - this session may install NOOP's key")
            }
            // Mirror this source's live adopt outcome + honest needs-pairing message so the wizard can leave
            // its Adopting step on a confirmed streaming (success) or an honest Failed. Reset on teardown.
            ouraStateJob?.cancel()
            ouraStateJob = scope.launch {
                launch { source.adoptPhase.collect { _ouraAdoptPhase.value = it } }
                launch { source.needsPairing.collect { _ouraNeedsPairing.value = it } }
            }
            if (!address.isNullOrEmpty()) source.connect(address) else source.scan()
            ouraSource = source
        } else {
            val repo = requireNotNull(repository) { "SourceCoordinator.repository is required to persist strap samples" }
            val source = StandardHrSource(
                context = ctx,
                deviceId = id,
                liveSink = { hr, rr, timestampMillis -> liveSink(HrMeasurementEvent(id, timestampMillis, hr, rr)) },
                persist = { batch: StreamBatch, deviceId: String ->
                    scope.launch { runCatching { repo.insert(batch, deviceId, com.noop.data.DataOrigin.LOCAL_SENSOR) } }
                },
                log = straplog,   // generic-HR lifecycle → the SAME exported strap log (issue #421)
                onBattery = batterySink,  // strap battery → the same live state the WHOOP strap battery uses
                sensorSink = { metrics ->
                    // Additive speed/cadence/power → the coordinator's own flow the in-workout UI observes,
                    // AND the optionally-injected sink (default no-op). Never HR / R-R / scoring.
                    _sensorMetrics.value = metrics
                    sensorSink(metrics)
                },
            )
            // CONNECT to the active strap's known BLE address, don't just scan. The previous code only
            // called scan() (it discovered the strap and listed it, but never connected) — so a Polar H10
            // etc. showed up as "found" yet never streamed (#421). connect(address) connects directly via
            // getRemoteDevice; we fall back to a bare scan only if the registry row has no address.
            if (!address.isNullOrEmpty()) source.connect(address) else source.scan()
            standardSource = source
        }
        activeStrapId = id
        onStrap = true
    }

    /** Stop whichever non-WHOOP source (standard strap, FTMS machine, Huami device, or Oura ring) is live,
     *  and drop the reference. Idempotent. Exactly one is ever live, but we stop all defensively. */
    private fun tearDownNonWhoopSource() {
        standardSource?.stop(); standardSource = null
        ftmsSource?.stop(); ftmsSource = null
        huamiSource?.stop(); huamiSource = null
        ouraSource?.stop(); ouraSource = null
        // Stop mirroring the (now torn-down) Oura source and clear the mirrors so a stale adopt outcome /
        // needs-pairing message never outlives the source or drives a later wizard transition.
        ouraStateJob?.cancel(); ouraStateJob = null
        _ouraAdoptPhase.value = OuraLiveSource.AdoptPhase.Idle
        _ouraNeedsPairing.value = null
        // A stale speed/cadence/power readout must not outlive the strap session (the source's own stop()
        // already pushes an empty SensorMetrics, but reset here too so leaving for WHOOP / FTMS / Huami —
        // none of which feed this flow — is clean and immediate).
        _sensorMetrics.value = StandardHrSource.SensorMetrics()
    }

    companion object {
        /**
         * Classify a device id as WHOOP vs a generic strap. WHOOP if the id is the canonical "my-whoop",
         * the registry row's `brand` is "WHOOP" (case-insensitive), OR the id is unknown — unknown ids
         * default to WHOOP so the coordinator stays dormant rather than ever stealing the WHOOP's BLE.
         * Mirrors Swift `SourceCoordinator.isWhoop`.
         */
        fun isWhoop(id: String, devices: List<PairedDeviceRow>): Boolean {
            if (id == WhoopBleClient.DEFAULT_DEVICE_ID) return true
            val device = devices.firstOrNull { it.id == id } ?: return true
            return isWhoop(device)
        }

        /** A device is WHOOP when its id is "my-whoop" or its brand is "WHOOP" (the seeded row's brand). */
        fun isWhoop(device: PairedDeviceRow): Boolean =
            device.id == WhoopBleClient.DEFAULT_DEVICE_ID ||
                device.brand.equals("WHOOP", ignoreCase = true)
    }
}
