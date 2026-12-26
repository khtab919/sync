"""Railway API supervision. No jobs are duplicated; auxiliary crashes are isolated.

Linux process groups include subprocesses (ffmpeg, Gunicorn workers). A subreaper
reaps adopted grandchildren before a replacement starts. The web master is
critical; optional background loops retry with bounded frequency.
"""
import argparse
import ctypes
from dataclasses import dataclass
import json
import logging
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time

LOG = logging.getLogger("railway-supervisor")
STATUS_ENV = "RELAXIA_WORKER_STATUS_FILE"


def become_subreaper():
    # Railway's Linux container may have a wrapper PID 1. Failure is fatal
    # before launching anything: do not supervise if grandchildren cannot be reaped.
    if sys.platform != "linux":
        raise RuntimeError("Linux process supervision required")
    libc = ctypes.CDLL(None, use_errno=True)
    if libc.prctl(36, 1, 0, 0, 0) != 0:  # PR_SET_CHILD_SUBREAPER
        raise OSError(ctypes.get_errno(), "subreaper unavailable")


@dataclass
class Child:
    name: str
    command: tuple
    critical: bool = False
    process: object = None
    pgid: int | None = None
    started: float = 0.0
    restart_at: float = 0.0
    failures: int = 0
    cleanup_deadline: float = 0.0
    kill_sent: bool = False


class Supervisor:
    def __init__(self, web, workers, status_file, *, base_delay=2.0,
                 max_delay=60.0, stable_after=120.0, group_grace=4.0,
                 shutdown_grace=20.0, kill_grace=5.0, interval=0.2,
                 status_interval=2.0):
        self.children = [Child("web", tuple(web), critical=True)]
        self.children += [Child(name, tuple(command)) for name, command in workers]
        self.status_file = Path(status_file)
        self.base_delay, self.max_delay, self.stable_after = base_delay, max_delay, stable_after
        self.group_grace, self.shutdown_grace, self.kill_grace = group_grace, shutdown_grace, kill_grace
        self.interval, self.status_interval = interval, status_interval
        self.next_status = 0.0
        self.stopping = False
        self.exit_code = 0
        self.status_error = False

    def _stop(self, *_):
        self.stopping = True

    @staticmethod
    def _signal_group(child, sig):
        if child.pgid is not None:
            try:
                os.killpg(child.pgid, sig)
            except ProcessLookupError:
                pass

    @staticmethod
    def _group_alive(child):
        if child.pgid is None:
            return False
        try:
            os.killpg(child.pgid, 0)
            return True
        except ProcessLookupError:
            return False

    def _retry(self, child, now):
        child.failures += 1
        # Bound restart frequency forever, allowing recovery from a prolonged
        # external outage. A healthy long-running worker resets the streak.
        delay = min(self.max_delay, self.base_delay * (2 ** min(child.failures - 1, 10)))
        child.restart_at = now + delay
        LOG.warning("Background loop %s unavailable; bounded retry in %.0fs", child.name, delay)

    def _launch(self, child, now):
        if self.stopping or child.pgid is not None:
            return
        env = os.environ.copy()
        env[STATUS_ENV] = str(self.status_file)
        try:
            process = subprocess.Popen(child.command, env=env, start_new_session=True)
        except OSError:
            # Do not log exception text (may include paths or configuration).
            if child.critical:
                LOG.error("Web process could not start")
                self.exit_code = 1
                self.stopping = True
            else:
                self._retry(child, now)
            return
        child.process = process
        child.pgid = process.pid
        child.started = now
        child.kill_sent = False
        LOG.info("Process %s started", child.name)

    def _reap(self, now):
        # All direct children are waited centrally, *not* via Popen.poll, so
        # adopted descendants are also reaped without stealing tracked statuses.
        while True:
            try:
                pid, status = os.waitpid(-1, os.WNOHANG)
            except ChildProcessError:
                return
            except InterruptedError:
                continue
            if pid == 0:
                return
            child = next((c for c in self.children if c.process is not None and c.process.pid == pid), None)
            if child is None:
                continue  # adopted descendant, already reaped
            child.process.returncode = os.waitstatus_to_exitcode(status)
            child.process = None
            if self.stopping:
                continue
            if child.critical:
                LOG.error("Critical web process exited; stopping service")
                self.exit_code = 1
                self.stopping = True
                continue
            if now - child.started >= self.stable_after:
                child.failures = 0
            self._retry(child, now)
            # A failed worker may leave a transcoder behind. Terminate and
            # reap the entire old group; never overlap the next instance.
            self._signal_group(child, signal.SIGTERM)
            child.cleanup_deadline = now + self.group_grace
            child.kill_sent = False

    def _cleanup_workers(self, now):
        for child in self.children[1:]:
            if child.process is not None or child.pgid is None:
                continue
            if not self._group_alive(child):
                child.pgid = None
            elif not child.kill_sent and now >= child.cleanup_deadline:
                # Keep the worker degraded until even stubborn descendants
                # exit. No duplicate worker may start while its group exists.
                self._signal_group(child, signal.SIGKILL)
                child.kill_sent = True
                LOG.warning("Background loop %s required forced group cleanup", child.name)

    def _write_status(self, now, *, force=False):
        if not force and now < self.next_status:
            return
        self.next_status = now + self.status_interval
        # Only generic process liveness. No identifiers, commands, queue data,
        # credential status, or claim of actual delivery/compression readiness.
        state = "running" if not self.stopping and all(
            child.process is not None for child in self.children[1:]) else "degraded"
        tmp = self.status_file.with_suffix(".tmp")
        try:
            with open(tmp, "w", encoding="utf-8") as output:
                json.dump({"state": state, "updated": time.time()}, output)
            os.chmod(tmp, 0o600)
            os.replace(tmp, self.status_file)
            self.status_error = False
        except OSError:
            if not self.status_error:
                LOG.warning("Background process status unavailable")
            self.status_error = True
            # A stale status must be read as unknown by the API.
            try:
                tmp.unlink(missing_ok=True)
            except OSError:
                pass

    def _shutdown(self):
        self.stopping = True
        self._write_status(time.monotonic(), force=True)
        for child in self.children:
            self._signal_group(child, signal.SIGTERM)
        deadline = time.monotonic() + self.shutdown_grace
        hard_deadline = deadline + self.kill_grace
        forced = False
        while True:
            now = time.monotonic()
            self._reap(now)
            groups = [child for child in self.children if self._group_alive(child)]
            if not groups:
                # Drain any already exited adopted descendants.
                self._reap(now)
                return
            if now >= hard_deadline:
                LOG.error("Process shutdown did not settle before deadline")
                self.exit_code = 1
                return
            if not forced and now >= deadline:
                for child in groups:
                    self._signal_group(child, signal.SIGKILL)
                forced = True
            time.sleep(self.interval)

    def run(self):
        become_subreaper()
        former = {sig: signal.signal(sig, self._stop) for sig in (signal.SIGTERM, signal.SIGINT)}
        try:
            self._launch(self.children[0], time.monotonic())
            while not self.stopping:
                now = time.monotonic()
                self._reap(now)
                if self.stopping:
                    break
                self._cleanup_workers(now)
                for child in self.children[1:]:
                    if child.process is None and child.pgid is None and now >= child.restart_at:
                        self._launch(child, now)
                self._write_status(now)
                time.sleep(self.interval)
        except (OSError, RuntimeError):
            # Unexpected supervision failure is critical: fail closed, never
            # leave uncertain jobs running with no supervision.
            LOG.error("Process supervisor failed")
            self.exit_code = 1
        finally:
            try:
                self._shutdown()
            finally:
                for sig, handler in former.items():
                    signal.signal(sig, handler)
        return self.exit_code


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--push", action="store_true", help="start gated push loop")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(levelname)s railway-supervisor: %(message)s")
    web = ("gunicorn", "config.wsgi:application", "--bind", "0.0.0.0:" + os.environ.get("PORT", "8000"),
           "--workers", "2", "--threads", "4", "--timeout", "90", "--access-logfile", "-",
           "--access-logformat", "%(m)s %(U)s %(s)s %(B)s %(L)s")
    workers = [("reels", (sys.executable, "manage.py", "process_reels", "--loop"))]
    if args.push:
        workers.append(("push", (sys.executable, "manage.py", "deliver_push", "--loop")))
    # Unique per deployment process; private permissions, no media volume writes.
    with tempfile.TemporaryDirectory(prefix="relaxia-worker-state-") as directory:
        return Supervisor(web, workers, Path(directory) / "status.json").run()


if __name__ == "__main__":
    sys.exit(main())
