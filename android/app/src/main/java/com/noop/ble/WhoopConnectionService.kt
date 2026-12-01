package com.noop.ble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.noop.NoopApplication
import com.noop.R
import com.noop.alarm.SleepWindowWatcher
import com.noop.alarm.SmartAlarmScheduler
import com.noop.alarm.SmartAlarmStore
import com.noop.analytics.IllnessWatch
import com.noop.analytics.RestScorer
import com.noop.data.DailyMetric
import com.noop.data.WhoopDatabase
import com.noop.location.GpsSession
import com.noop.location.LocationTracker
import com.noop.notif.BatteryAlertNotifier
import com.noop.notif.IllnessAlertNotifier
import com.noop.ui.NoopPrefs
import com.noop.ui.appLaunchIntent
import com.noop.widget.WidgetSnapshot
import com.noop.widget.WidgetSnapshotStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Foreground service that keeps the WHOOP BLE connection alive while the app is backgrounded or
 * closed.
 *
 * Android tears a process down shortly after its last Activity goes away, which is exactly why
 * people on Reddit saw the strap disconnect the moment they closed NOOP. A started foreground
 * service — with an ongoing notification — keeps the process (and therefore the
 * [com.noop.NoopApplication]-owned [WhoopBleClient] and its GATT link) resident, so heart rate
 * keeps streaming and offloads keep landing in the background.
 *
 * It does **not** own or drive the connection during normal foreground use: it holds the process up
 * and mirrors the client's [LiveState] into the notification. Start/stop is gated by a Settings
 * toggle (see `NoopPrefs.backgroundConnection`); a persisted paired-strap connection may also be
 * restored after boot, package replacement, or a sticky-service restart, subject to Android's
 * foreground-service rules and the user's explicit-disconnect guard.
 *
 * The matching capability on macOS is free: `AppModel` is an app-level `@StateObject` kept alive by
 * the menu-bar extra, so closing the window leaves the strap connected.
 */
/**
 * One tick of the ongoing-notification/widget stream. Carries TWO day rows on purpose (#911):
 * [todayRow] is the naive/unscored today row the notification's Recovery line reads (honest-null until
 * tonight is scored), while [anchorRow] is the widget-only carried anchor (today when scored, else the
 * freshest prior scored day) so the widget describes the same day as Today without the notification ever
 * showing a carried figure as if it were live.
 */
private data class NotifyTick(
    val state: LiveState,
    val todayRow: DailyMetric?,
    val anchorRow: DailyMetric?,
    val illness: String?,
)

class WhoopConnectionService : Service() {


    /** Main-thread scope used only to mirror [LiveState] into the notification. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The single live-state→notification collector. Re-`start`s land here repeatedly (on every
     *  connect, plus any OS restart), so we cancel the old one before launching a new one. */
    private var notifyJob: Job? = null

    /** Watches [GpsSession] and runs the platform location stream while a GPS workout is active. This
     *  is what makes route tracking survive the screen turning off (#215): the collection lives on the
     *  always-on service, not the Activity-scoped ViewModel that Android cancels when it's cleared. */
    private var gpsGateJob: Job? = null

    /** The actual location collector, alive only while a GPS workout is in flight. Cancelled (which
     *  removes the LocationManager updates via the stream's awaitClose) the moment the workout ends. */
    private var gpsJob: Job? = null

    /** Platform-GPS wrapper (no Google Play Services). Lazily built — the service holds a Context. */
    private val locationTracker by lazy { LocationTracker(this) }

    /** Last illness-watch evaluation seen by the collector — clear→raised is the notify edge.
     *  In-memory on purpose: the persisted once-a-day gate (NoopPrefs) handles dedupe across
     *  process restarts and the AppViewModel call site. */
    private var lastIllnessAlert: String? = null

    /** Smart-alarm light-sleep watcher (#207). Feeds the live HR while we're inside the wake window
     *  and, on a lighter-phase reading, advances the GUARANTEED alarm earlier. It can only ever move
     *  the alarm earlier within the window — the hard deadline scheduled via AlarmManager is the floor
     *  of safety, so if BLE drops or no light sleep is found the user is still woken at the window end.
     *  The detector is reset each time we (re)enter a window. */
    private val sleepWatcher = SleepWindowWatcher()
    private var inAlarmWindow = false

    /** The smart-alarm HR collector, alive for the life of the service. */
    private var alarmJob: Job? = null

    private val ble get() = (application as NoopApplication).ble
    private val repo get() = (application as NoopApplication).repository

    /**
     * Watches the OS Bluetooth radio so turning it off immediately tears down NOOP's orphaned GATT
     * link (#314). Without this there is no ACTION_STATE_CHANGED listener at all, so the radio going off
     * never reaches [WhoopBleClient] — the link stays "connected", the UI keeps showing live HR/buzz/sync
     * that isn't real, and the next write crashes on a dead binder (iOS/macOS are immune because
     * CoreBluetooth's send() is state-guarded). Registered while the FGS is alive (it is the long-lived
     * owner of the connection) and unregistered in [onDestroy]. STATE_TURNING_OFF/OFF → teardown +
     * connected=false; STATE_ON → resume the connection.
     */
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                // Catch TURNING_OFF (the earliest signal) AND OFF — by TURNING_OFF the binder is already
                // on its way down, so tearing down here pre-empts the crash window.
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> ble.onBluetoothRadioOff()
                BluetoothAdapter.STATE_ON -> ble.onBluetoothRadioOn()
            }
        }
    }

    /** True once [bluetoothStateReceiver] is registered, so repeat onStartCommands don't double-register
     *  (which would later throw on a single unregister). */
    private var bluetoothReceiverRegistered = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeService = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (WhoopDatabase.isMaintenanceActive() && intent?.action != ACTION_STOP) {
            runCatching { ble.disconnect() }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // The notification "Disconnect" action routes back here as a self-intent.
        if (intent?.action == ACTION_STOP) {
            NoopPrefs.setUserDisconnected(this, true)
            runCatching { ble.disconnect() }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // A new terms version can be pending while the OS tries a sticky or boot restoration.
        // Stop before any reconnect; the Activity retries only after explicit acceptance.
        if (!NoopPrefs.currentTermsAccepted(this)) {
            runCatching { ble.disconnect() }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        ensureChannel()
        // Must call startForeground promptly after startForegroundService(). If it fails (e.g. the
        // API 34 connectedDevice type needs BLUETOOTH_CONNECT and the user denied it) we stop cleanly
        // rather than crash — the connection itself keeps working in the foreground regardless.
        if (!startForegroundCompat(buildNotification(ble.state.value, null))) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Android may recreate a sticky service in a fresh process with a null Intent after reclaiming
        // memory. Resume only when the user's background-connection preference remains enabled.
        if (intent == null || intent.action == ACTION_RESTORE) {
            if (!NoopPrefs.backgroundConnection(this)) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            if (NoopPrefs.userDisconnected(this)) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            val saved = NoopPrefs.lastDevice(this)
            if (saved == null) {
                android.util.Log.w("NOOP", "Service restarted without a saved strap; waiting for app launch")
                stopSelf(startId)
                return START_NOT_STICKY
            }
            val (address, model) = saved
            val app = application as NoopApplication
            scope.launch {
                if (!app.canRestoreSavedWhoop(address)) {
                    android.util.Log.i("NOOP", "Not restoring saved WHOOP because it does not match the active source")
                    stopSelf(startId)
                    return@launch
                }
                runCatching { ble.reconnectToAddress(address, model) }
                    .onFailure { android.util.Log.e("NOOP", "Couldn't resume saved strap", it) }
            }
        }

        // Listen for the OS Bluetooth radio toggling so turning it off tears the link down at once (#314).
        // Guarded so repeat onStartCommands (every connect / OS restart) don't stack registrations.
        if (!bluetoothReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    bluetoothStateReceiver,
                    IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }.onSuccess { bluetoothReceiverRegistered = true }
        }

        // Keep the ongoing notification in step with the live connection state AND today's recovery
        // (the 15-min IntelligenceEngine recompute), so it re-posts when either changes — a glanceable
        // poor-man's Live Activity (#42). daysMergedFlow is the same merged store the dashboard reads.
        notifyJob?.cancel()
        notifyJob = scope.launch {
            combine(
                ble.state,
                // Defence-in-depth: a Room/disk error in this flow would otherwise propagate uncaught
                // out of scope.launch and kill the process — the FGS exists to protect the connection,
                // not to take it down. (Audited during #82, which proved unrelated/unreproducible —
                // this guard is belt-and-braces, not a diagnosed fix.) After catch{emit} the inner
                // flow completes; combine keeps running on ble.state with days frozen.
                // #797: the bounded merge (recentDaysMergedFlow) is enough here, the notification only reads
                // today's row; this stops a years-deep import re-merging the whole history on every change.
                repo.recentDaysMergedFlow("my-whoop").catch { emit(emptyList()) },
            ) { state, days ->
                // #911: resolve the day the way the dashboard does, via the LOGICAL local day (rolls at
                // 04:00, with the #304 pre-04:00 carve-out), NOT a naive LocalDate.now() that rolls at
                // midnight and starts looking up a brand-new, not-yet-scored calendar day. Two DISTINCT
                // rows come out, so the two surfaces keep their own honest contracts:
                val logicalKey = com.noop.ui.logicalDayKeyNow()
                val localKey = java.time.LocalDate.now().toString()
                //  - todayRow: the naive/unscored today row. The ongoing notification's Recovery line must
                //    stay on THIS (honest-null until tonight is scored), never on a carried prior-day
                //    figure, or the lock-screen would silently show yesterday's Recovery% as if it were
                //    live, with no provenance caption.
                //  - anchorRow: today's row when scored, else the freshest STRICTLY-PRIOR scored day carried
                //    over (via the SHARED `widgetAnchorRow`, mirroring TodayScreen + the #547 future-day
                //    guard). ONLY the widget uses this, so the 2x2 widget shows the same day as Today rather
                //    than blanking in the small hours before tonight is scored. This keeps the service
                //    symmetric with AppViewModel, where only the widget push reads the anchor.
                val todayRow = com.noop.ui.resolveTodayRow(days, logicalKey, localKey)
                val anchorRow = com.noop.ui.widgetAnchorRow(days, logicalKey, localKey)
                NotifyTick(
                    state = state,
                    todayRow = todayRow,
                    anchorRow = anchorRow,
                    // Illness watch in the background (gated on the opt-out pref): the FGS is the
                    // only long-lived collector, so this is what makes the early-warning reach a
                    // user who hasn't opened the app today.
                    illness = if (NoopPrefs.illnessWatch(this@WhoopConnectionService)) IllnessWatch.evaluate(days) else null,
                )
            }.catch { /* belt-and-braces: a frozen notification beats a dead process */ }
                // conflate + collect, NOT collectLatest (#82): the widget push suspends in Glance
                // machinery longer than the live-HR emission interval, so collectLatest cancelled
                // every push mid-flight and the widget starved on stale data the moment HR started
                // streaming. Conflation still processes only the latest value — just without the axe.
                .conflate()
                .collect { (state, todayRow, anchorRow, illness) ->
                // Honest-null: the notification's Recovery line reads the NAIVE today row, never the
                // carried anchor, so it stays blank until tonight's recovery actually lands (#911).
                postNotification(state, todayRow?.recovery)
                // Banner transition (clear → raised) → real system notification; the notifier's
                // persisted day gate dedupes against the app-open (AppViewModel) call site.
                if (lastIllnessAlert == null && illness != null) {
                    IllnessAlertNotifier.onEvaluated(this@WhoopConnectionService, illness)
                }
                lastIllnessAlert = illness
                // Battery alerts — low (≤15%) and charge-complete (100%). The once-per-crossing
                // dedupe is persisted in NoopPrefs (BatteryAlertPolicy), so no in-memory pct tracking.
                BatteryAlertNotifier.onBatteryUpdate(
                    this@WhoopConnectionService,
                    currPct = state.batteryPct?.roundToInt(),
                    charging = state.charging,
                )
                // Feed the home-screen widget from the same stream — this service is its heartbeat
                // while the app UI is closed. Throttled + no-op without a placed widget (the store
                // checks both); runCatching so a Glance hiccup never tears down the connection.
                runCatching {
                    WidgetSnapshotStore.push(
                        this@WhoopConnectionService,
                        WidgetSnapshot(
                            recoveryPct = anchorRow?.recovery?.roundToInt(),
                            // Rest = the sleep_performance composite from the anchor row's banked stage
                            // figures (pure, honest-null until last night is scored); Effort = the 0-100
                            // strain. Widget-only carry, so it shows the same day as Today. (#516/#911)
                            restPct = anchorRow?.let { RestScorer.restFromDaily(it)?.roundToInt() },
                            effortPct = anchorRow?.strain?.roundToInt(),
                            heartRate = state.heartRate,
                            batteryPct = state.batteryPct?.roundToInt(),
                            connected = state.connected,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }

        // Drive GPS route tracking from here so it OUTLIVES the UI (#215). While a GPS workout is
        // active we collect the platform location stream into the process-level [GpsSession]; the
        // ViewModel only observes that shared route. Gated on the active flag so the location radio is
        // off (and the FGS's location type unused) outside a GPS workout. Re-`start`s land here, so we
        // cancel + relaunch the gate, never stack collectors.
        gpsGateJob?.cancel()
        gpsGateJob = scope.launch {
            GpsSession.state
                .map { it.active }
                .distinctUntilChanged()
                .collect { active ->
                    gpsJob?.cancel()
                    gpsJob = null
                    if (active) {
                        // Re-post with the location service type added so background location is
                        // permitted while tracking; on Android 14+ a service that reads location in the
                        // background must declare the location FGS type. Reverted to connectedDevice-only
                        // when the workout ends (active=false re-posts the base type).
                        startForegroundCompat(buildNotification(ble.state.value, null), tracking = true)
                        // Workouts & GPS test mode (Test Centre): wire the GpsSession fix-progress sink to the
                        // .workouts-tagged strap log ONLY when the WORKOUTS mode is on (one SharedPreferences
                        // bool read here). When off, the sink stays null and the route fold is byte-identical.
                        GpsSession.workoutsLog =
                            if (com.noop.testcentre.TestCentre.from(applicationContext)
                                    .active(com.noop.testcentre.TestDomain.WORKOUTS)
                            ) {
                                { line -> ble.externalLog(line, com.noop.testcentre.TestDomain.WORKOUTS) }
                            } else {
                                null
                            }
                        gpsJob = launch {
                            // LocationTracker fails SAFE (no permission / no provider just ends the
                            // stream); runCatching guards an OEM throw so it can't tear down the FGS.
                            runCatching {
                                locationTracker.stream().collect { pt -> GpsSession.append(pt) }
                            }
                        }
                    } else {
                        GpsSession.workoutsLog = null   // route finished: drop the test-mode sink
                        startForegroundCompat(buildNotification(ble.state.value, null), tracking = false)
                    }
                }
        }

        // Smart alarm light-sleep watcher (#207). While the alarm is enabled and we're inside the wake
        // window, feed each live HR reading to the pure detector; on a lighter-phase reading, advance
        // the GUARANTEED alarm earlier (the scheduler clamps to the window and can never move it later
        // or cancel it — the hard deadline set via AlarmManager is independent of this collector). The
        // FGS is the only long-lived BLE collector, so this is what lets the smart move happen with the
        // app closed. If the service isn't running (user opted out of background) the hard deadline
        // still fires — that's the point of the fallback.
        alarmJob?.cancel()
        alarmJob = scope.launch {
            val store = SmartAlarmStore.from(this@WhoopConnectionService)
            ble.state
                .map { it.heartRate ?: 0 }
                .conflate()
                .collect { hr ->
                    if (!store.enabled || store.scheduledDeadlineMs <= 0L) {
                        inAlarmWindow = false
                        return@collect
                    }
                    val now = System.currentTimeMillis()
                    val inWindow = now in store.scheduledWindowStartMs until store.scheduledDeadlineMs
                    if (inWindow && !inAlarmWindow) sleepWatcher.reset()   // fresh night
                    inAlarmWindow = inWindow
                    if (!inWindow) return@collect
                    if (sleepWatcher.shouldWake(hr)) {
                        SmartAlarmScheduler.advanceTo(this@WhoopConnectionService, store, now)
                    }
                }
        }

        // START_STICKY lets Android recreate this foreground service after reclaiming its process.
        // The null-Intent path restores only when background tracking is enabled and the user has not
        // explicitly disconnected. Explicit stop actions stay non-sticky.
        return START_STICKY
    }

    /** Promote to the foreground. Returns false (rather than throwing) if the platform refuses. When
     *  [tracking] a GPS workout we add the location FGS type — Android 14+ requires it for a service
     *  that reads location in the background (the manifest declares `connectedDevice|location`). */
    private fun startForegroundCompat(notification: Notification, tracking: Boolean = false): Boolean = runCatching {
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val locationType = if (tracking) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or locationType
            } else {
                0
            }
        ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
    }.isSuccess

    /** Signature of the fields the notification actually renders (#216). The live HR stream emits ~1 Hz
     *  but the notification no longer shows BPM, so we only re-post when one of THESE changes — turning
     *  a per-beat wakeup into a handful of updates a day. */
    private var lastNotificationKey: String? = null

    private fun postNotification(state: LiveState, recoveryPct: Double? = null) {
        val key = listOf(
            state.connected,
            state.backfilling,
            recoveryPct?.roundToInt(),
            state.batteryPct?.roundToInt(),
        ).joinToString("|")
        if (key == lastNotificationKey) return
        lastNotificationKey = key
        // Defensive: a notify() throw (OEM quirk, revoked POST_NOTIFICATIONS on some ROMs) must not
        // crash the collector and tear down the connection we exist to keep alive.
        runCatching {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.notify(NOTIF_ID, buildNotification(state, recoveryPct))
        }
    }

    private fun buildNotification(state: LiveState, recoveryPct: Double?): Notification {
        // #216: deliberately NO live BPM in the title. A per-beat-changing notification forces the
        // foreground service to re-post (and wake the device) ~once a second all day, which is a real
        // battery cost for a number nobody reads off the lock screen. The title now reflects only the
        // connection / sync state, which changes rarely — see postNotification's dedup.
        val title = when {
            !state.connected   -> "Reconnecting to your WHOOP…"
            state.backfilling  -> "Syncing strap history…"
            else               -> "Connected to your WHOOP"
        }
        val detail = buildList {
            add(if (state.connected) "Streaming in the background" else "Keeping the link open")
            recoveryPct?.let { add("Recovery ${it.roundToInt()}%") }
            state.batteryPct?.let { add("Strap ${it.roundToInt()}%") }
        }.joinToString("  ·  ")

        val openApp = PendingIntent.getActivity(
            this,
            0,
            appLaunchIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopAction = PendingIntent.getService(
            this,
            1,
            Intent(this, WhoopConnectionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(openApp)
            .addAction(0, "Disconnect", stopAction)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        // Defensive: channel creation can throw on some OEM ROMs / under memory pressure; never let
        // that crash onStartCommand (it would take the FGS — and the connection — down with it).
        runCatching {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Strap connection",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown while NOOP keeps your WHOOP connected in the background."
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (bluetoothReceiverRegistered) {
            // unregisterReceiver throws if it was never registered; the flag guards that, and runCatching
            // covers the rare case the OS already reclaimed it.
            runCatching { unregisterReceiver(bluetoothStateReceiver) }
            bluetoothReceiverRegistered = false
        }
        scope.cancel()
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var activeService: WhoopConnectionService? = null
        private const val CHANNEL_ID = "noop_strap_connection"
        private const val NOTIF_ID = 4201
        const val ACTION_STOP = "com.noop.ble.action.STOP_CONNECTION"
        const val ACTION_RESTORE = "com.noop.ble.action.RESTORE_CONNECTION"

        /**
         * Promote the process to the foreground so the strap stays connected. Safe to call when
         * already running. MUST be called from a foreground context (we call it from connect / the
         * Settings toggle) to satisfy Android 12+'s background-start rule. Defensive: any failure is
         * swallowed so it can never break the core connect flow.
         */
        fun start(context: Context) {
            if (WhoopDatabase.isMaintenanceActive()) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, WhoopConnectionService::class.java),
                )
            }
        }

        /** Resume a previously enabled connection after BOOT_COMPLETED. */
        fun restoreAfterBoot(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, WhoopConnectionService::class.java).setAction(ACTION_RESTORE),
                )
            }.onFailure {
                android.util.Log.e("NOOP", "Android refused to restore the strap service after boot", it)
            }
        }

        /** Reconnect the previously enabled strap after a failed database-maintenance attempt. */
        fun resumeAfterDatabaseMaintenance(context: Context) {
            if (WhoopDatabase.isMaintenanceActive()) return
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, WhoopConnectionService::class.java).setAction(ACTION_RESTORE),
                )
            }
        }

        /** Drop the foreground promotion. The connection itself is torn down by the caller. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, WhoopConnectionService::class.java)) }
        }

        /** Stop BLE ingestion and wait for its disconnect before a whole-file database replacement. */
        fun pauseForDatabaseMaintenance(timeoutSeconds: Long = 12): Boolean? {
            val service = activeService ?: return null
            val result = CompletableFuture<Boolean>()
            Handler(Looper.getMainLooper()).post {
                if (activeService !== service) {
                    result.complete(false)
                    return@post
                }
                service.ble.disconnect()
                service.scope.launch {
                    val disconnected = withTimeoutOrNull(TimeUnit.SECONDS.toMillis(timeoutSeconds)) {
                        service.ble.state.first { !it.connected && !it.scanning }
                    } != null
                    if (disconnected) service.stopSelf()
                    result.complete(disconnected)
                }
            }
            return runCatching { result.get(timeoutSeconds + 2, TimeUnit.SECONDS) }.getOrDefault(false)
        }
    }
}
