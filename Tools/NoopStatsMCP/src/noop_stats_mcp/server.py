from __future__ import annotations

import json
import signal
import sqlite3
import sys
import zipfile

from .backup import reap_cached_snapshots
from .core import MAX_DAYS, MAX_POINTS, METRICS, NoopError, NoopStats, select_path

SUPPORTED_VERSIONS = ("2025-06-18", "2024-11-05")
MAX_MESSAGE = 64 * 1024
DAYS = {"type": "integer", "minimum": 1, "maximum": MAX_DAYS}


def _tool(name, description, properties, required=()):
    return {
        "name": name,
        "description": description,
        "inputSchema": {
            "type": "object", "properties": properties, "required": list(required),
            "additionalProperties": False,
        },
        "annotations": {"readOnlyHint": True, "destructiveHint": False, "openWorldHint": False},
    }


TOOLS = [
    _tool("health_snapshot", "Recent bounded daily NOOP statistics and snapshot timestamp.", {"days": DAYS}),
    _tool(
        "metric_series", "One supported daily metric over a bounded calendar period.",
        {"key": {"type": "string", "enum": list(METRICS)}, "days": DAYS,
         "limit": {"type": "integer", "minimum": 1, "maximum": MAX_POINTS}},
        ("key",),
    ),
    _tool("data_freshness", "Coverage of the last 120 local calendar days and backup modification time.", {}),
]
SCHEMAS = {tool["name"]: tool["inputSchema"] for tool in TOOLS}


class SelectedDatabase:
    def __init__(self):
        self.stats = None
        self.identity = None

    def current(self):
        path = select_path()
        info = path.stat()
        # Raw databases can update through WAL on the same open read-only handle.
        revision = (info.st_mtime_ns, info.st_size) if path.suffix.lower() == ".noopbak" else None
        identity = path, info.st_dev, info.st_ino, revision
        if identity != self.identity:
            self.close()
            self.stats = NoopStats(path)
            self.identity = identity
        return self.stats

    def close(self):
        if self.stats is not None:
            self.stats.close()
        self.stats = None
        self.identity = None


class ProtocolError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code


def _validate_arguments(name, args):
    if not isinstance(name, str) or name not in SCHEMAS:
        raise ProtocolError(-32602, "Unknown tool")
    schema = SCHEMAS[name]
    properties = schema["properties"]
    if not isinstance(args, dict) or args.keys() - properties.keys() or any(
        key not in args for key in schema["required"]
    ):
        raise ProtocolError(-32602, "Invalid tool arguments")
    for key, value in args.items():
        field = properties[key]
        if field["type"] == "integer" and (
            type(value) is not int or not field["minimum"] <= value <= field["maximum"]
        ):
            raise ProtocolError(-32602, f"{key} must be an integer within the declared range")
        if "enum" in field and value not in field["enum"]:
            raise ProtocolError(-32602, f"{key} is not a supported metric")


def _validate_request(request):
    if (
        not isinstance(request, dict)
        or request.get("jsonrpc") != "2.0"
        or not isinstance(request.get("method"), str)
        or ("id" in request and type(request["id"]) not in (str, int))
    ):
        raise ProtocolError(-32600, "Invalid Request")


def _error(ident, code, message):
    return {"jsonrpc": "2.0", "id": ident, "error": {"code": code, "message": message}}


class Session:
    def __init__(self, database):
        self.database = database
        self.version = None
        self.initialized = False

    def dispatch(self, request):
        try:
            _validate_request(request)
        except ProtocolError as error:
            return _error(None, error.code, str(error))
        method = request["method"]
        if "id" not in request:
            if method == "notifications/initialized" and self.version is not None:
                self.initialized = True
            return None
        ident = request["id"]
        try:
            params = request.get("params", {})
            if not isinstance(params, dict):
                raise ProtocolError(-32602, "Invalid params")
            result = self._request(method, params)
            return {"jsonrpc": "2.0", "id": ident, "result": result}
        except ProtocolError as error:
            return _error(ident, error.code, str(error))
        except Exception:
            return _error(ident, -32603, "Internal error")

    def _request(self, method, params):
        if method == "initialize":
            if self.version is not None:
                raise ProtocolError(-32600, "Session already initialized")
            requested = params.get("protocolVersion")
            if not isinstance(requested, str) or not all(
                isinstance(params.get(key), dict) for key in ("capabilities", "clientInfo")
            ):
                raise ProtocolError(-32602, "Invalid initialization parameters")
            self.version = requested if requested in SUPPORTED_VERSIONS else SUPPORTED_VERSIONS[0]
            return {
                "protocolVersion": self.version,
                "capabilities": {"tools": {"listChanged": False}},
                "serverInfo": {"name": "noop-stats-mcp", "version": "0.1.0"},
            }
        if method == "ping":
            return {}
        if method not in ("tools/list", "tools/call"):
            raise ProtocolError(-32601, "Method not found")
        if not self.initialized:
            raise ProtocolError(-32000, "Session has not been initialized")
        if method == "tools/list":
            return {"tools": TOOLS}
        return self._call_tool(params)

    def _call_tool(self, params):
        name = params.get("name")
        args = params.get("arguments", {})
        _validate_arguments(name, args)
        try:
            stats = self.database.current()
            methods = {
                "health_snapshot": stats.snapshot,
                "metric_series": stats.metric_series,
                "data_freshness": stats.freshness,
            }
            payload = methods[name](**args)
            body = json.dumps(payload, ensure_ascii=False, allow_nan=False)
            return {"content": [{"type": "text", "text": body}], "isError": False}
        except (OSError, sqlite3.Error, zipfile.BadZipFile, ValueError):
            return {"content": [{"type": "text", "text": "Unable to read the configured NOOP data."}], "isError": True}


def _invalid_constant(_):
    raise ValueError("Invalid JSON constant")


def _messages(input_stream):
    while line := input_stream.readline(MAX_MESSAGE + 1):
        if len(line) <= MAX_MESSAGE:
            yield line
            continue
        while line and not line.endswith(b"\n"):
            line = input_stream.readline(MAX_MESSAGE + 1)
        yield None


def _stop(_signal, _frame):
    raise SystemExit(0)


def main():
    try:
        select_path()
    except (NoopError, OSError):
        print("noop-stats-mcp: configure one accessible NOOP database or backup folder", file=sys.stderr)
        return 2
    # Handle graceful subprocess termination on POSIX so the temporary snapshot can close.
    signal.signal(signal.SIGTERM, _stop)
    reap_cached_snapshots()
    database = SelectedDatabase()
    session = Session(database)
    try:
        for line in _messages(sys.stdin.buffer):
            try:
                if line is None:
                    raise ValueError("Message too large")
                request = json.loads(line.decode("utf-8"), parse_constant=_invalid_constant)
            except (UnicodeError, ValueError, RecursionError):
                reply = _error(None, -32700, "Parse error")
            else:
                reply = session.dispatch(request)
            if reply is not None:
                message = json.dumps(reply, separators=(",", ":"), ensure_ascii=True, allow_nan=False)
                sys.stdout.buffer.write(message.encode("utf-8") + b"\n")
                sys.stdout.buffer.flush()
    except BrokenPipeError:
        return 0
    finally:
        database.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
