"""Optional, generic background process state; API readiness remains DB-based."""
import json
import os
import time


def background_process_state():
    path = os.environ.get("RELAXIA_WORKER_STATUS_FILE")
    if path is None:
        return None  # Compose/other deployment does not advertise supervision.
    try:
        with open(path, "rb") as stream:
            raw = stream.read(1025)
        if len(raw) > 1024:
            return "unknown"
        data = json.loads(raw)
        updated = data["updated"]
        if type(updated) not in (int, float) or not 0 <= time.time() - updated <= 15:
            return "unknown"
        state = data["state"]
        return state if state in ("running", "degraded") else "unknown"
    except (OSError, ValueError, TypeError, KeyError):
        return "unknown"
