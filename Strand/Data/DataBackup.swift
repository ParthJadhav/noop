import Foundation
import Darwin
#if canImport(AppKit)
import AppKit
#elseif canImport(UIKit)
import UIKit
#endif
import SQLite3
import UniformTypeIdentifiers
import WhoopStore
import ZIPFoundation

/// Full-database EXPORT / IMPORT for device migration.
///
/// NOOP keeps everything in one SQLite file (`<AppSupport>/OpenWhoop/whoop.sqlite`, plus the
/// `-wal`/`-shm` WAL sidecars while the store is open). Export checkpoints the WAL (so the
/// single file is whole), then wraps the SQLite in a ZIP written as `.noopbak`, alongside a
/// small `settings.json` entry (#1000) carrying the whitelisted profile/display settings (see
/// `BackupSettings`) so a restore also brings back weight/height/units, not just the rows.
/// ZIP deflate typically cuts a 100 MB+ SQLite backup to 10–20 MB. The format is a standard
/// ZIP — users can rename `.noopbak` → `.zip` and extract the SQLite manually on any OS.
///
/// Import detects the format by magic bytes: ZIP (`PK\x03\x04`) or legacy plain SQLite. ZIP
/// backups are extracted to a temp dir, validated, then staged for activation before the next store open.
/// Old `.sqlite` / `.noopdb` backups keep working.
///
/// Sandbox-safe: relies on the `com.apple.security.files.user-selected.read-write` entitlement and
/// security-scoped access on the panel-returned URLs. Every path is best-effort — failures surface
/// as a `.failure` result and never crash.
enum DataBackup {

    // MARK: - Result

    enum BackupResult {
        /// Export wrote the backup to `url`.
        case exported(URL)
        /// Import was validated and staged; app startup activates it before opening SQLite.
        /// `sidecar` names the consistent pre-restore database snapshot when one existed.
        case imported(sidecar: URL)
        /// The user dismissed the save/open panel — nothing happened, show nothing loud.
        case cancelled
        /// Something went wrong; `message` is user-facing.
        case failure(String)
    }

    // MARK: - Export

    /// Checkpoint the store and write the live database as a compressed `.noopbak` (single-entry
    /// ZIP) to a user-chosen file.
    ///
    /// - Parameter checkpoint: best-effort WAL maintenance before the online-backup snapshot. Pass
    ///   `repo.checkpointForBackup`; a busy checkpoint does not invalidate the consistent SQLite
    ///   snapshot that follows.
    @MainActor
    static func runExport(checkpoint: @escaping () async -> Bool) async -> BackupResult {
        let dbPath: String
        do { dbPath = try StorePaths.defaultDatabasePath() }
        catch { return .failure(String(localized: "Couldn't locate the NOOP database. \(error.localizedDescription)")) }

        let dbURL = URL(fileURLWithPath: dbPath)
        guard FileManager.default.fileExists(atPath: dbPath) else {
            return .failure(String(localized: "There's no NOOP data to export yet. Import or record some first."))
        }

        // Try to fold the WAL into the main file, but do not rely on checkpoint success for
        // correctness. A reader can pin a WAL snapshot. The online-backup API below makes a
        // consistent standalone snapshot that includes committed WAL pages in either case.
        _ = await checkpoint()

        #if os(macOS)
        let panel = NSSavePanel()
        panel.title = String(localized: "Export NOOP backup")
        panel.prompt = String(localized: "Export")
        panel.canCreateDirectories = true
        panel.nameFieldStringValue = defaultBackupName()
        panel.allowedContentTypes = backupContentTypes()
        panel.isExtensionHidden = false

        guard panel.runModal() == .OK, let dest = panel.url else { return .cancelled }

        let scoped = dest.startAccessingSecurityScopedResource()
        defer { if scoped { dest.stopAccessingSecurityScopedResource() } }

        let fm = FileManager.default
        do {
            // NSSavePanel already handled the "replace existing?" confirmation; clear the target.
            if fm.fileExists(atPath: dest.path) { try fm.removeItem(at: dest) }
            // Reading the whole SQLite and DEFLATE-compressing it is multi-second on a big library
            // (and #1014 added a quick_check read of the whole file first); run it off the main
            // actor so the UI never beach-balls. Only file paths cross the hop.
            try await Task.detached(priority: .utility) {
                try writeVerifiedBackupZip(dbURL: dbURL, to: dest, settingsJSON: currentSettingsJSON())
            }.value
            return .exported(dest)
        } catch {
            return .failure(String(localized: "Export failed: \(error.localizedDescription)"))
        }
        #else
        let fm = FileManager.default

        // Stage the compressed backup in temp, then hand it to the share sheet.
        let staged = fm.temporaryDirectory.appendingPathComponent(defaultBackupName())
        do {
            if fm.fileExists(atPath: staged.path) { try fm.removeItem(at: staged) }
            // Off the main actor: same reason as the macOS branch (heavy read + DEFLATE). Only paths hop.
            try await Task.detached(priority: .utility) {
                try writeVerifiedBackupZip(dbURL: dbURL, to: staged, settingsJSON: currentSettingsJSON())
            }.value
        } catch {
            return .failure(String(localized: "Export failed: \(error.localizedDescription)"))
        }
        guard let dest = await DocumentPicker.export(staged) else { return .cancelled }
        return .exported(dest)
        #endif
    }

    /// #1014 defence-in-depth (export side): the export's failure when the LIVE database itself is
    /// damaged. Thrown by `writeVerifiedBackupZip`; `LocalizedError` so the existing
    /// "Export failed: \(error.localizedDescription)" surfaces the specific, honest message.
    private struct ExportIntegrityFailure: LocalizedError {
        let complaint: String
        var errorDescription: String? {
            String(localized: "the NOOP database failed its integrity check (SQLite reports: \(complaint)). A backup of it would not restore. Export the WHOOP-format CSV (Settings → Export data) to save what's still readable.")
        }
    }

    /// The production export path: take a SQLite online-backup snapshot, verify it, then archive it.
    /// This includes committed WAL pages and stays consistent if the live database is written or
    /// checkpointed while ZIPFoundation reads the snapshot. Archiving an already-corrupt database
    /// writes a `.noopbak` that only fails the import-side integrity gate months later, when the
    /// original data may be long gone; fail loudly now instead.
    /// `writeBackupForTesting` deliberately bypasses this so tests can build damaged containers.
    private static func writeVerifiedBackupZip(dbURL: URL, to dest: URL, settingsJSON: Data?) throws {
        let snapshotURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("noop-export-\(UUID().uuidString).sqlite")
        defer { try? FileManager.default.removeItem(at: snapshotURL) }
        try writeSQLiteSnapshot(source: dbURL, destination: snapshotURL)

        if let complaint = DatabaseIntegrity.quickCheckFailure(atPath: snapshotURL.path) {
            throw ExportIntegrityFailure(complaint: complaint)
        }
        try writeBackupZip(dbURL: snapshotURL, to: dest, settingsJSON: settingsJSON)
    }

    /// Use SQLite's online backup API instead of copying a live WAL-mode main file. SQLite defines
    /// the completed destination as a point-in-time snapshot, even while other connections remain
    /// active. Busy/locked retries are bounded; a persistent failure aborts the export honestly.
    private static func writeSQLiteSnapshot(source: URL, destination: URL) throws {
        var sourceDB: OpaquePointer?
        let sourceFlags = SQLITE_OPEN_READONLY | SQLITE_OPEN_FULLMUTEX
        let sourceResult = sqlite3_open_v2(source.path, &sourceDB, sourceFlags, nil)
        guard sourceResult == SQLITE_OK, let sourceDB else {
            let message = sourceDB.map { String(cString: sqlite3_errmsg($0)) } ?? "SQLite could not open the source database."
            sqlite3_close(sourceDB)
            throw NSError(domain: "NOOPBackup", code: Int(sourceResult),
                          userInfo: [NSLocalizedDescriptionKey: message])
        }
        defer { sqlite3_close(sourceDB) }

        var destinationDB: OpaquePointer?
        let destinationFlags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX
        let destinationResult = sqlite3_open_v2(destination.path, &destinationDB, destinationFlags, nil)
        guard destinationResult == SQLITE_OK, let destinationDB else {
            let message = destinationDB.map { String(cString: sqlite3_errmsg($0)) } ?? "SQLite could not create the snapshot."
            sqlite3_close(destinationDB)
            throw NSError(domain: "NOOPBackup", code: Int(destinationResult),
                          userInfo: [NSLocalizedDescriptionKey: message])
        }
        defer { sqlite3_close(destinationDB) }

        sqlite3_busy_timeout(sourceDB, 5_000)
        sqlite3_busy_timeout(destinationDB, 5_000)
        guard let backup = sqlite3_backup_init(destinationDB, "main", sourceDB, "main") else {
            let message = String(cString: sqlite3_errmsg(destinationDB))
            throw NSError(domain: "NOOPBackup", code: Int(sqlite3_errcode(destinationDB)),
                          userInfo: [NSLocalizedDescriptionKey: message])
        }

        let retryDeadline = Date().addingTimeInterval(10)
        var result: Int32 = SQLITE_OK
        while true {
            result = sqlite3_backup_step(backup, 256)
            if result == SQLITE_DONE { break }
            if result == SQLITE_OK { continue }
            if (result == SQLITE_BUSY || result == SQLITE_LOCKED), Date() < retryDeadline {
                sqlite3_sleep(25)
                continue
            }
            let message = String(cString: sqlite3_errmsg(destinationDB))
            _ = sqlite3_backup_finish(backup)
            throw NSError(domain: "NOOPBackup", code: Int(result),
                          userInfo: [NSLocalizedDescriptionKey: message])
        }

        let finishResult = sqlite3_backup_finish(backup)
        guard finishResult == SQLITE_OK else {
            let message = String(cString: sqlite3_errmsg(destinationDB))
            throw NSError(domain: "NOOPBackup", code: Int(finishResult),
                          userInfo: [NSLocalizedDescriptionKey: message])
        }
    }

    /// Test seam for proving that the online snapshot includes committed WAL pages.
    static func writeSQLiteSnapshotForTesting(source: URL, destination: URL) throws {
        try writeSQLiteSnapshot(source: source, destination: destination)
    }

    /// Write the live SQLite at `dbURL` into a fresh deflate ZIP at `dest`: the DB under the canonical
    /// entry name `noop-backup.sqlite`, plus (#1000) an optional second entry `settings.json` carrying
    /// the whitelisted profile/display settings, so a restore brings back weight/height/units and not
    /// just the rows. Entry names, entry ORDER (DB first — older importers stop at the first `.sqlite`
    /// entry) and deflate compression match the Android exporter byte-for-byte at the container level,
    /// so a `.noopbak` produced on either platform imports on the other. `settingsJSON == nil` writes
    /// the legacy single-entry ZIP. Mirrors the `Archive` idiom in `WhoopCsvExporter`.
    private static func writeBackupZip(dbURL: URL, to dest: URL, settingsJSON: Data?) throws {
        let archive = try Archive(url: dest, accessMode: .create)
        try archive.addEntry(with: backupEntryName, fileURL: dbURL, compressionMethod: .deflate)
        guard let settingsJSON else { return }
        // Stage the JSON through a temp file so the settings entry uses the exact same file-URL
        // addEntry idiom as the DB entry (one container code path, no provider-API variant to drift).
        let fm = FileManager.default
        let tmpJSON = fm.temporaryDirectory
            .appendingPathComponent("noop-settings-\(UUID().uuidString).json")
        try settingsJSON.write(to: tmpJSON)
        defer { try? fm.removeItem(at: tmpJSON) }
        try archive.addEntry(with: BackupSettings.entryName, fileURL: tmpJSON, compressionMethod: .deflate)
    }

    /// This device's whitelisted profile/display settings (see `BackupSettings.whitelist`) as the
    /// `settings.json` payload, or nil when nothing whitelisted was ever set (a fresh install then
    /// exports a legacy DB-only ZIP, which is the right degrade). UserDefaults is thread-safe, so
    /// the detached export tasks may call this off the main actor.
    private static func currentSettingsJSON() -> Data? {
        BackupSettings.encode(BackupSettings.snapshot(from: .standard))
    }

    /// (Backup & Sync) Write a `.noopbak` to a SPECIFIC `dest` URL with NO save panel: the folder /
    /// auto-backup path. Checkpoints the WAL (so the single `.sqlite` is whole) then writes the same
    /// deflate ZIP via the same `writeBackupZip` the interactive export uses, so folder / auto backups
    /// are byte-identical to a manual export. The CALLER owns any security-scoped access to `dest`
    /// (start/stop around this call). Never presents UI, so it is safe off the main actor.
    static func writeBackup(checkpoint: @escaping () async -> Bool, to dest: URL) async -> BackupResult {
        let dbPath: String
        do { dbPath = try StorePaths.defaultDatabasePath() }
        catch { return .failure(String(localized: "Couldn't locate the NOOP database. \(error.localizedDescription)")) }

        let dbURL = URL(fileURLWithPath: dbPath)
        guard FileManager.default.fileExists(atPath: dbPath) else {
            return .failure(String(localized: "There's no NOOP data to export yet."))
        }
        // Best-effort checkpoint for WAL maintenance. Correctness comes from the point-in-time
        // online-backup snapshot in writeVerifiedBackupZip, including any committed WAL frames.
        _ = await checkpoint()
        do {
            let fm = FileManager.default
            if fm.fileExists(atPath: dest.path) { try fm.removeItem(at: dest) }
            try writeVerifiedBackupZip(dbURL: dbURL, to: dest, settingsJSON: currentSettingsJSON())
            return .exported(dest)
        } catch {
            return .failure(String(localized: "Backup failed: \(error.localizedDescription)"))
        }
    }

    /// Test seam: write a `.noopbak` for an EXPLICIT source database (no checkpoint, no `StorePaths`),
    /// so a unit test can round-trip a throwaway SQLite through the exact ZIP container the app writes.
    /// `settings` (canonical `BackupSettings` keys) adds the `settings.json` entry; nil writes the
    /// legacy single-entry ZIP — tests cover both shapes. Not used by app code; production goes
    /// through `writeBackup(checkpoint:to:)`.
    static func writeBackupForTesting(databaseAt dbURL: URL, to dest: URL,
                                      settings: [String: Any]? = nil) throws {
        let fm = FileManager.default
        if fm.fileExists(atPath: dest.path) { try fm.removeItem(at: dest) }
        try writeBackupZip(dbURL: dbURL, to: dest,
                           settingsJSON: settings.flatMap { BackupSettings.encode($0) })
    }

    // MARK: - Import

    /// Pick and validate a backup, then stage it for activation at the next process launch. Never
    /// replace SQLite files while the app's GRDB pools or background BLE writer are still open.
    @MainActor
    static func runImport() async -> BackupResult {
        let dbPath: String
        do { dbPath = try StorePaths.defaultDatabasePath() }
        catch { return .failure(String(localized: "Couldn't locate the NOOP database. \(error.localizedDescription)")) }

        #if os(macOS)
        let panel = NSOpenPanel()
        panel.title = String(localized: "Import NOOP backup")
        panel.prompt = String(localized: "Import")
        panel.allowsMultipleSelection = false
        panel.canChooseDirectories = false
        panel.canChooseFiles = true
        panel.allowedContentTypes = backupContentTypes()

        guard panel.runModal() == .OK, let pickedSource = panel.url else { return .cancelled }

        let scoped = pickedSource.startAccessingSecurityScopedResource()
        defer { if scoped { pickedSource.stopAccessingSecurityScopedResource() } }
        #else
        // iOS: pick the backup through the system document picker (asCopy gives us a readable local
        // copy in our temp dir, so no security-scoped bookkeeping is needed).
        guard let pickedSource = await DocumentPicker.importFile(backupContentTypes()) else { return .cancelled }
        #endif

        // Hand the chosen file to the same hardened restore core the folder (Backup & Sync) path uses,
        // so validation and pending-restore staging live in one place.
        // Restore preparation does synchronous file work (unzip, validate, copy the backup and write a
        // pending manifest), which can run tens of seconds on a big library. Push it off the main
        // actor so the picker's UI thread stays live; the security-scoped access opened above (macOS)
        // stays valid because the surrounding function is still awaiting here. Only Sendable value
        // types (URL, String) cross the hop; the result hops back to main for handleBackup.
        return await Task.detached(priority: .utility) {
            restore(from: pickedSource, toDatabaseAt: dbPath)
        }.value
    }

    /// Restore a chosen backup file directly, with NO picker. The Backup & Sync folder flow calls this
    /// with a snapshot it already resolved from the user's backup folder (the caller owns any
    /// security-scoped access around the call). The database is staged for app-start activation.
    ///
    /// Reuses the exact same hardened path as the picker import: ZIP extraction, SQLite magic-byte
    /// validation, GRDB-origin rejection (a foreign-but-valid SQLite is refused), and deferred
    /// activation so open database pools are never invalidated in the current process.
    static func restore(from pickedSource: URL) -> BackupResult {
        let dbPath: String
        do { dbPath = try StorePaths.defaultDatabasePath() }
        catch { return .failure(String(localized: "Couldn't locate the NOOP database. \(error.localizedDescription)")) }
        return restore(from: pickedSource, toDatabaseAt: dbPath)
    }

    /// The hardened restore core. It only writes pending files and a manifest; the live database is
    /// not touched until `applyPendingRestoreIfNeeded()` runs before the app opens any store on launch.
    static func restore(from pickedSource: URL, toDatabaseAt dbPath: String) -> BackupResult {
        // If the picked file is a .noopbak ZIP, extract the SQLite entry to a temp dir first.
        // Legacy plain-SQLite files fall straight through. The extracted dir is cleaned up below.
        let fm = FileManager.default
        let source: URL
        let extractedDir: URL?

        if isZipFile(at: pickedSource) {
            let tmpExtract = fm.temporaryDirectory
                .appendingPathComponent("noop-import-\(UUID().uuidString)", isDirectory: true)
            do {
                if fm.fileExists(atPath: tmpExtract.path) { try fm.removeItem(at: tmpExtract) }
                try fm.createDirectory(at: tmpExtract, withIntermediateDirectories: true)
                try extractBackupZip(at: pickedSource, into: tmpExtract)
            } catch {
                try? fm.removeItem(at: tmpExtract)
                return .failure(String(localized: "Couldn't open the backup archive: \(error.localizedDescription)"))
            }
            guard let sqliteEntry = (try? fm.contentsOfDirectory(
                at: tmpExtract, includingPropertiesForKeys: nil))?
                .first(where: { $0.pathExtension == "sqlite" }) else {
                try? fm.removeItem(at: tmpExtract)
                return .failure(String(localized: "The backup archive doesn't contain a database file."))
            }
            source = sqliteEntry
            extractedDir = tmpExtract
        } else {
            source = pickedSource
            extractedDir = nil
        }
        defer { if let d = extractedDir { try? fm.removeItem(at: d) } }

        // Validate: must be a real SQLite database (magic header "SQLite format 3\0").
        guard isSQLiteFile(at: source) else {
            return .failure(String(localized: "That file isn't a NOOP backup. It doesn't look like a SQLite database."))
        }

        // Reject any backup that isn't a clean GRDB (this-app) backup. The magic check passes for ANY
        // SQLite file, so an Android (Room) backup — or any other SQLite file that happens to carry our
        // table names without our `grdb_migrations` bookkeeping — would otherwise replace the live DB
        // and leave the migrator re-running v1 forever (`table "device" already exists`, #222). A valid
        // NOOP-Mac/iOS backup always carries `grdb_migrations`; reject everything else that holds data.
        let backupTables = sqliteTableNames(at: source)
        let origin = backupOrigin(of: backupTables)
        let holdsData = backupTables.contains("device") || backupTables.contains("hrSample")
        if origin == .android || (origin == .unknown && holdsData) {
            return .failure(String(localized: "This isn't a NOOP backup from this app. It's missing the migration bookkeeping a NOOP backup carries (it looks like an Android backup or another app's database), and restoring it would strand your store. To move your history across platforms, export the WHOOP-format CSV on the other device (Settings → Export data) and import that here, or import your original WHOOP / Apple Health export."))
        }

        // #1014 defence-in-depth: both gates above read only the FIRST pages of the file — the
        // 16-byte magic and sqlite_master both survive a backup that was truncated mid-upload or
        // torn by a flaky drive/cloud sync, and such a file then "restores" into a store that
        // silently shows no data (the #1014 report; the #1000 settings code was exonerated, the
        // family needed armour). Run SQLite's own `PRAGMA quick_check` over the STAGED file,
        // read-only, BEFORE anything touches the live database, and refuse the swap honestly.
        // One carve-out: a legacy plain-SQLite file still travelling with its -wal/-shm siblings
        // (an uncheckpointed manual copy) skips THIS gate — a read-only probe can't recover someone
        // else's WAL (shm rebuild needs write access) and would refuse spuriously. Those rare files
        // are still verified by the post-swap check below, which runs on the landed main file
        // BEFORE the sidecars are laid down and rolls back automatically on failure.
        let legacySidecarsPresent = extractedDir == nil
            && (fm.fileExists(atPath: source.path + "-wal") || fm.fileExists(atPath: source.path + "-shm"))
        if !legacySidecarsPresent,
           let complaint = DatabaseIntegrity.quickCheckFailure(atPath: source.path) {
            return .failure(String(localized: "This backup file is damaged and can't be restored (SQLite reports: \(complaint)). Your current data was left untouched. Try an earlier backup file."))
        }

        let dbURL = URL(fileURLWithPath: dbPath)
        let directory = dbURL.deletingLastPathComponent()
        let pendingURL = directory.appendingPathComponent("whoop-pending-restore.sqlite")
        let pendingSettingsURL = directory.appendingPathComponent("whoop-pending-restore-settings.json")
        let pendingManifestURL = directory.appendingPathComponent("whoop-pending-restore.json")
        let pendingWALURL = URL(fileURLWithPath: pendingURL.path + "-wal")
        let pendingSHMURL = URL(fileURLWithPath: pendingURL.path + "-shm")
        guard !fm.fileExists(atPath: pendingManifestURL.path) else {
            return .failure(String(localized: "A backup restore is already waiting. Fully quit and reopen NOOP to finish it."))
        }

        do {
            for url in [pendingURL, pendingSettingsURL, pendingManifestURL, pendingWALURL, pendingSHMURL] {
                removeIfPresent(url)
            }
            try fm.copyItem(at: source, to: pendingURL)

            let hasLegacyWAL = extractedDir == nil && fm.fileExists(atPath: source.path + "-wal")
            if hasLegacyWAL { try fm.copyItem(atPath: source.path + "-wal", toPath: pendingWALURL.path) }

            // Recheck the staged copy before recording a pending restore. Legacy uncheckpointed
            // SQLite files are checked on startup with their staged WAL attached. The transient
            // shared-memory index is deliberately not copied; SQLite rebuilds it from the WAL.
            if !hasLegacyWAL,
               let complaint = DatabaseIntegrity.quickCheckFailure(atPath: pendingURL.path) {
                throw NSError(domain: "NOOPRestore", code: 1,
                              userInfo: [NSLocalizedDescriptionKey: "The staged database failed its integrity check: \(complaint)"])
            }

            var hasSettings = false
            if let extractedDir {
                let settingsURL = extractedDir.appendingPathComponent(BackupSettings.entryName)
                if fm.fileExists(atPath: settingsURL.path) {
                    let data = try Data(contentsOf: settingsURL)
                    try validateSettingsPayload(data)
                    try data.write(to: pendingSettingsURL, options: .atomic)
                    hasSettings = true
                }
            }

            let rollbackURL = fm.fileExists(atPath: dbURL.path)
                ? directory.appendingPathComponent(rollbackFilename())
                : nil
            let manifest = PendingRestoreManifest(
                rollbackFilename: rollbackURL?.lastPathComponent,
                hasSettings: hasSettings,
                hasLegacyWAL: hasLegacyWAL,
                activationStarted: false
            )
            let manifestData = try JSONEncoder().encode(manifest)
            try manifestData.write(to: pendingManifestURL, options: .atomic)

            #if os(iOS)
            let protection: [FileAttributeKey: Any] = [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication]
            for url in [pendingURL, pendingSettingsURL, pendingManifestURL, pendingWALURL, pendingSHMURL]
                where fm.fileExists(atPath: url.path) {
                try? fm.setAttributes(protection, ofItemAtPath: url.path)
            }
            #endif

            return .imported(sidecar: rollbackURL ?? dbURL)
        } catch {
            for url in [pendingURL, pendingSettingsURL, pendingManifestURL, pendingWALURL, pendingSHMURL] {
                removeIfPresent(url)
            }
            return .failure(String(localized: "Import could not be prepared: \(error.localizedDescription). Your current data is untouched."))
        }
    }
    /// Apply a staged restore before the app creates `AppModel`, `Repository`, or the BLE writer.
    /// The active database is checkpointed and snapshotted only after the previous process exits,
    /// so no open pool can race the file replacement and the rollback contains its committed WAL data.
    static func applyPendingRestoreIfNeeded() {
        guard let dbPath = try? StorePaths.defaultDatabasePath() else { return }
        applyPendingRestoreIfNeeded(databaseAt: dbPath)
    }

    /// Test seam for exercising the same staged activation against a throwaway database and
    /// suite-scoped settings domain. Production startup uses the no-argument entry point above.
    static func applyPendingRestoreIfNeeded(databaseAt dbPath: String,
                                            settingsDefaults: UserDefaults = .standard,
                                            beforeSwapForTesting: (() throws -> Void)? = nil) {
        let fm = FileManager.default
        let dbURL = URL(fileURLWithPath: dbPath)
        let directory = dbURL.deletingLastPathComponent()
        let pendingURL = directory.appendingPathComponent("whoop-pending-restore.sqlite")
        let pendingSettingsURL = directory.appendingPathComponent("whoop-pending-restore-settings.json")
        let pendingManifestURL = directory.appendingPathComponent("whoop-pending-restore.json")
        let pendingWALURL = URL(fileURLWithPath: pendingURL.path + "-wal")
        let pendingSHMURL = URL(fileURLWithPath: pendingURL.path + "-shm")
        guard fm.fileExists(atPath: pendingManifestURL.path) else {
            for url in [pendingURL, pendingSettingsURL, pendingWALURL, pendingSHMURL] { removeIfPresent(url) }
            return
        }
        guard let manifestData = try? Data(contentsOf: pendingManifestURL),
              var manifest = try? JSONDecoder().decode(PendingRestoreManifest.self, from: manifestData) else { return }
        guard fm.fileExists(atPath: pendingURL.path) else {
            for url in [pendingSettingsURL, pendingWALURL, pendingSHMURL, pendingManifestURL] { removeIfPresent(url) }
            return
        }

        if let filename = manifest.rollbackFilename,
           (URL(fileURLWithPath: filename).lastPathComponent != filename
                || !filename.hasPrefix("whoop-replaced-")
                || URL(fileURLWithPath: filename).pathExtension != "sqlite") {
            NSLog("NOOP restore: pending manifest has no safe rollback filename")
            return
        }

        let hadDatabase = fm.fileExists(atPath: dbURL.path)
        if hadDatabase, manifest.rollbackFilename == nil {
            // The app may have created its first empty store after the user staged an import.
            // Record a rollback destination before replacing that store.
            manifest = PendingRestoreManifest(
                rollbackFilename: rollbackFilename(),
                hasSettings: manifest.hasSettings,
                hasLegacyWAL: manifest.hasLegacyWAL,
                activationStarted: manifest.activationStarted
            )
            guard let updated = try? JSONEncoder().encode(manifest) else { return }
            do { try updated.write(to: pendingManifestURL, options: .atomic) }
            catch { NSLog("NOOP restore: could not record rollback destination: %@", error.localizedDescription); return }
        }
        let rollbackURL = manifest.rollbackFilename.map { directory.appendingPathComponent($0) }
        var didReplaceDatabase = false
        let installingURL = directory.appendingPathComponent("whoop-restore-installing.sqlite")
        do {
            if hadDatabase {
                guard let rollbackURL else { throw restoreError("Missing rollback destination") }
                // A pre-swap failure can return control to the app, which may then commit new rows
                // before the next launch. Therefore an old, valid rollback is not sufficient: every
                // fresh activation attempt checkpoints the current DB and atomically refreshes its
                // rollback snapshot before it can replace the live file. A crash after the durable
                // activation marker is written is different: startup never opened the store, so the
                // matching snapshot remains the correct rollback for that in-flight swap.
                if manifest.activationStarted != true {
                    try checkpointWAL(at: dbURL)
                    let refreshingURL = directory.appendingPathComponent(
                        "whoop-rollback-refresh-\(UUID().uuidString).sqlite")
                    defer { removeIfPresent(refreshingURL) }
                    try fm.copyItem(at: dbURL, to: refreshingURL)
                    if let complaint = DatabaseIntegrity.quickCheckFailure(atPath: refreshingURL.path) {
                        throw restoreError("Could not preserve the current database: \(complaint)")
                    }
                    try atomicReplace(refreshingURL, with: rollbackURL)
                }
            }

            // Persist the phase before the first destructive operation. On a process crash in the
            // rename window, the next launch knows this rollback snapshot belongs to the same attempt.
            manifest.activationStarted = true
            let activationManifest = try JSONEncoder().encode(manifest)
            try activationManifest.write(to: pendingManifestURL, options: .atomic)

            removeIfPresent(installingURL)
            try fm.copyItem(at: pendingURL, to: installingURL)
            try beforeSwapForTesting?()
            removeIfPresent(URL(fileURLWithPath: dbPath + "-wal"))
            removeIfPresent(URL(fileURLWithPath: dbPath + "-shm"))
            try atomicReplace(installingURL, with: dbURL)
            didReplaceDatabase = true
            #if os(iOS)
            let protection: [FileAttributeKey: Any] = [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication]
            try? fm.setAttributes(protection, ofItemAtPath: dbURL.path)
            #endif

            if manifest.hasLegacyWAL, fm.fileExists(atPath: pendingWALURL.path) {
                let activeWALURL = URL(fileURLWithPath: dbPath + "-wal")
                try fm.copyItem(at: pendingWALURL, to: activeWALURL)
                #if os(iOS)
                try? fm.setAttributes(protection, ofItemAtPath: activeWALURL.path)
                #endif
                // Fold legacy WAL pages into the main database before integrity validation. SQLite
                // rebuilds the transient SHM index, so it is never copied from the backup.
                try checkpointWAL(at: dbURL)
            }
            if let complaint = DatabaseIntegrity.quickCheckFailure(atPath: dbPath) {
                throw restoreError("The restored database failed its integrity check: \(complaint)")
            }

            if manifest.hasSettings {
                let settingsData = try Data(contentsOf: pendingSettingsURL)
                try validateSettingsPayload(settingsData)
                BackupSettings.apply(BackupSettings.decode(settingsData), to: settingsDefaults)
            }

            // Keep the rollback snapshot for manual recovery. Remove the marker before the staged
            // files; if cleanup is interrupted, the next launch can delete those orphaned files.
            removeIfPresent(pendingManifestURL)
            removeIfPresent(pendingURL)
            removeIfPresent(pendingSettingsURL)
            removeIfPresent(pendingWALURL)
            removeIfPresent(pendingSHMURL)
        } catch {
            removeIfPresent(installingURL)
            if !didReplaceDatabase {
                // The process may continue into the app after this failure. Reset the phase so the
                // next launch refreshes rollback after any commits made in that intervening run. If
                // the marker cannot be safely reset, cancel this staged restore rather than allow a
                // later launch to mistake the old snapshot for the current database.
                manifest.activationStarted = false
                do {
                    let retryManifest = try JSONEncoder().encode(manifest)
                    try retryManifest.write(to: pendingManifestURL, options: .atomic)
                } catch {
                    removeIfPresent(pendingManifestURL)
                    NSLog("NOOP restore: cancelled retry because its activation phase could not be reset: %@",
                          error.localizedDescription)
                }
            }
            if didReplaceDatabase {
                var rollbackRestored = false
                if let rollbackURL, fm.fileExists(atPath: rollbackURL.path) {
                    do {
                        try installRollback(rollbackURL, at: dbURL)
                        rollbackRestored = true
                    } catch {
                        NSLog("NOOP restore: rollback activation failed: %@", error.localizedDescription)
                    }
                } else if rollbackURL == nil {
                    // Fresh install: there is no pre-restore database to roll back to. Keep the
                    // newly activated DB only if SQLite confirms it is usable; otherwise remove
                    // the corrupt file and let normal startup create a fresh store.
                    if DatabaseIntegrity.quickCheckFailure(atPath: dbPath) == nil {
                        rollbackRestored = true
                    } else {
                        do {
                            for url in [dbURL, URL(fileURLWithPath: dbPath + "-wal"),
                                        URL(fileURLWithPath: dbPath + "-shm")] {
                                if fm.fileExists(atPath: url.path) { try fm.removeItem(at: url) }
                            }
                            rollbackRestored = true
                        } catch {
                            NSLog("NOOP restore: could not remove incomplete fresh database: %@",
                                  error.localizedDescription)
                        }
                    }
                }
                if rollbackRestored {
                    // The restore was rejected after activation. Preserve the old database and stop
                    // retrying the same invalid payload on every launch.
                    removeIfPresent(pendingManifestURL)
                    removeIfPresent(pendingURL)
                    removeIfPresent(pendingSettingsURL)
                    removeIfPresent(pendingWALURL)
                    removeIfPresent(pendingSHMURL)
                }
            }
            NSLog("NOOP restore: deferred activation failed: %@", error.localizedDescription)
        }
    }

    // MARK: - Helpers

    private struct PendingRestoreManifest: Codable {
        let rollbackFilename: String?
        let hasSettings: Bool
        let hasLegacyWAL: Bool
        var activationStarted: Bool?
    }

    private static func checkpointWAL(at url: URL) throws {
        var db: OpaquePointer?
        let openResult = sqlite3_open_v2(url.path, &db, SQLITE_OPEN_READWRITE | SQLITE_OPEN_FULLMUTEX, nil)
        guard openResult == SQLITE_OK, let db else {
            let message = db.map { String(cString: sqlite3_errmsg($0)) } ?? "SQLite could not open the current database"
            sqlite3_close(db)
            throw restoreError(message)
        }
        defer { sqlite3_close(db) }
        var logFrames: Int32 = 0
        var checkpointedFrames: Int32 = 0
        let result = sqlite3_wal_checkpoint_v2(db, nil, SQLITE_CHECKPOINT_TRUNCATE, &logFrames, &checkpointedFrames)
        guard result == SQLITE_OK else {
            throw restoreError(String(cString: sqlite3_errmsg(db)))
        }
    }

    private static func restoreError(_ message: String) -> NSError {
        NSError(domain: "NOOPRestore", code: 1, userInfo: [NSLocalizedDescriptionKey: message])
    }

    /// Rollback snapshots outlive the import UI. A UUID avoids reusing an older restore's snapshot
    /// when two imports are staged in the same second or on a device with a shifted wall clock.
    private static func rollbackFilename() -> String {
        "whoop-replaced-\(UUID().uuidString).sqlite"
    }

    /// Settings are optional for legacy DB-only backups, but once a ZIP contains the entry it must
    /// survive staging and activation as a valid JSON object. Individual unknown or wrongly typed
    /// values remain safely filtered by `BackupSettings.decode` according to its whitelist policy.
    private static func validateSettingsPayload(_ data: Data) throws {
        guard (try? JSONSerialization.jsonObject(with: data)) is [String: Any] else {
            throw restoreError("The backup settings entry is missing or is not a valid JSON object")
        }
    }

    private static func atomicReplace(_ source: URL, with destination: URL) throws {
        let result = source.path.withCString { from in
            destination.path.withCString { to in Darwin.rename(from, to) }
        }
        guard result == 0 else { throw restoreError("Atomic database replacement failed (errno \(errno))") }
    }

    private static func installRollback(_ rollbackURL: URL, at dbURL: URL) throws {
        let fm = FileManager.default
        let dbPath = dbURL.path
        let rollbackInstallURL = dbURL.deletingLastPathComponent()
            .appendingPathComponent("whoop-rollback-installing.sqlite")
        removeIfPresent(rollbackInstallURL)
        try fm.copyItem(at: rollbackURL, to: rollbackInstallURL)
        removeIfPresent(URL(fileURLWithPath: dbPath + "-wal"))
        removeIfPresent(URL(fileURLWithPath: dbPath + "-shm"))
        try atomicReplace(rollbackInstallURL, with: dbURL)
    }

    /// Canonical entry name for the SQLite inside a `.noopbak` ZIP. Matches the Android exporter so
    /// a backup produced on either platform restores on the other.
    private static let backupEntryName = "noop-backup.sqlite"

    /// "NOOP-backup-2026-06-07.noopbak"
    private static func defaultBackupName() -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return "NOOP-backup-\(f.string(from: Date())).noopbak"
    }

    private static func timestamp() -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd-HHmmss"
        return f.string(from: Date())
    }

    /// Content types accepted by the export/import panels. Includes the new `.noopbak` (ZIP),
    /// generic ZIP, and legacy `.sqlite` / `.database` types so older backups keep working.
    private static func backupContentTypes() -> [UTType] {
        var types: [UTType] = []
        if let noopbak = UTType(filenameExtension: "noopbak") { types.append(noopbak) }
        types.append(.zip)
        if let sqlite = UTType(filenameExtension: "sqlite") { types.append(sqlite) }
        types.append(.database)
        types.append(.data)
        return types
    }

    /// Which platform produced a NOOP backup, judged by its migrator's bookkeeping table.
    enum BackupOrigin: Equatable { case mac, android, unknown }

    /// Pure classification over a backup's `sqlite_master` table names: GRDB (this app) writes
    /// `grdb_migrations`, Room (the Android app) writes `room_master_table`. `.unknown` (neither —
    /// an empty or pre-migration file) falls through to the normal import path, where the
    /// open-time migrator decides. Mirrors the Android `DataBackup.backupOriginOf`.
    static func backupOrigin(of tableNames: Set<String>) -> BackupOrigin {
        // This platform's marker wins on the (degenerate) both-present case: restoring here is the
        // less destructive read.
        if tableNames.contains("grdb_migrations") { return .mac }
        if tableNames.contains("room_master_table") { return .android }
        // Older Room layouts didn't carry `room_master_table`; treat the Room/AndroidX duo of
        // `android_metadata` + an internal `sqlite_sequence` as an Android backup too.
        if tableNames.contains("android_metadata") && tableNames.contains("sqlite_sequence") {
            return .android
        }
        return .unknown
    }

    /// Every table name in a SQLite file, opened READ-ONLY through the system SQLite so the probed
    /// file is never mutated. Returns an empty set on any failure — the caller treats that as
    /// `.unknown` and falls through to the existing behaviour.
    private static func sqliteTableNames(at url: URL) -> Set<String> {
        var db: OpaquePointer?
        guard sqlite3_open_v2(url.path, &db, SQLITE_OPEN_READONLY, nil) == SQLITE_OK else {
            sqlite3_close(db)
            return []
        }
        defer { sqlite3_close(db) }
        var stmt: OpaquePointer?
        let sql = "SELECT name FROM sqlite_master WHERE type = 'table'"
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return [] }
        defer { sqlite3_finalize(stmt) }
        var names: Set<String> = []
        while sqlite3_step(stmt) == SQLITE_ROW {
            if let c = sqlite3_column_text(stmt, 0) {
                names.insert(String(cString: c))
            }
        }
        return names
    }

    /// Read the first 4 bytes and check for the ZIP PK magic (`PK\x03\x04`).
    private static func isZipFile(at url: URL) -> Bool {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? handle.close() }
        guard let head = try? handle.read(upToCount: 4), head.count >= 4 else { return false }
        return head[0] == 0x50 && head[1] == 0x4B && head[2] == 0x03 && head[3] == 0x04
    }

    /// Extract the SQLite entry from a `.noopbak` ZIP at `zipURL` into `destDir`. Each file entry is
    /// written under its own last-path-component, so the SQLite lands as `<destDir>/<name>.sqlite`
    /// for the caller to locate. Uses the `Archive` reader (the repo's ZIPFoundation idiom).
    private static func extractBackupZip(at zipURL: URL, into destDir: URL) throws {
        let archive = try Archive(url: zipURL, accessMode: .read)
        for entry in archive where entry.type == .file {
            let name = (entry.path as NSString).lastPathComponent
            let out = destDir.appendingPathComponent(name)
            _ = try archive.extract(entry, to: out)
        }
    }

    /// Read the first 16 bytes and check for the SQLite magic header.
    private static func isSQLiteFile(at url: URL) -> Bool {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? handle.close() }
        guard let head = try? handle.read(upToCount: 16), head.count >= 16 else { return false }
        // "SQLite format 3" + NUL terminator.
        let magic: [UInt8] = Array("SQLite format 3".utf8) + [0x00]
        return Array(head) == magic
    }

    private static func removeIfPresent(_ url: URL) {
        let fm = FileManager.default
        if fm.fileExists(atPath: url.path) { try? fm.removeItem(at: url) }
    }

}
