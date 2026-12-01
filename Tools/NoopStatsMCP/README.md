# NOOP Stats MCP

Small local Python MCP server for read-only, bounded NOOP statistics. It speaks MCP JSON-RPC over stdio only. It creates no HTTP server, network listener, relay, or credential. The client starts this process locally when the user explicitly configures it.

## What is returned

The server implements `health_snapshot`, `metric_series`, and `data_freshness`. Snapshot and series windows cover up to 120 calendar days in the desktop's local timezone, including today. A series returns at most one point per day and honors the requested point limit. Freshness reports the latest day with a usable allowlisted value in the last 120 days. Missing days stay absent. Only finite numeric daily aggregates are returned.

The active device's values take priority, followed by its computed values and the platform health source. Databases without an active device use `my-whoop`. Each point identifies its source. Health Connect steps and active calories can also come from its daily activity table. Apple Health SDNN is available as `hrv_sdnn`, separately from `hrv`.

`snapshotAt` records the UTC read time. For archives, `backupModifiedAt` records the selected file's modification time, which the filesystem may change when copying it. `latestMetricDay` is the date of the newest available observation within the requested snapshot or freshness window, and `daysWithData` counts calendar days with at least one allowlisted value. These timestamps describe different events.

The supported database origins are NOOP's Apple GRDB form (`grdb_migrations`) and Android Room form (`room_master_table`). Required columns are checked before querying. SQLite uses `query_only` and `quick_check(1)`. On-disk databases open in `mode=ro`. A `.noopbak` must contain one checkpointed `noop-backup.sqlite`. The database member's CRC is verified while reading it. Other archive members and their paths are ignored.

### Temporary backup handling

When SQLite supports in-memory deserialization, database members through 128 MiB are opened in memory, with no temporary database file. Larger members and runtimes without deserialization support use a private per-user cache under `%LOCALAPPDATA%/noop-stats-mcp-snapshots` on Windows or `~/.cache/noop-stats-mcp-snapshots` on macOS/Linux. That fallback holds the full unencrypted database until the archive changes or the process shuts down normally. A killed or crashed process can leave a copy in the cache. A subsequent server launch attempts to remove unlocked copies older than 24 hours. The compressed archive limit is 2 GiB and the SQLite member limit is 4 GiB.

This remains health data. If a client invokes a tool, it receives the returned data and may transmit it to its configured AI provider. Local stdio means the server itself does not make that transmission. Review provider handling before enabling it.

## Install and select a database

Requires Python 3.10 or newer. Runtime uses only the Python standard library. From this directory:

```sh
python -m venv .venv
# Windows PowerShell: .venv\Scripts\Activate.ps1
# macOS/Linux: source .venv/bin/activate
python -m pip install --no-deps .
```

Set exactly one source in the MCP client's `env`:

- `NOOP_DB_PATH`: an explicit local SQLite file or `.noopbak` path.
- `NOOP_BACKUP_DIR`: a local folder. Each tool call checks for the most recently modified top-level `.noopbak` file and uses the new file when the selection changes.

No implicit database discovery is done. An explicit launch/configuration is the opt-in. Do not select a cloud-shared folder unless you intend to grant access to its full NOOP backups.

## MCP client configuration

Use the absolute executable path. These are examples; adjust paths for your machine and merge the entry into the client's existing configuration.

### Windows

```json
{"mcpServers":{"noop-stats":{"command":"C:\\path\\to\\NoopStatsMCP\\.venv\\Scripts\\noop-stats-mcp.exe","env":{"NOOP_DB_PATH":"C:\\Users\\you\\backups\\latest.noopbak"}}}}
```

### macOS

```json
{"mcpServers":{"noop-stats":{"command":"/absolute/path/NoopStatsMCP/.venv/bin/noop-stats-mcp","env":{"NOOP_BACKUP_DIR":"/Users/you/NOOP Backups"}}}}
```

### Linux

```json
{"mcpServers":{"noop-stats":{"command":"/absolute/path/NoopStatsMCP/.venv/bin/noop-stats-mcp","env":{"NOOP_DB_PATH":"/home/you/noop/noop-backup.sqlite"}}}
```

### T3 Code or Claude Desktop

If the client supports local stdio MCP servers, use the matching JSON form above in its local MCP configuration and restart or reload it. For Claude Desktop, this is generally the `mcpServers` entry in its user configuration. For T3 Code, configure the local stdio server in the T3 client or session that will launch it. The server negotiates MCP `2025-06-18` and `2024-11-05` over UTF-8 stdio. T3 Code and Claude setup still need an end-to-end smoke test. The remote ChatGPT connector requires its own remote transport.

## Development checks

```sh
python -m pip install pytest
python -m pytest
```

The tests create temporary SQLite databases and ZIP fixtures. They never use a personal NOOP database.
