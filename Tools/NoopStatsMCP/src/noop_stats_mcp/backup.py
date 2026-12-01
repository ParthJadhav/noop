from __future__ import annotations

import os
import shutil
import sqlite3
import stat
import tempfile
import time
import zipfile
from contextlib import ExitStack, closing, contextmanager
from pathlib import Path

DB_ENTRY = "noop-backup.sqlite"
MAX_ARCHIVE = 2 * 1024**3
MAX_DB = 4 * 1024**3
MEMORY_DB = 128 * 1024**2
ORPHAN_AGE_SECONDS = 24 * 60 * 60


class NoopError(ValueError):
    pass


@contextmanager
def open_backup(path: Path):
    if path.stat().st_size > MAX_ARCHIVE:
        raise NoopError("Backup archive exceeds the 2 GiB safety limit")
    if not zipfile.is_zipfile(path):
        raise NoopError(".noopbak must be a ZIP archive")
    with ExitStack() as cleanup:
        with zipfile.ZipFile(path) as archive:
            entries = archive.infolist()
            databases = [entry for entry in entries if entry.filename == DB_ENTRY]
            if len(databases) != 1 or databases[0].is_dir():
                raise NoopError(f"Archive must contain exactly one {DB_ENTRY} entry")
            if any(entry.filename == DB_ENTRY + "-wal" for entry in entries):
                raise NoopError("Expected a checkpointed backup with no WAL member")
            database = databases[0]
            if not 100 <= database.file_size <= MAX_DB:
                raise NoopError("SQLite archive entry size is invalid")
            with archive.open(database) as source:
                if database.file_size <= MEMORY_DB and hasattr(sqlite3.Connection, "deserialize"):
                    db = cleanup.enter_context(closing(sqlite3.connect(":memory:")))
                    _deserialize(db, source.read(database.file_size + 1), database.file_size)
                else:
                    target = cleanup.enter_context(private_snapshot())
                    with target.open("xb") as output:
                        shutil.copyfileobj(source, output, length=1024**2)
                    if target.stat().st_size != database.file_size:
                        raise NoopError("Archive entry size did not match its directory record")
                    # This isolated copy has no sidecars and will never change.
                    uri = target.as_uri() + "?mode=ro&immutable=1"
                    db = cleanup.enter_context(closing(sqlite3.connect(uri, uri=True)))
        yield db


def _deserialize(db, payload, size):
    if len(payload) != size or not payload.startswith(b"SQLite format 3\x00"):
        raise NoopError("Backup does not contain a valid SQLite file")
    # NOOP's exporters checkpoint the WAL into the ZIP's sole database member.
    # SQLite's in-memory VFS needs this standalone snapshot in rollback mode.
    if payload[18:20] == b"\x02\x02":
        payload = payload[:18] + b"\x01\x01" + payload[20:]
    db.deserialize(payload)


def _private_directory(path: Path) -> bool:
    info = path.lstat()
    reparse = getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT
    return stat.S_ISDIR(info.st_mode) and not reparse and (
        os.name == "nt" or (info.st_uid == os.getuid() and stat.S_IMODE(info.st_mode) == 0o700)
    )


def _snapshot_cache() -> Path:
    home = (
        Path(os.environ.get("LOCALAPPDATA") or Path.home() / "AppData" / "Local")
        if os.name == "nt"
        else Path.home() / ".cache"
    )
    return home / "noop-stats-mcp-snapshots"


def _snapshot_root() -> Path:
    root = _snapshot_cache()
    root.mkdir(mode=0o700, parents=True, exist_ok=True)
    if not _private_directory(root):
        raise NoopError("The private backup cache is not a safe directory")
    return root


def _lock(file):
    if os.name == "nt":
        import msvcrt

        msvcrt.locking(file.fileno(), msvcrt.LK_NBLCK, 1)
    else:
        import fcntl

        fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)


def _reap_old_snapshots(root: Path):
    older_than = time.time() - ORPHAN_AGE_SECONDS
    for directory in root.glob("session-*"):
        try:
            if not _private_directory(directory) or directory.stat().st_mtime >= older_than:
                continue
            lease = directory / "lease"
            # Ignore unexpected layouts and links; never recursively delete a path.
            if not stat.S_ISREG(lease.lstat().st_mode) or set(p.name for p in directory.iterdir()) - {
                "lease", DB_ENTRY,
            }:
                continue
            with lease.open("r+b") as file:
                _lock(file)
                (directory / DB_ENTRY).unlink(missing_ok=True)
            lease.unlink()
            directory.rmdir()
        except OSError:
            # A live process or another concurrent scavenger owns this directory.
            continue


def reap_cached_snapshots():
    root = _snapshot_cache()
    try:
        if _private_directory(root):
            _reap_old_snapshots(root)
    except OSError:
        pass


@contextmanager
def private_snapshot():
    root = _snapshot_root()
    _reap_old_snapshots(root)
    with tempfile.TemporaryDirectory(prefix="session-", dir=root) as directory:
        folder = Path(directory)
        with (folder / "lease").open("x+b") as file:
            file.write(b"\x00")
            file.flush()
            file.seek(0)
            _lock(file)
            yield folder / DB_ENTRY
