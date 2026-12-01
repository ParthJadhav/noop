import json
import os
import sqlite3
import subprocess
import sys
from datetime import date, timedelta
import zipfile

import pytest

from noop_stats_mcp.core import NoopError, NoopStats, select_path
from noop_stats_mcp import backup as backup_module
from noop_stats_mcp.server import SelectedDatabase


def day(offset=0):
    return (date.today() + timedelta(days=offset)).isoformat()


def make_db(path, origin="grdb", with_all=True):
    db = sqlite3.connect(path)
    if origin == "grdb": db.execute("CREATE TABLE grdb_migrations (identifier TEXT)")
    else: db.execute("CREATE TABLE room_master_table (id INTEGER, identity_hash TEXT)")
    cols = "deviceId TEXT, day TEXT, recovery REAL, avgHrv REAL, restingHr REAL, respRateBpm REAL, spo2Pct REAL, skinTempDevC REAL, totalSleepMin REAL, efficiency REAL, deepMin REAL, remMin REAL, lightMin REAL, strain REAL, steps INTEGER, activeKcalEst REAL"
    if not with_all: cols = "deviceId TEXT, day TEXT, recovery REAL"
    db.execute(f"CREATE TABLE dailyMetric ({cols}, PRIMARY KEY (deviceId, day))")
    db.execute("INSERT INTO dailyMetric(deviceId, day, recovery) VALUES ('my-whoop', ?, 72)", (day(),))
    db.commit(); db.close()


@pytest.mark.parametrize("origin", ["grdb", "room"])
def test_valid_schema_origins_read_only(tmp_path, origin):
    path = tmp_path / "noop.sqlite"; make_db(path, origin)
    stats = NoopStats(path)
    assert stats.origin == origin
    assert stats.snapshot(1000)["days"][0]["recovery"] == 72
    assert stats.metric_series("recovery", limit=5000)["returned"] == 1
    with pytest.raises(sqlite3.OperationalError): stats.db.execute("CREATE TABLE forbidden(x)")
    stats.close()


def test_reject_unknown_and_incomplete_schema(tmp_path):
    path = tmp_path / "bad.sqlite"; make_db(path, "grdb", False)
    with pytest.raises(NoopError, match="missing required columns"):
        NoopStats(path)
    other = tmp_path / "other.sqlite"
    con = sqlite3.connect(other); con.execute("CREATE TABLE unrelated (value TEXT)"); con.close()
    with pytest.raises(NoopError, match="origin"):
        NoopStats(other)


@pytest.mark.parametrize("origin", ["grdb", "room"])
def test_noopbak_reads_actual_sqlite_member_without_extraction(tmp_path, origin, monkeypatch):
    if not hasattr(sqlite3.Connection, "deserialize"):
        pytest.skip("SQLite build has no in-memory deserialize support")
    raw = tmp_path / "source.sqlite"; make_db(raw, origin)
    with sqlite3.connect(raw) as connection:
        connection.execute("PRAGMA journal_mode=WAL")
    monkeypatch.setattr(backup_module, "_snapshot_root", lambda: pytest.fail("unexpected disk snapshot"))
    backup = tmp_path / "test.noopbak"
    with zipfile.ZipFile(backup, "w") as z:
        z.write(raw, "noop-backup.sqlite")
        z.writestr("../../outside.txt", "never extract")
    stats = NoopStats(backup)
    assert stats.origin == origin and stats.snapshot()["days"]
    stats.close()
    assert not (tmp_path.parent / "outside.txt").exists()


def test_reject_wrong_archive_member_and_crc(tmp_path):
    backup = tmp_path / "bad.noopbak"
    with zipfile.ZipFile(backup, "w") as z: z.writestr("x.sqlite", b"not a database")
    with pytest.raises(NoopError, match="exactly one"):
        NoopStats(backup)


def test_explicit_path_and_newest_backup(tmp_path):
    one = tmp_path / "one.noopbak"; two = tmp_path / "two.noopbak"
    one.touch(); two.touch()
    assert select_path(directory=str(tmp_path)).name == "two.noopbak"
    assert select_path(path=str(one)) == one.resolve()


def test_bounds_metric_whitelist_and_snapshot_timestamp(tmp_path):
    path = tmp_path / "noop.sqlite"; make_db(path)
    stats = NoopStats(path)
    assert len(stats.snapshot(999)["days"]) <= 120
    series = stats.metric_series("recovery", days=999, limit=99999)
    assert series["returned"] <= 500 and series["snapshotAt"].endswith("Z")
    with pytest.raises(NoopError, match="Unsupported"):
        stats.metric_series("notes")
    stats.close()


def test_point_limits_are_enforced(tmp_path):
    path = tmp_path / "many.sqlite"; make_db(path)
    con = sqlite3.connect(path)
    for offset in range(-125, 0):
        con.execute("INSERT INTO dailyMetric(deviceId, day, recovery) VALUES (?, ?, ?)",
                    ("my-whoop", day(offset), -offset))
    con.commit(); con.close()
    stats = NoopStats(path)
    assert len(stats.snapshot(999)["days"]) == 120
    assert stats.metric_series("recovery", days=120, limit=99999)["returned"] == 120
    stats.close()


@pytest.mark.parametrize("origin", ["grdb", "room"])
def test_active_source_date_window_provenance_and_types(tmp_path, origin):
    path = tmp_path / "sources.sqlite"
    make_db(path, origin)
    with sqlite3.connect(path) as db:
        db.execute("CREATE TABLE pairedDevice (id TEXT PRIMARY KEY, status TEXT)")
        db.execute("INSERT INTO pairedDevice VALUES ('new-strap', 'active')")
        db.executemany("INSERT INTO dailyMetric(deviceId, day, recovery, avgHrv) VALUES (?,?,?,?)", [
            ("new-strap", day(-1), 75, 60),
            ("new-strap-noop", day(-1), 64, 54),
            ("new-strap", day(), "private note", b"private sample"),
            ("new-strap-noop", day(), float("inf"), None),
            ("new-strap-noop", day(-10), 90, None),
            ("new-strap", day(1), 99, None),
            ("nutrition-csv", day(), 98, None),
            ("new-strap", day()[:8] + "00", 97, None),
            ("apple-health", day(-1), None, 44),
        ])
    with NoopStats(path) as stats:
        assert stats.metric_series("recovery", days=3)["points"] == [
            {"day": day(-1), "value": 75.0, "source": "new-strap"},
            {"day": day(), "value": 72.0, "source": "my-whoop"},
        ]
        assert stats.snapshot(3)["days"][0]["sources"]["avgHrv"] == "new-strap"
        assert stats.snapshot(3)["days"][-1]["sources"]["recovery"] == "my-whoop"
        assert stats.freshness()["freshness"]["latestMetricDay"] == day()
        assert stats.metric_series("hrv_sdnn")["returned"] == (1 if origin == "grdb" else 0)


@pytest.mark.parametrize("origin", ["grdb", "room"])
def test_readded_strap_reads_canonical_history_with_active_precedence(tmp_path, origin):
    path = tmp_path / f"{origin}-readded.sqlite"
    make_db(path, origin)
    with sqlite3.connect(path) as db:
        db.execute("CREATE TABLE pairedDevice (id TEXT PRIMARY KEY, status TEXT)")
        db.execute("INSERT INTO pairedDevice VALUES ('readded-strap', 'active')")
        db.execute("DELETE FROM dailyMetric WHERE deviceId = 'my-whoop'")
        # App-shaped history: computed rows remain under my-whoop-noop and
        # imported WHOOP rows remain under my-whoop after strap re-pairing.
        db.executemany(
            "INSERT INTO dailyMetric(deviceId, day, recovery, avgHrv) VALUES (?,?,?,?)",
            [
                ("readded-strap", day(-1), 81, 61),
                ("my-whoop-noop", day(-2), 76, 57),
                ("my-whoop", day(-3), 70, 53),
                # Active rows win same-day collisions with canonical rows.
                ("my-whoop-noop", day(-1), 65, 50),
                ("my-whoop", day(-1), 60, 48),
            ],
        )

    with NoopStats(path) as stats:
        series = stats.metric_series("recovery", days=4)
        assert series["points"] == [
            {"day": day(-3), "value": 70.0, "source": "my-whoop"},
            {"day": day(-2), "value": 76.0, "source": "my-whoop-noop"},
            {"day": day(-1), "value": 81.0, "source": "readded-strap"},
        ]
        snapshot = stats.snapshot(4)
        assert snapshot["days"][-1]["sources"]["recovery"] == "readded-strap"
        assert stats.freshness()["freshness"]["latestMetricDay"] == day(-1)


@pytest.mark.parametrize("origin", ["grdb", "room"])
def test_canonical_source_queries_are_deduplicated(tmp_path, origin, monkeypatch):
    path = tmp_path / f"{origin}-canonical.sqlite"
    make_db(path, origin)
    with sqlite3.connect(path) as db:
        db.execute("CREATE TABLE pairedDevice (id TEXT PRIMARY KEY, status TEXT)")
        db.execute("INSERT INTO pairedDevice VALUES ('my-whoop', 'active')")

    with NoopStats(path) as stats:
        queried = []
        original_read = stats._read

        def record_read(**kwargs):
            queried.append(kwargs["source"])
            return original_read(**kwargs)

        monkeypatch.setattr(stats, "_read", record_read)
        stats.snapshot(1)
        assert queried.count("my-whoop") == 1
        assert queried.count("my-whoop-noop") == 1


def test_health_connect_activity_fallback(tmp_path):
    path = tmp_path / "room.sqlite"
    make_db(path, "room")
    with sqlite3.connect(path) as db:
        db.execute("CREATE TABLE appleDaily (deviceId TEXT, day TEXT, steps INT, activeKcal REAL)")
        db.execute("INSERT INTO appleDaily VALUES ('health-connect', ?, 7000, 230.5)", (day(),))
    with NoopStats(path) as stats:
        assert stats.metric_series("steps")["points"] == [
            {"day": day(), "value": 7000, "source": "health-connect"},
        ]
        assert stats.snapshot()["days"][0]["activeKcalEst"] == 230.5
        assert stats.freshness()["freshness"]["latestMetricDay"] == day()


def test_newest_backup_replaces_cached_snapshot_and_rejects_dual_env(tmp_path, monkeypatch):
    raw = tmp_path / "source.sqlite"
    make_db(raw)
    folder = tmp_path / "backups"
    folder.mkdir()
    monkeypatch.delenv("NOOP_DB_PATH", raising=False)
    monkeypatch.setenv("NOOP_BACKUP_DIR", str(folder))
    first, second = folder / "first.noopbak", folder / "second.noopbak"
    with zipfile.ZipFile(first, "w") as archive:
        archive.write(raw, backup_module.DB_ENTRY)
    selected = SelectedDatabase()
    try:
        assert selected.current().snapshot()["days"][0]["recovery"] == 72
        with sqlite3.connect(raw) as db:
            db.execute("UPDATE dailyMetric SET recovery = 88")
        with zipfile.ZipFile(second, "w") as archive:
            archive.write(raw, backup_module.DB_ENTRY)
        os.utime(second, ns=(first.stat().st_mtime_ns + 10**9,) * 2)
        stats = selected.current()
        assert stats.snapshot()["days"][0]["recovery"] == 88
        assert stats.snapshot()["backupModifiedAt"] is not None
        monkeypatch.setenv("NOOP_DB_PATH", str(raw))
        with pytest.raises(NoopError, match="not both"):
            selected.current()
    finally:
        selected.close()


def test_disk_fallback_removes_orphans_and_does_not_remove_live_snapshot(tmp_path, monkeypatch):
    root = tmp_path / "private"
    root.mkdir(mode=0o700)
    raw = tmp_path / "source.sqlite"
    make_db(raw)
    path = tmp_path / "sample.noopbak"
    with zipfile.ZipFile(path, "w") as archive:
        archive.write(raw, backup_module.DB_ENTRY)
    monkeypatch.setattr(backup_module, "_snapshot_root", lambda: root)
    monkeypatch.setattr(backup_module, "MEMORY_DB", 0)
    monkeypatch.setattr(backup_module, "ORPHAN_AGE_SECONDS", 0)
    orphan = root / "session-orphan"
    orphan.mkdir(mode=0o700)
    (orphan / "lease").write_bytes(b"\x00")
    (orphan / backup_module.DB_ENTRY).write_bytes(b"private data")
    os.utime(orphan, (1, 1))
    with NoopStats(path) as first:
        assert not orphan.exists()
        assert len(list(root.iterdir())) == 1
        with NoopStats(path) as second:
            assert len(list(root.iterdir())) == 2
            assert second.snapshot()["days"]
        assert first.snapshot()["days"]
    assert not list(root.iterdir())


def test_stdio_protocol_and_utf8_on_legacy_codepage(tmp_path):
    path = tmp_path / "noop.sqlite"
    make_db(path)
    env = os.environ.copy()
    env["NOOP_DB_PATH"] = str(path)
    env["PYTHONIOENCODING"] = "cp1252"
    env.pop("NOOP_BACKUP_DIR", None)
    requests = [
        {"jsonrpc": "2.0", "method": "initialize", "id": "équipement ☃",
         "params": {"protocolVersion": "unknown", "capabilities": {}, "clientInfo": {"name": "測定"}}},
        {"jsonrpc": "2.0", "method": "notifications/initialized"},
        {"jsonrpc": "2.0", "method": "tools/call", "id": 2,
         "params": {"name": "metric_series", "arguments": {"key": "recovery", "days": True}}},
        {"jsonrpc": "2.0", "method": "unsupported", "id": 3},
        {"jsonrpc": "2.0", "method": "tools/call", "id": 4,
         "params": {"name": "metric_series", "arguments": {"key": "recovery"}}},
        {"method": "ping", "id": 5},
    ]
    payload = "\n".join(json.dumps(msg, ensure_ascii=False) for msg in requests) + "\n{\n"
    result = subprocess.run(
        [sys.executable, "-m", "noop_stats_mcp.server"],
        input=payload.encode("utf-8"), capture_output=True, env=env, timeout=10, check=True,
    )
    replies = [json.loads(line) for line in result.stdout.decode("utf-8").splitlines()]
    assert replies[0]["id"] == "équipement ☃"
    assert replies[0]["result"]["protocolVersion"] == "2025-06-18"
    assert replies[1]["error"]["code"] == -32602
    assert replies[2]["error"]["code"] == -32601
    assert json.loads(replies[3]["result"]["content"][0]["text"])["points"][0]["value"] == 72
    assert [reply["error"]["code"] for reply in replies[4:]] == [-32600, -32700]
