"""Credential-free tests for launch isolation and PowerShell shutdown signaling."""
from pathlib import Path
import importlib.util
from contextlib import ExitStack
import json
import secrets
import socket
import subprocess
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("demo", Path(__file__).with_name("raktsetu-demo.py"))
demo = importlib.util.module_from_spec(spec)
spec.loader.exec_module(demo)
TARGET = "raktsetu_demo_" + "a"*32


class DemoTests(unittest.TestCase):
    def test_intake_migration_rejects_the_rehearsal_source(self):
        with patch.object(demo.subprocess, "run") as run:
            with self.assertRaisesRegex(RuntimeError, "destination rejected"):
                demo.install_demo_intake(demo.p4.SOURCE, "test-admin")
            run.assert_not_called()

    def test_rejects_non_demo_target_before_sql(self):
        with patch.object(demo.p4, "sql") as sql:
            with self.assertRaisesRegex(RuntimeError, "destination rejected"):
                demo.create_demo("raktsetu_phasef_test", None, "test-admin", "test-runtime", [])
            sql.assert_not_called()

    def test_source_auth_failure_never_creates_clone(self):
        with patch.object(demo.p4.phase_g, "TARGET", TARGET), patch.object(
                demo.p4, "sql", side_effect=[[demo.p4.SOURCE], []]) as sql:
            with self.assertRaisesRegex(RuntimeError, "credentials or database identity"):
                demo.create_demo(TARGET, None, "test-admin", "test-runtime", [])
            self.assertFalse(any("CREATE DATABASE" in str(call.args) for call in sql.call_args_list))

    def test_guarded_clone_precedes_runtime_validation(self):
        workspace = Path("target")
        rows = ["fixture-fingerprint"]
        auth = f"{demo.p4.SOURCE}|raktsetu|127.0.0.1|5435"
        verified = f"{TARGET}|raktsetu|127.0.0.1|5435"
        with patch.object(demo.p4.phase_g, "TARGET", TARGET), patch.object(
                demo.p4, "sql", side_effect=[[demo.p4.SOURCE], [auth], [], [], [verified]]) as sql, patch.object(
                demo.p4, "catalog") as catalog, patch.object(demo.p4, "snapshot", return_value=rows):
            demo.create_demo(TARGET, workspace, "test-admin", "test-runtime", rows)
        self.assertIn("CREATE DATABASE", sql.call_args_list[2].args[-1])
        self.assertIn("ALLOW_CONNECTIONS false", sql.call_args_list[2].args[-1])
        self.assertIn("REVOKE ALL ON DATABASE", sql.call_args_list[3].args[-1])
        catalog.assert_called_once_with(TARGET, "test-admin", workspace)

    def test_live_fastapi_auth_safety_and_owned_shutdown(self):
        port = demo.p4.free_port()
        origin = f"http://127.0.0.1:{port}"
        ready = origin + "/api/v1/readyz"
        token = secrets.token_urlsafe(32)
        env = demo.p4.clean_env()
        env.update(RAKTSETU_AI_SERVICE_TOKEN=token, PYTHONDONTWRITEBYTECODE="1")
        with ExitStack() as stack:
            demo.p4.service(stack, [*demo.direct_fastapi_command(), "app.phase_i:app",
                                  "--host", "127.0.0.1", "--port", str(port)], demo.p4.PYTHON,
                            env, origin + "/healthz", "FastAPI")
            with self.assertRaises(HTTPError) as unauthorized:
                urlopen(ready, timeout=5)
            self.assertIn(unauthorized.exception.code, {401, 403})
            with urlopen(Request(ready, headers={"X-Service-Token": token}), timeout=5) as response:
                result = json.load(response)
            for name, expected in {"fixture_ready": True, "is_synthetic": True,
                                   "model_activated": False, "production_ready": False}.items():
                self.assertIs(result.get(name), expected, name)
        with socket.socket() as probe:
            probe.settimeout(1)
            self.assertNotEqual(probe.connect_ex(("127.0.0.1", port)), 0)

    def test_powershell_stop_signals_only_the_owned_session(self):
        session = "b"*32
        self.assertFalse(demo.ACTIVE.exists(), "An actual launcher is already registered")
        with demo.owned_session(session) as signal:
            self.assertFalse(signal.exists())
            with self.assertRaisesRegex(RuntimeError, "session marker exists"):
                with demo.owned_session("c"*32):
                    self.fail("Duplicate supervisor acquired the marker")
            stopped = subprocess.run(["pwsh.exe", "-NoProfile", "-File", str(demo.ROOT / "Stop-RaktSetu.ps1")],
                                     stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=15)
            self.assertEqual(0, stopped.returncode)
            self.assertTrue(signal.is_file())
        self.assertFalse(demo.ACTIVE.exists())


if __name__ == "__main__":
    unittest.main()
