# NOOP local MCP access

NOOP includes two local, read-only MCP servers for desktop clients. The Swift server in `Packages/NoopLocalAccess` reads the live macOS GRDB database. The portable Python server in `Tools/NoopStatsMCP` reads an explicitly selected GRDB or Android Room SQLite database, including a `.noopbak` archive. Both communicate over **stdio** and create no network listener or provider request.

## Current support boundary

- The Swift executable is **macOS-only** and reads the live GRDB database. The portable Python executable supports Windows, macOS, and Linux with Python 3.10+, and reads one explicitly selected SQLite file or `.noopbak`; it does not discover or access phone sandboxes.
- It is not an iOS or Android server and cannot access those app sandboxes directly. A sleeping or locked phone is not a dependable MCP host. Phone-to-desktop synchronization or a network relay would be a separate, opt-in product feature and is not implemented here.
- The Swift server expects a GRDB database and does not open `.noopbak` archives. The portable Python server validates both GRDB and Room schemas, reads allowlisted values from `dailyMetric`, and can read only steps and active calories from the platform daily-activity table. The archive still contains the full platform database; Python returns only an allowlisted set of daily metrics and does not expose the full archive contents.
- **Client support is not yet validated end to end.** The repo has a Codex-compatible config example, but no working T3 Code or Claude setup has been smoke-tested. T3 Code's own remote [`/mcp` endpoint](https://github.com/pingdotgg/t3code/blob/main/docs/user/outside-agents.md) exposes T3 tools; it does not automatically proxy NOOP's stdio server. NOOP must still be registered with the active provider/session. ChatGPT cloud MCP connectors [require a remote MCP endpoint](https://help.openai.com/en/articles/12584461-developer-mode-and-full-mcp-connectors-in-chatgpt-beta); the local NOOP stdio process is not directly reachable there. A private tunnel or ChatGPT Desktop local-app integration would need its own setup and verification.
- No phone-to-desktop stats sync or secure network relay is implemented. Android can make opt-in scheduled full-database backups to a user-selected folder; iOS backup automation is best-effort on foreground launch. A desktop client can read a chosen `.noopbak` with the portable MCP, but there is no direct phone feed or automatic relay. Do not point a cloud-sync folder at raw backups unless the user understands that it contains the full health database.
- This is a developer/power-user interface. MCP client configuration and tool approval are controlled by each client.

## What the server exposes

Both servers support MCP initialization and bounded read-only tools. Their current data coverage differs:

| Tool/data | Swift `NoopLocalAccess` | Portable `NoopStatsMCP` |
|---|---|---|
| Daily health summary and freshness | Merged daily metrics and source coverage | Allowlisted daily metrics and snapshot timestamp |
| Metric series | Includes explicitly sourced nutrition, mood, and hydration totals | Selected daily metric keys from the local database |
| Sleep/workout summaries | Bounded sessions; cross-source workout totals remain separate when multiple sources have rows | Not exposed |
| Raw samples, free-text notes, sleep-stage JSON | Not exposed by tools | Not exposed |

The Swift server also exposes resources and prompts. The portable server exposes tools only. No MCP operation writes to the database. Both SQLite connections are read-only.

The Swift metric catalog includes daily hydration totals in millilitres under the `hydration` source (`key: "hydration"`). Pass `source: "hydration"` to its `metric_series`; the default source resolution is intended for WHOOP and compatible Apple Health metrics. Nutrition totals are available under `nutrition-csv`, and mood check-ins under `noop-mood`. Hydration entry details are stored in app preferences, so only daily totals available in SQLite are returned. Caffeine intake logs and their active-caffeine estimates are also stored in app preferences and are not exposed by either server. The journal source identifier does not imply that free-text journal content is returned.

`lastSyncAt` in the app is the time a strap offload completed; it is not itself proof that the strap returned sensor records. The freshness resource reports the latest stored heart-rate sample and dated metric coverage. Use those data fields, plus any sync warning in the app, to distinguish a successful transfer attempt from recent biometric observations.

Data returned to an assistant is still health data. Review the selected model/provider and its data handling before enabling the server for a cloud model. Read-only means the tool cannot mutate NOOP; it does not mean a client cannot retain or transmit the returned content. Do not configure a public listener or expose the database path through an untrusted process.

## Build locally

Requires macOS and the Swift toolchain. From the repository root:

```sh
cd Packages/NoopLocalAccess
swift test
swift build -c release
```

The executable is then at:

```text
Packages/NoopLocalAccess/.build/release/noop-local-access
```

Start NOOP once before launching the MCP server so its local database exists. To point at a different compatible NOOP SQLite database, set `NOOP_DB_PATH` to its absolute path. The tool validates the schema and fails closed if the database is missing or unreadable.

## Install the portable server

The portable server needs Python 3.10+ and runs on Windows, macOS, or Linux. It has no runtime package dependencies:

```sh
cd Tools/NoopStatsMCP
python -m venv .venv
# Windows PowerShell: .venv\\Scripts\\Activate.ps1
# macOS/Linux: source .venv/bin/activate
python -m pip install --no-deps .
```

Configure exactly one environment value in the MCP client: `NOOP_DB_PATH` for an explicit SQLite file or `.noopbak`, or `NOOP_BACKUP_DIR` to select the newest top-level `.noopbak` from a local folder. The portable server reads only bounded daily summaries and activity totals, not arbitrary tables or raw measurements. Its tests and client configuration examples are in [`Tools/NoopStatsMCP/README.md`](../Tools/NoopStatsMCP/README.md).

## Configure a local stdio client

Use the absolute executable path from the build above. The package can print a starter block for Codex-compatible `config.toml` clients:

```sh
Packages/NoopLocalAccess/.build/release/noop-local-access codex-config
```

To select an explicit database:

```sh
Packages/NoopLocalAccess/.build/release/noop-local-access codex-config --db-path "$HOME/Library/Containers/com.noopapp.noop/Data/Library/Application Support/OpenWhoop/whoop.sqlite"
```

Merge the generated `[mcp_servers.noop]` section into the client's configuration file. Do not replace unrelated entries. Restart the client and verify that it lists the NOOP tools. Keep the client's tool approval mode enabled so each invocation follows that client's normal permission controls.

For a client that accepts JSON stdio configuration, the equivalent shape is:

```json
{
  "mcpServers": {
    "noop": {
      "command": "/absolute/path/to/noop-local-access",
      "args": ["mcp"],
      "env": {
        "NOOP_DB_PATH": "/absolute/path/to/whoop.sqlite"
      }
    }
  }
}
```

`NOOP_DB_PATH` is optional for the official macOS app; the server searches its standard app-container locations. Keep the database path local and do not commit personal configuration to the repository.

## Troubleshooting

- **Database not found:** launch NOOP once, then use `codex-config --db-path` with the actual database path.
- **Database unavailable/locked:** quit NOOP only if it is safe to do so, retry after unlock, and do not copy a live SQLite main file without its WAL state. The server uses SQLite's read-only mode and a short busy timeout.
- **Tools do not appear:** confirm the client supports local stdio MCP, check the configured absolute executable path, and restart that client. MCP protocol output uses stdout; diagnostics go to stderr.
- **No recent data:** call `data_freshness` or read `noop://data/freshness` before treating a missing value as zero. Then check source coverage and the last sync in NOOP.

## Implementation and verification

Source: `Packages/NoopLocalAccess`. Tests cover initialization, read-only tool annotations, computed-metric fallback, and hydration catalog/source lookup. CI includes this package in the Swift package build/test matrix. A green package test does not verify a particular MCP client's configuration or data access on a user's Mac; validate those separately after setup.
