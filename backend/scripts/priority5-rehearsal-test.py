"""Regression checks for Priority 5 runner configuration and continuation."""
import base64
from contextlib import ExitStack
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location(
    "priority5", Path(__file__).with_name("priority5-rehearsal.py"))
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)


class AssistanceRehearsalTests(unittest.TestCase):
    def test_backend_has_phase_f_feature_switch_and_separate_keys(self):
        with tempfile.TemporaryDirectory() as folder:
            workspace = Path(folder)
            (workspace / "target").mkdir()
            (workspace / "target/backend.jar").touch()
            launched = []

            def service(stack, command, cwd, env, probe, *args):
                launched.append((command[0], dict(env)))

            with patch.object(runner.p4, "service", side_effect=service), \
                 patch.object(runner.p4, "maven"), patch.object(runner.subprocess, "run"), \
                 patch.object(runner, "preflight_assistance") as probe, ExitStack() as stack:
                runner.start_stack(stack, workspace, "raktsetu_p5_" + "0" * 32,
                                   "synthetic-runtime-password", "synthetic-service-token")
            python, backend, frontend = [env for _, env in launched]
            properties = json.loads(backend["SPRING_APPLICATION_JSON"])
            self.assertEqual({"enabled": True, "tracking-days": 30, "tracking-version": 1},
                             properties["app"]["assistance"])
            encryption = base64.b64decode(backend["APP_ASSISTANCE_CONTACT_KEY"], validate=True)
            version, value = backend["APP_ASSISTANCE_TRACKING_KEYS"].split(":", 1)
            tracking = base64.b64decode(value, validate=True)
            signing = base64.b64decode(backend["JWT_SECRET_BASE64"], validate=True)
            self.assertEqual(("1", 32, 32, 48), (version, len(encryption), len(tracking), len(signing)))
            self.assertEqual(3, len({encryption, tracking, signing}))
            for env in (python, frontend):
                self.assertNotIn("APP_ASSISTANCE_CONTACT_KEY", env)
                self.assertNotIn("APP_ASSISTANCE_TRACKING_KEYS", env)
                self.assertNotIn("DB_PASSWORD", env)
            probe.assert_called_once()

    def test_readiness_probes_without_writes_and_preserves_failure(self):
        with patch.object(runner, "api", side_effect=RuntimeError("expected 200, got 503")) as request:
            with self.assertRaisesRegex(RuntimeError, "before fixture writes.*503"):
                runner.preflight_assistance("http://127.0.0.1:12345")
            request.assert_called_once_with(
                "http://127.0.0.1:12345", "GET", "/public/blood-assistance/hospitals?search=Priority5Readiness", 200)

    def test_resume_refuses_previous_assistance_writes(self):
        with patch.object(runner.p4, "sql", return_value=["3|1|1|1|1|1|1|0"]) as sql:
            with self.assertRaisesRegex(RuntimeError, "resume refused"):
                runner.verify_resume_fixtures("raktsetu_p5_" + "0" * 32, "synthetic-admin-password")
            self.assertIn("BEGIN READ ONLY", sql.call_args.args[-1])

    def test_consolidated_evidence_reconciles_existing_workspaces(self):
        prior = runner.consolidate_evidence()
        self.assertEqual(54, prior["previous_postgresql_live"])
        self.assertEqual(8, len(prior["previous_e2e"]))
        self.assertEqual(5, len(prior["public_browser"]))

    def test_report_does_not_pass_with_missing_cases(self):
        with tempfile.TemporaryDirectory() as folder:
            workspace = Path(folder)
            self.assertFalse(runner.final_report(workspace, {}, {"credential_free": "passed"}))
            result = json.loads((workspace / "priority5-consolidated-report.json").read_text())
            self.assertIn("P5-AI-01", result["missing_automated_cases"])
            self.assertIsNone(result["isolation"])
            self.assertEqual("review_required", result["acceptance"])

    def test_approved_performance_limits_fail_closed(self):
        with tempfile.TemporaryDirectory() as folder:
            workspace = Path(folder)
            self.assertFalse(runner.grade_closure_performance(workspace)["passed"])
            latency = workspace / "priority5-closure-performance.json"
            plan = workspace / "priority5-query-plan-summary.json"
            rows = {path: {"warm_samples": 30, "http_errors": 0, "warm_p95_ms": ceiling,
                           "fresh_connection_ms": 500}
                    for path, ceiling in (("/health", 100), ("/admin/dashboard", 150),
                                          ("/admin/ai/intelligence/capabilities", 150))}
            latency.write_text(json.dumps(rows))
            plan.write_text(json.dumps({"Planning Time": 60, "Execution Time": 40}))
            self.assertTrue(runner.grade_closure_performance(workspace)["passed"])
            for field, value in (("warm_samples", 29), ("http_errors", 1),
                                 ("warm_p95_ms", 100.01), ("fresh_connection_ms", 500.01)):
                with self.subTest(field=field):
                    latency.write_text(json.dumps({**rows, "/health": {**rows["/health"], field: value}}))
                    self.assertFalse(runner.grade_closure_performance(workspace)["passed"])
            latency.write_text(json.dumps(rows))
            plan.write_text(json.dumps({"Planning Time": 60, "Execution Time": 40.01}))
            self.assertFalse(runner.grade_closure_performance(workspace)["passed"])

    def test_targeted_closure_reuses_only_the_five_verified_cases(self):
        saved = runner.ROOT / "target/phase-g-pg-ea67e5d689ff4d978e97ca0ec9dfa6b9"
        retained = runner.closure_retest_evidence(saved, runner.closure_evidence())
        self.assertEqual(runner.CLOSURE_RETAINED_CASES, {row["case"] for row in retained["cases"]})
        self.assertTrue(retained["performance"]["passed"])
        with tempfile.TemporaryDirectory() as folder:
            result = runner.closure_receipt(Path(folder), None, retained)
            self.assertEqual(runner.CLOSURE_RETEST_CASES, set(result["missing"]))
            self.assertTrue(result["performance"]["passed"])

    def test_latest_closure_retains_seven_passes_and_only_retests_two(self):
        saved = runner.ROOT / "target/phase-g-pg-4a62b205c4194749b879e979729c5647"
        retained = runner.closure_retest_evidence(saved, runner.closure_evidence())
        self.assertEqual(7, len(retained["cases"]))
        self.assertEqual({"P5-CLOSE-ASSIST", "P5-CLOSE-GOV"}, retained["pending"])
        self.assertTrue(retained["performance"]["passed"])

    def test_coverage_fixture_uses_normalized_city_and_preserves_explicit_sources(self):
        spec = importlib.util.spec_from_file_location("closure", Path(__file__).with_name("priority5-closure-browser.py"))
        closure = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(closure)
        for source in ("BLOOD_REQUESTS_V1", "DEMAND_SNAPSHOTS_V1"):
            body = closure.coverage_submission("0123abcd", source)
            self.assertEqual("0123ABCD", body["cityKey"])
            self.assertEqual(source, body["aggregationSourceVersion"])
            self.assertEqual("CITY", body["coverageScope"])
            self.assertEqual(0, body["expectedCurrentSequence"])

    def test_resume_accepts_exact_verified_fixture_shape(self):
        with patch.object(runner.p4, "sql", return_value=["3|1|1|1|1|1|0|0"]):
            runner.verify_resume_fixtures("raktsetu_p5_" + "0" * 32, "synthetic-admin-password")


if __name__ == "__main__":
    unittest.main()
