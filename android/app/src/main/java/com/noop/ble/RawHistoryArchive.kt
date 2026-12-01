package com.noop.ble

import android.content.Context
import com.noop.data.WhoopRepository
import com.noop.protocol.DeviceFamily
import com.noop.protocol.extractHistoricalStreams
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.sync.Mutex

/**
 * Append-only on-device archive of HISTORICAL_DATA record frames that FAILED to decode (#77 / #91).
 *
 * WHY this exists: the strap FREES history once the phone acks its trim cursor. If a chunk's records
 * can't be decoded (CRC failure, or an unmapped firmware layout the v24 plausibility gate rejects),
 * acking anyway permanently destroys the user's ONLY copy of those records while the UI says "History
 * synced". So the Backfiller archives the raw bytes HERE — durably — BEFORE acking. The archive then
 * lets a later release that maps the layout recover the data, and is itself the corpus that mapping
 * needs. Frames carry sensor payloads, not identifiers (no serials/MACs).
 *
 * Format: one JSON object per line (JSONL) in the app-private filesDir, file [REJECTED_ARCHIVE_FILE]:
 *   {"capturedAtMs":<Long>,"trim":<Long>,"family":"whoop4"|"whoop5","deviceId":"<id>","frameHex":"<hex>"}
 * Each [append] flushes + fsyncs before returning, so a row is durable before the caller acks.
 *
 * Size cap ([maxBytes], ~5 MB): if appending would push the file past the cap, [append] EVICTS oldest
 * surplus lines to make room rather than refusing the write — but only down to a per-version retention
 * floor ([PER_VERSION_FLOOR]), so a brand-new layout version is never binned merely because common
 * versions filled the file. Only when the incoming frames alone can't fit even an empty archive does
 * [append] skip them ([AppendResult.written] = false); the caller records those as unarchived so the
 * sync status never falsely claims they were preserved. (#344)
 *
 * A genuine WRITE FAILURE (I/O error) instead throws — the caller treats that as "do NOT ack", so the
 * strap keeps the records and re-sends them on the next offload. No data is lost either way.
 */
class RawHistoryArchive(
    private val context: Context,
    private val maxBytes: Long = REJECTED_ARCHIVE_MAX_BYTES,
    // Overridable so tests can drive eviction with a small archive instead of 5 MB of frames. (#344)
    private val perVersionFloor: Int = PER_VERSION_FLOOR,
) {
    data class ArchivedFrame(
        val frame: ByteArray,
        val family: DeviceFamily,
        /** Null only for historical archive lines written before device provenance was recorded. */
        val deviceId: String?,
        /** Null means the legacy line has no acquisition lineage and must fail closed on replay. */
        val origin: String? = null,
    )

    data class ReplayBatch(
        val deviceId: String,
        val family: DeviceFamily,
        val frames: List<ByteArray>,
        val origin: String?,
    )

    /**
     * Outcome of an [append]. [ok] is true whenever the offload may proceed to ack; [written] is true
     * only when the bytes were actually persisted. (ok=true, written=false) is the archive-full case:
     * the offload continues but the frames were NOT preserved — surface that honestly.
     */
    data class AppendResult(val ok: Boolean, val written: Boolean)

    private val file: File get() = File(context.filesDir, REJECTED_ARCHIVE_FILE)

    /**
     * Durably append the given undecodable record [frames] (one JSONL line each). [trim] is the
     * HISTORY_END trim cursor the frames belong to; [family] tags the firmware generation so one
     * mapping toolchain can read both WHOOP 4 and 5/MG archives.
     *
     * Returns [AppendResult] (ok=true) on success, distinguishing actually-written from
     * archive-full-skipped. Throws [java.io.IOException] (and propagates other write errors) ONLY when
     * the bytes could not be made durable — the caller must then NOT ack so the strap re-sends.
     */
    fun append(
        frames: List<ByteArray>, trim: Long, family: DeviceFamily, deviceId: String,
        origin: String = com.noop.data.DataOrigin.UNKNOWN,
    ): AppendResult = synchronized(ARCHIVE_FILE_LOCK) { appendLocked(frames, trim, family, deviceId, origin) }

    /** Backfill-only append: refuse a stale callback after the app has switched its active device. */
    fun appendForCurrentDevice(
        frames: List<ByteArray>,
        trim: Long,
        family: DeviceFamily,
        deviceId: String,
        origin: String = com.noop.data.DataOrigin.UNKNOWN,
        currentDeviceId: () -> String,
    ): AppendResult = synchronized(ARCHIVE_FILE_LOCK) {
        if (!canAppendForDevice(deviceId, currentDeviceId(), REMOVED_DEVICE_IDS)) {
            AppendResult(ok = false, written = false)
        } else {
            appendLocked(frames, trim, family, deviceId, origin)
        }
    }

    private fun appendLocked(
        frames: List<ByteArray>,
        trim: Long,
        family: DeviceFamily,
        deviceId: String,
        origin: String,
    ): AppendResult {
        if (frames.isEmpty()) return AppendResult(ok = true, written = false)

        val f = file
        val familyTag = familyTag(family)
        val now = System.currentTimeMillis()

        // Build the new JSONL lines (each newline-terminated). The version that drives floor-aware
        // retention (#344) is re-derived per line from the stored frame inside [evictLines].
        val newLines = frames.map { frame -> encodeLine(now, trim, familyTag, deviceId, origin, frame) + "\n" }
        val incomingBytes = newLines.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() }

        // Fast path: it all fits — plain append, fsync BEFORE returning (the point of the archive).
        if (f.length() + incomingBytes <= maxBytes) {
            FileOutputStream(f, true).use { out ->
                out.write(newLines.joinToString("").toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            return AppendResult(ok = true, written = true)
        }

        // The incoming batch alone can't fit even an empty archive: nothing we can evict makes room,
        // so skip it (the offload may still ack — there is ample sample material by now). Preserves
        // the prior cap contract for this degenerate case.
        if (incomingBytes > maxBytes) return AppendResult(ok = true, written = false)

        // Over cap: rewrite with floor-aware eviction. Read existing lines (oldest first), append the
        // new lines (which sort newest), drop oldest surplus until we fit — never dropping a line within
        // the newest [PER_VERSION_FLOOR] of its version. Atomic rewrite (temp file + rename) so the
        // archive is durable BEFORE the ack. [evictLines] is the pure, unit-tested core.
        val existing = if (f.exists()) f.readLines().filter { it.isNotEmpty() }.map { "$it\n" } else emptyList()
        val kept = evictLines(existing + newLines, maxBytes, perVersionFloor)
        val tmp = File(context.filesDir, "$REJECTED_ARCHIVE_FILE.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(kept.joinToString("").toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(f)) {
            tmp.delete()
            throw java.io.IOException("reject-archive atomic rewrite failed (rename)")
        }
        return AppendResult(ok = true, written = true)
    }

    private fun encodeLine(
        capturedAtMs: Long,
        trim: Long,
        familyTag: String,
        deviceId: String,
        origin: String,
        frame: ByteArray,
    ): String =
        buildString {
            append("{\"capturedAtMs\":").append(capturedAtMs)
            append(",\"trim\":").append(trim)
            append(",\"family\":\"").append(familyTag).append('"')
            append(",\"deviceId\":\"").append(escapeJsonString(deviceId)).append('"')
            append(",\"origin\":\"").append(escapeJsonString(origin)).append('"')
            append(",\"frameHex\":\"").append(frame.toHex()).append("\"}")
        }

    private fun escapeJsonString(value: String): String = buildString {
        for (char in value) {
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (char < ' ') append("\\u%04x".format(char.code)) else append(char)
            }
        }
    }

    private fun familyTag(family: DeviceFamily): String =
        if (family == DeviceFamily.WHOOP5) "whoop5" else "whoop4"

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /**
     * Every archived frame with its strap family, oldest first — the read-back of the JSONL that
     * [append] writes. Malformed lines are skipped; an absent/empty file yields []. Mirrors the macOS
     * RawHistoryArchive.readAll (#151).
     */
    fun readAll(): List<ArchivedFrame> = synchronized(ARCHIVE_FILE_LOCK) {
        val f = file
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { parseArchiveLine(it) }
    }

    /**
     * Re-decode every archived frame through the CURRENT decoder and insert whatever now decodes. The
     * strap freed these records when they were acked, so this archive is the ONLY way banked history
     * backfills after a newly-landed layout (e.g. WHOOP 4.0 v25). Idempotent: offloaded rows dedupe by
     * (deviceId, ts), so a re-run can't double-insert. Runs ONCE per [appVersion] (no manual
     * decoder-version constant to forget to bump — the archive is small, so the once-per-update cost is
     * negligible), and the gate advances ONLY when every insert succeeded: a failed insert leaves the
     * gate un-advanced so these records (whose only surviving copy is this archive) retry next launch.
     * Returns the rows recovered (for logging). Port of the macOS replay + BLEManager gate (#151, #152).
     */
    suspend fun replayIfNeeded(repository: WhoopRepository, appVersion: String): Int = withReplayPaused {
        val prefs = context.getSharedPreferences(REPLAY_PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_REPLAYED_APP_VERSION, null) == appVersion) return@withReplayPaused 0
        val archived = replayBatches(readAll())
        var rows = 0
        for (batch in archived) {
            // type-47 records carry their own real-unix ts (clock offset ignored), so an identity clock
            // ref is correct here — the same fallback the Backfiller uses when clockRef is nil.
            val decoded = extractHistoricalStreams(batch.frames, 0, 0, batch.family)
            // Count rows ACTUALLY inserted, not decoded: under the per-app-version gate the archive
            // replays every release, and dedupe makes those re-runs insert 0 — counting decoded rows
            // would log a false "retro-decoded N" success on every update. (#152)
            rows += try {
                repository.insert(decoded, batch.deviceId, batch.origin ?: com.noop.data.DataOrigin.UNKNOWN).gravity
            } catch (t: Throwable) {
                // Do NOT advance the gate — retry the whole replay next launch (inserts are idempotent).
                return@withReplayPaused rows
            }
        }
        prefs.edit().putString(KEY_REPLAYED_APP_VERSION, appVersion).apply()
        rows
    }

    suspend fun <T> withReplayPaused(block: suspend () -> T): T {
        REPLAY_LOCK.lock()
        return try { block() } finally { REPLAY_LOCK.unlock() }
    }

    /** Quiesces in-flight backfill commits while a device's rows and raw archive are deleted. */
    suspend fun <T> withBackfillPaused(block: suspend () -> T): T {
        BACKFILL_LOCK.lock()
        return try { block() } finally { BACKFILL_LOCK.unlock() }
    }

    fun isDeviceRemoved(deviceId: String): Boolean = synchronized(ARCHIVE_FILE_LOCK) {
        deviceId in REMOVED_DEVICE_IDS
    }

    /** Atomically removes only lines tagged with [deviceId], preserving other and legacy lines. */
    fun remove(deviceId: String): Int = synchronized(ARCHIVE_FILE_LOCK) {
        val f = file
        if (!f.exists()) {
            tombstoneDevice(deviceId, REMOVED_DEVICE_IDS)
            return@synchronized 0
        }
        val lines = f.readLines()
        val kept = linesAfterRemoval(lines, deviceId)
        val removed = lines.size - kept.size
        if (removed == 0) {
            tombstoneDevice(deviceId, REMOVED_DEVICE_IDS)
            return@synchronized 0
        }
        val tmp = File(context.filesDir, "$REJECTED_ARCHIVE_FILE.tmp")
        FileOutputStream(tmp).use { out ->
            if (kept.isNotEmpty()) out.write((kept.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(f)) {
            tmp.delete()
            throw java.io.IOException("reject-archive device removal failed (rename)")
        }
        tombstoneDevice(deviceId, REMOVED_DEVICE_IDS)
        removed
    }

    /** A later deliberate activation starts a fresh provenance lifetime for this device. */
    fun allowDevice(deviceId: String) = synchronized(ARCHIVE_FILE_LOCK) {
        clearDeviceTombstone(deviceId, REMOVED_DEVICE_IDS)
    }

    companion object {
        /** Archive filename in the app-private filesDir. */
        const val REJECTED_ARCHIVE_FILE = "rejected_history.jsonl"

        /** ~5 MB cap; above this [append] evicts oldest surplus (floor-aware) to make room (#344). */
        const val REJECTED_ARCHIVE_MAX_BYTES = 5L * 1024 * 1024

        /**
         * Per distinct layout VERSION, keep at least this many of the newest archived lines, immune to
         * cap eviction. A never-seen version (WHOOP 4 v19, WHOOP 5 v20/v21 — `frame[5]` / `frame[9]`,
         * the hist_version byte) emits only a handful of frames, so this floor guarantees those rare
         * samples survive while the most-populous versions shed their oldest surplus. Bounded: the floor
         * holds at most floor x distinctVersions lines, a tiny set. Mirrors the macOS RawHistoryArchive
         * perVersionFloor. (#344)
         */
        const val PER_VERSION_FLOOR = 64

        /**
         * The hist_version byte distinguishing one historical layout from another: `frame[5]` on WHOOP
         * 4, `frame[9]` on WHOOP 5/MG (the puffin envelope is 4 bytes longer). Same indices the reject
         * filter uses. Frames too short to carry it fall back to a sentinel so they still form a bucket.
         */
        fun versionByte(frame: ByteArray, family: DeviceFamily): Int {
            val idx = if (family == DeviceFamily.WHOOP5) 9 else 5
            return if (frame.size > idx) frame[idx].toInt() and 0xFF else -1
        }

        /**
         * A per-version retention key. Family is part of the key so a WHOOP 4 v18 and a WHOOP 5 v18 are
         * kept as distinct buckets (their layouts differ despite the shared version number).
         */
        private data class VersionKey(val family: String, val version: Int)

        /**
         * The [VersionKey] of one archived JSONL line, re-derived from its stored frame + family; null
         * for a malformed line (which then gets NO retention floor — it is evicted before any real,
         * floor-protected line, so garbage can never occupy a slot a real rare version could use).
         */
        private fun lineVersionKey(line: String): VersionKey? {
            val parsed = parseArchiveLine(line) ?: return null
            val tag = if (parsed.family == DeviceFamily.WHOOP5) "whoop5" else "whoop4"
            return VersionKey(tag, versionByte(parsed.frame, parsed.family))
        }

        /**
         * Floor-aware cap eviction (#344), PURE so it is JVM-unit-testable without a Context. [lines] is
         * the full newline-terminated JSONL set, oldest-first (existing ++ incoming). Drops oldest
         * SURPLUS lines until the UTF-8 byte total fits [maxBytes], but NEVER a line within the newest
         * [floor] lines of its version — so a rare never-seen layout (WHOOP 4 v19, WHOOP 5 v20/v21)
         * always survives even when common versions fill the archive. Bounded: if everything left is
         * floor-protected it stops even if still over cap (the floor wins — floor x distinctVersions is
         * tiny). Mirrors the macOS RawHistoryArchive.evictLines.
         */
        fun evictLines(lines: List<String>, maxBytes: Long, floor: Int): List<String> {
            // Mark the newest [floor] indices of each version as protected (scan newest -> oldest).
            // Malformed lines (null key) are never protected — evicted before any real, floor-kept line.
            val keys = lines.map { lineVersionKey(it) }
            val protectedIdx = HashSet<Int>()
            val seen = HashMap<VersionKey, Int>()
            for (idx in lines.indices.reversed()) {
                val k = keys[idx] ?: continue
                val c = seen[k] ?: 0
                if (c < floor) { protectedIdx.add(idx); seen[k] = c + 1 }
            }
            var total = lines.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() }
            if (total <= maxBytes) return lines
            // Evict oldest unprotected lines first.
            val dropped = HashSet<Int>()
            for (idx in lines.indices) {                       // ascending = oldest first
                if (total <= maxBytes) break
                if (idx in protectedIdx) continue
                dropped.add(idx)
                total -= lines[idx].toByteArray(Charsets.UTF_8).size.toLong()
            }
            return lines.filterIndexed { idx, _ -> idx !in dropped }
        }

        /** Where the once-per-app-version replay marker lives. */
        const val REPLAY_PREFS = "noop_reject_replay"
        const val KEY_REPLAYED_APP_VERSION = "replayed_app_version"

        internal val ARCHIVE_FILE_LOCK = Any()
        private val REMOVED_DEVICE_IDS = HashSet<String>()
        private val REPLAY_LOCK = Mutex()
        private val BACKFILL_LOCK = Mutex()

        fun canAppendForDevice(deviceId: String, currentDeviceId: String, removedDeviceIds: Set<String>): Boolean =
            deviceId == currentDeviceId && deviceId !in removedDeviceIds

        fun tombstoneDevice(deviceId: String, removedDeviceIds: MutableSet<String>) {
            removedDeviceIds.add(deviceId)
        }

        fun clearDeviceTombstone(deviceId: String, removedDeviceIds: MutableSet<String>) {
            removedDeviceIds.remove(deviceId)
        }

        /** Legacy rows have no deviceId and are deliberately excluded from replay. */
        fun replayBatches(lines: List<ArchivedFrame>): List<ReplayBatch> =
            lines.filter { it.deviceId != null }
                .groupBy { Triple(it.deviceId!!, it.family, it.origin) }
                .map { (key, frames) -> ReplayBatch(key.first, key.second, frames.map { it.frame }, key.third) }

        /** Keep other-device, malformed, and legacy lines when removing one known owner. */
        fun linesAfterRemoval(lines: List<String>, deviceId: String): List<String> =
            lines.filter { parseArchiveLine(it)?.deviceId != deviceId }

        /**
         * Parse one archive JSONL line; null if malformed. A missing `deviceId` is a valid legacy row,
         * but [replayBatches] deliberately never assigns it to a device. Pure (no I/O) and unit-testable.
         */
        fun parseArchiveLine(line: String): ArchivedFrame? {
            val fam = jsonString(line, "family") ?: return null
            val hex = jsonString(line, "frameHex") ?: return null
            val deviceId = jsonString(line, "deviceId")
            val origin = jsonString(line, "origin")
            val family = if (fam == "whoop5") DeviceFamily.WHOOP5 else DeviceFamily.WHOOP4
            if (hex.length % 2 != 0) return null
            val bytes = try {
                ByteArray(hex.length / 2) {
                    ((hex[it * 2].digitToInt(16) shl 4) or hex[it * 2 + 1].digitToInt(16)).toByte()
                }
            } catch (e: IllegalArgumentException) { return null }
            return ArchivedFrame(bytes, family, deviceId, origin)
        }

        private fun jsonString(line: String, key: String): String? {
            val marker = "\"$key\":\""
            val markerIndex = line.indexOf(marker); if (markerIndex < 0) return null
            val start = markerIndex + marker.length
            val result = StringBuilder()
            var i = start
            while (i < line.length) {
                val char = line[i++]
                if (char == '"') return result.toString()
                if (char != '\\') { result.append(char); continue }
                if (i >= line.length) return null
                when (val escaped = line[i++]) {
                    '"', '\\', '/' -> result.append(escaped)
                    'b' -> result.append('\b')
                    'f' -> result.append('\u000C')
                    'n' -> result.append('\n')
                    'r' -> result.append('\r')
                    't' -> result.append('\t')
                    'u' -> {
                        if (i + 4 > line.length) return null
                        val code = line.substring(i, i + 4).toIntOrNull(16) ?: return null
                        result.append(code.toChar()); i += 4
                    }
                    else -> return null
                }
            }
            return null
        }
    }
}
