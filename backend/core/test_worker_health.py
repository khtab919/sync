import json
import tempfile
import time
from pathlib import Path
from unittest.mock import patch
from django.test import SimpleTestCase, TestCase, override_settings
from .worker_health import background_process_state


class WorkerHealthStateTests(SimpleTestCase):
    def test_non_supervised_deployment_omits_background_state(self):
        with patch.dict("os.environ", {}, clear=True):
            self.assertIsNone(background_process_state())

    def test_state_is_generic_and_stale_or_malformed_fails_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            path=Path(directory)/"status.json"
            with patch.dict("os.environ", {"RELAXIA_WORKER_STATUS_FILE":str(path)}):
                self.assertEqual(background_process_state(),"unknown")
                for state in ("running","degraded"):
                    path.write_text(json.dumps({"state":state,"updated":time.time()}))
                    self.assertEqual(background_process_state(),state)
                path.write_text(json.dumps({"state":"running","updated":time.time()-60}))
                self.assertEqual(background_process_state(),"unknown")
                path.write_text(json.dumps({"state":"ready","updated":time.time()}))
                self.assertEqual(background_process_state(),"unknown")
                path.write_text("x"*1025)
                self.assertEqual(background_process_state(),"unknown")

@override_settings(SECURE_SSL_REDIRECT=False)
class WorkerHealthEndpointTests(TestCase):
    def test_degraded_worker_does_not_misreport_api_failure_or_readiness(self):
        with tempfile.TemporaryDirectory() as directory:
            path=Path(directory)/"status.json"
            path.write_text(json.dumps({"state":"degraded","updated":time.time()}))
            with patch.dict("os.environ", {"RELAXIA_WORKER_STATUS_FILE":str(path)}):
                response=self.client.get("/health/")
                self.assertEqual(response.status_code,200)
                self.assertEqual(response.json()["status"],"ok")
                self.assertEqual(response.json()["background_process_state"],"degraded")
