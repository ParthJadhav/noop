from __future__ import annotations

import math
import os
import sqlite3
from contextlib import ExitStack
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from .backup import MAX_DB, NoopError, open_backup

MAX_DAYS = 120
MAX_POINTS = 500
METRICS = {
    "recovery": "recovery", "hrv": "avgHrv", "hrv_sdnn": "avgHrv", "rhr": "restingHr",
    "resp_rate": "respRateBpm", "spo2": "spo2Pct", "skin_temp": "skinTempDevC",
    "sleep_total_min": "totalSleepMin", "sleep_efficiency": "efficiency",
    "sleep_deep_min": "deepMin", "sleep_rem_min": "remMin",
    "sleep_light_min": "lightMin", "strain": "strain", "steps": "steps",
    "active_kcal": "activeKcalEst",
}
DAILY_COLUMNS = tuple(dict.fromkeys(METRICS.values()))
REQUIRED_DAILY = {
    "deviceId", "day", "totalSleepMin", "efficiency", "deepMin", "remMin", "lightMin",
    "restingHr", "avgHrv", "recovery", "strain",
}
ACTIVITY_COLUMNS = {"steps": "steps", "activeKcal": "activeKcalEst"}


def select_path(path: str | None = None, directory: str | None = None) -> Path:
    if path is None and directory is None:
        path = os.environ.get("NOOP_DB_PATH")
        directory = os.environ.get("NOOP_BACKUP_DIR")
    if path and directory:
        raise NoopError("Choose an explicit database/backup path or a backup directory, not both")
    if path:
        selected = Path(path).expanduser().resolve(strict=True)
        if not selected.is_file():
            raise NoopError("Selected path is not a file")
        return selected
    if directory:
        folder = Path(directory).expanduser().resolve(strict=True)
        if not folder.is_dir():
            raise NoopError("Selected backup location is not a directory")
        candidates = []
        for entry in folder.iterdir():
            if entry.suffix.lower() != ".noopbak" or entry.is_symlink():
                continue
            try:
                if entry.is_file():
                    candidates.append((entry.stat().st_mtime_ns, entry.name, entry))
            except FileNotFoundError:
                continue
        if not candidates:
            raise NoopError("No .noopbak file found in selected directory")
        return max(candidates)[2]
    raise NoopError("Configure NOOP_DB_PATH or NOOP_BACKUP_DIR, or pass a path explicitly")


def _window(days: int) -> tuple[str, str]:
    today = date.today()
    return (today - timedelta(days=days - 1)).isoformat(), today.isoformat()


def _valid_day(day):
    if not isinstance(day, str) or len(day) != 10:
        return False
    try:
        return date.fromisoformat(day).isoformat() == day
    except ValueError:
        return False


def _numeric(value):
    return type(value) in (int, float) and math.isfinite(value)


def _bounded_int(value, name, ceiling):
    if type(value) is not int:
        raise NoopError(f"{name} must be an integer")
    return min(max(value, 1), ceiling)


class NoopStats:
    def __init__(self, path: str | Path):
        self.source = Path(path).expanduser().resolve(strict=True)
        self._stack = ExitStack()
        self.backup_at = None
        try:
            source_info = self.source.stat()
            if self.source.suffix.lower() == ".noopbak":
                self.backup_at = self._stamp(source_info.st_mtime)
                self.db = self._stack.enter_context(open_backup(self.source))
            else:
                if not 100 <= source_info.st_size <= MAX_DB:
                    raise NoopError("SQLite file size is invalid")
                self.db = sqlite3.connect(self.source.as_uri() + "?mode=ro", uri=True, timeout=5)
                self._stack.callback(self.db.close)
            self.db.row_factory = sqlite3.Row
            self.db.execute("PRAGMA query_only=ON")
            self.db.execute("PRAGMA trusted_schema=OFF")
            self.db.execute("PRAGMA temp_store=MEMORY")
            integrity = self.db.execute("PRAGMA quick_check(1)").fetchone()
            if integrity is None or integrity[0] != "ok":
                raise NoopError("SQLite quick_check failed")
            tables = {row[0] for row in self.db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            if ("grdb_migrations" in tables) == ("room_master_table" in tables):
                raise NoopError("Unrecognized or ambiguous NOOP database origin")
            self.origin = "grdb" if "grdb_migrations" in tables else "room"
            if self.origin == "grdb":
                self._require_columns("grdb_migrations", {"identifier"})
            else:
                self._require_columns("room_master_table", {"id", "identity_hash"})
            if "dailyMetric" not in tables:
                raise NoopError("NOOP dailyMetric table is missing")
            self._require_columns("dailyMetric", REQUIRED_DAILY)
            self.tables = tables
        except BaseException:
            self.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def close(self):
        self._stack.close()

    def _columns(self, table: str):
        return {row[1] for row in self.db.execute(f'PRAGMA table_info("{table}")')}

    def _require_columns(self, table: str, columns: set[str]):
        missing = columns - self._columns(table)
        if missing:
            raise NoopError(f"NOOP table {table} is missing required columns: {', '.join(sorted(missing))}")

    @staticmethod
    def _stamp(timestamp=None):
        instant = datetime.now(timezone.utc) if timestamp is None else datetime.fromtimestamp(timestamp, timezone.utc)
        return instant.isoformat(timespec="seconds").replace("+00:00", "Z")

    def _active_source(self):
        if "pairedDevice" not in self.tables:
            return "my-whoop"
        self._require_columns("pairedDevice", {"id", "status"})
        rows = self.db.execute(
            "SELECT id FROM pairedDevice WHERE status = 'active' ORDER BY id LIMIT 2"
        ).fetchall()
        if not rows:
            return "my-whoop"
        if len(rows) != 1 or not isinstance(rows[0][0], str) or not rows[0][0].strip():
            raise NoopError("NOOP database has an ambiguous or invalid active device")
        return rows[0][0]

    def _read(self, *, table, source, columns, start, end):
        # Table/column names come from the fixed module allowlist, never from MCP input.
        fields = ", ".join(f'"{name}"' for name in columns)
        # Both native schemas enforce one row per (deviceId, day). The canonical date
        # predicate also rejects impossible dates before they can consume the row limit.
        return self.db.execute(
            f'SELECT day, {fields} FROM "{table}" WHERE deviceId = ? AND day BETWEEN ? AND ? '
            "AND LENGTH(day) = 10 AND DATE(day, '+0 days') = day ORDER BY day LIMIT ?",
            (source, start, end, MAX_DAYS),
        )

    def _points(self, days):
        start, end = _window(days)
        active = self._active_source()
        external = "apple-health" if self.origin == "grdb" else "health-connect"
        daily_columns = tuple(name for name in DAILY_COLUMNS if name in self._columns("dailyMetric"))
        values_by_day = {}

        def add(day, key, value, source):
            if _valid_day(day) and _numeric(value):
                values_by_day.setdefault(day, {}).setdefault(key, (value, source))

        # Re-added straps keep their historical computed/imported rows under the
        # stable canonical IDs. Resolve collisions in this deterministic order:
        # active, active computed, canonical computed, canonical imported, platform.
        for source in dict.fromkeys((active, active + "-noop", "my-whoop-noop", "my-whoop", external)):
            for row in self._read(table="dailyMetric", source=source, columns=daily_columns, start=start, end=end):
                for name in daily_columns:
                    # HealthKit's SDNN is a different metric from WHOOP/Health Connect RMSSD.
                    output = "hrvSDNN" if name == "avgHrv" and source == "apple-health" else name
                    add(row["day"], output, row[name], source)
        if "appleDaily" in self.tables:
            self._require_columns("appleDaily", {"deviceId", "day", *ACTIVITY_COLUMNS})
            for row in self._read(table="appleDaily", source=external, columns=ACTIVITY_COLUMNS, start=start, end=end):
                for original, output in ACTIVITY_COLUMNS.items():
                    add(row["day"], output, row[original], external)
        return dict(sorted(values_by_day.items()))

    def _observation(self):
        return {"snapshotAt": self._stamp(), "backupModifiedAt": self.backup_at, "origin": self.origin}

    @staticmethod
    def _coverage(points):
        return {"latestMetricDay": next(reversed(points), None), "daysWithData": len(points)}

    def snapshot(self, days=14):
        days = _bounded_int(days, "days", MAX_DAYS)
        points = self._points(days)
        observation = self._observation()
        return {
            **observation,
            "days": [
                {"day": day, **{key: value for key, (value, _) in metrics.items()},
                 "sources": {key: source for key, (_, source) in metrics.items()}}
                for day, metrics in points.items()
            ],
            "freshness": {**observation, **self._coverage(points)},
        }

    def metric_series(self, key: str, days=30, limit=60):
        if not isinstance(key, str) or key not in METRICS:
            raise NoopError("Unsupported metric key")
        days = _bounded_int(days, "days", MAX_DAYS)
        limit = _bounded_int(limit, "limit", MAX_POINTS)
        column = "hrvSDNN" if key == "hrv_sdnn" else METRICS[key]
        points = []
        for day, metrics in self._points(days).items():
            if column in metrics:
                value, source = metrics[column]
                points.append({"day": day, "value": value, "source": source})
        points = points[-limit:]
        return {**self._observation(), "key": key, "points": points, "returned": len(points)}

    def freshness(self):
        points = self._points(MAX_DAYS)
        observation = self._observation()
        return {**observation, "freshness": {**observation, **self._coverage(points)}}
