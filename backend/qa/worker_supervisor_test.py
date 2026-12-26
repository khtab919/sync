"""Real local Linux subprocesses only. No Django, network, providers or data."""
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import unittest

BACKEND = Path(__file__).resolve().parents[1]
PY = sys.executable
RUNNER = """
import json,sys
from pathlib import Path
from railway_supervisor import Supervisor
cfg=json.loads(sys.argv[1])
raise SystemExit(Supervisor(cfg["web"],cfg["workers"],Path(cfg["status"]),
    base_delay=0.12,max_delay=0.3,stable_after=0.8,group_grace=0.15,
    shutdown_grace=0.6,kill_grace=0.8,interval=0.025,status_interval=0.05).run())
"""
WEB = "import time;time.sleep(30)"
WORKER = """
import json,os,signal,subprocess,sys,time
from pathlib import Path
p=Path(sys.argv[1]);mode=sys.argv[2]
previous=[json.loads(line) for line in p.read_text().splitlines()] if p.exists() else []
count=len(previous)
overlap=False
for event in previous:
    for key in ("pid","child"):
        try:
            os.kill(event[key],0)
            overlap=True
        except ProcessLookupError:
            pass
# A stubborn transcoder-like child remains in our process group.
descendant=subprocess.Popen([sys.executable,"-c","import signal,time;signal.signal(signal.SIGTERM,signal.SIG_IGN);time.sleep(30)",str(p)])
time.sleep(0.05)
with p.open('a') as f:
    f.write(json.dumps({"pid":os.getpid(),"child":descendant.pid,"time":time.monotonic(),"overlap":overlap})+"\\n")
if mode=="always" or (mode=="once" and count==0):
    os._exit(5)
time.sleep(30)
"""


@unittest.skipUnless(sys.platform == "linux", "Linux process groups/subreaper required")
class WorkerSupervisorTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)
        self.status = self.root / "status.json"
        self.events = self.root / "events.jsonl"
        self.runner = None

    def tearDown(self):
        if self.runner is not None and self.runner.poll() is None:
            self.runner.terminate()
            try:
                self.runner.wait(timeout=5)
            except subprocess.TimeoutExpired:
                self.runner.kill()
                self.runner.wait(timeout=5)
        # Failing fixture cleanup is scoped only to known synthetic child PIDs.
        for event in self.read_events():
            for key in ("pid", "child"):
                pid=event[key]
                try:
                    # Guard against PID reuse: this exact private synthetic
                    # fixture path is in both worker and descendant command lines.
                    cmd=Path(f"/proc/{pid}/cmdline").read_bytes()
                    if str(self.events).encode() in cmd:
                        os.kill(pid, signal.SIGKILL)
                except (FileNotFoundError, ProcessLookupError):
                    pass
        self.directory.cleanup()

    def launch(self, mode, web=WEB, worker=None):
        cfg = dict(web=[PY, "-c", web],
                   workers=[["fake-media", worker or [PY, "-c", WORKER, str(self.events), mode]]],
                   status=str(self.status))
        self.runner = subprocess.Popen([PY, "-c", RUNNER, json.dumps(cfg)], cwd=BACKEND,
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def read_events(self):
        if not self.events.exists():
            return []
        try:
            return [json.loads(line) for line in self.events.read_text().splitlines()]
        except json.JSONDecodeError:
            return []

    def wait_until(self, predicate, timeout=7):
        end = time.monotonic() + timeout
        while time.monotonic() < end:
            result = predicate()
            if result:
                return result
            time.sleep(0.025)
        self.fail("timed out waiting for synthetic process state")

    @staticmethod
    def alive(pid):
        try:
            os.kill(pid, 0)
            return True
        except ProcessLookupError:
            return False

    def state(self):
        try:
            return json.loads(self.status.read_text())["state"]
        except (OSError, ValueError, KeyError):
            return None

    def test_worker_crash_keeps_web_running_and_reaps_old_group_before_retry(self):
        self.launch("once")
        self.wait_until(lambda: self.read_events() if len(self.read_events()) >= 1 else None)
        self.wait_until(lambda: self.state() == "degraded")
        events = self.wait_until(lambda: self.read_events() if len(self.read_events()) >= 2 else None)
        self.assertIsNone(self.runner.poll())
        self.assertFalse(self.alive(events[0]["pid"]))
        self.assertFalse(self.alive(events[0]["child"]))
        self.assertFalse(events[1]["overlap"])
        self.assertGreaterEqual(events[1]["time"] - events[0]["time"], 0.12)
        self.wait_until(lambda: self.state() == "running")
        self.runner.terminate()
        self.assertEqual(self.runner.wait(timeout=5), 0)
        self.assertFalse(self.alive(events[1]["pid"]))
        self.assertFalse(self.alive(events[1]["child"]))

    def test_persistent_crash_has_bounded_restart_frequency_without_overlap(self):
        self.launch("always")
        events = self.wait_until(lambda: self.read_events() if len(self.read_events()) >= 4 else None)
        self.assertIsNone(self.runner.poll())
        for old in events[:-1]:
            self.assertFalse(self.alive(old["pid"]))
            self.assertFalse(self.alive(old["child"]))
        self.assertFalse(any(event["overlap"] for event in events))
        intervals=[b["time"]-a["time"] for a,b in zip(events,events[1:])]
        self.assertTrue(all(interval >= 0.12 for interval in intervals))
        self.assertGreaterEqual(intervals[-1], 0.28)
        self.runner.terminate()
        self.assertEqual(self.runner.wait(timeout=5), 0)

    def test_missing_worker_executable_is_degraded_without_killing_web(self):
        self.launch("never",worker=[str(self.root/"does-not-exist")])
        self.wait_until(lambda: self.state() == "degraded")
        self.assertIsNone(self.runner.poll())
        time.sleep(0.45)
        self.assertIsNone(self.runner.poll())
        self.assertEqual(self.state(),"degraded")
        self.runner.terminate()
        self.assertEqual(self.runner.wait(timeout=5),0)

    def test_critical_web_exit_stops_workers_and_returns_failure(self):
        self.launch("never", "import time;time.sleep(0.5)")
        events=self.wait_until(lambda: self.read_events())
        self.assertEqual(self.runner.wait(timeout=5), 1)
        self.assertFalse(self.alive(events[0]["pid"]))
        self.assertFalse(self.alive(events[0]["child"]))

    def test_sigterm_during_backoff_does_not_restart_worker(self):
        self.launch("always")
        self.wait_until(lambda: self.read_events())
        self.wait_until(lambda: self.state() == "degraded")
        count=len(self.read_events())
        self.runner.terminate()
        self.assertEqual(self.runner.wait(timeout=5), 0)
        self.assertEqual(len(self.read_events()), count)
        for event in self.read_events():
            self.assertFalse(self.alive(event["pid"]))
            self.assertFalse(self.alive(event["child"]))


if __name__ == "__main__":
    unittest.main()
