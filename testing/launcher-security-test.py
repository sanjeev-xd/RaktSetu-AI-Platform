"""Targeted Windows launcher security checks without starting any database server."""
import importlib.util
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from unittest import TestCase, main, mock
import warnings


SCRIPT = Path(__file__).resolve().parents[1] / "backend/scripts/raktsetu_init_security.py"
spec = importlib.util.spec_from_file_location("init_security", SCRIPT)
security = importlib.util.module_from_spec(spec)
spec.loader.exec_module(security)


class LauncherSecurityTest(TestCase):
    def test_redirected_stdin_fails_without_prompt(self):
        with mock.patch.object(security.sys.stdin, "isatty", return_value=False):
            with mock.patch.object(security.getpass, "getpass") as prompt:
                with self.assertRaisesRegex(RuntimeError, "interactive terminal"):
                    security.read_hidden_password("Input")
                prompt.assert_not_called()

    def test_getpass_echo_fallback_is_rejected_before_input(self):
        def fallback(prompt):
            warnings.warn("fallback simulated", security.getpass.GetPassWarning)
            self.fail("The fallback continued after announcing insecure input")

        with mock.patch.object(security.sys.stdin, "isatty", return_value=True):
            with mock.patch.object(security.getpass, "getpass", side_effect=fallback):
                with self.assertRaisesRegex(RuntimeError, "Hidden password entry is unavailable"):
                    security.read_hidden_password("Input")

    def test_file_has_protected_acl_and_is_removed_on_success(self):
        with TemporaryDirectory() as scratch:
            with security.initdb_password_file(Path(scratch), "fixture-only") as path:
                acl = subprocess.check_output(
                    ["pwsh.exe", "-NoProfile", "-Command",
                     "(Get-Acl -LiteralPath $env:RAKTSETU_ACL_TEST_PATH).Sddl"],
                    env=os.environ | {"RAKTSETU_ACL_TEST_PATH": str(path)}, text=True,
                ).strip()
                self.assertIn("D:P", acl)
                principals = re.findall(r"\(A;;FA;;;([^)]+)\)", acl)
                sid = re.search(r"S-1-(?:[0-9]+-)*[0-9]+", subprocess.check_output(
                    ["whoami.exe", "/user", "/fo", "csv", "/nh"], text=True)).group()
                self.assertEqual(set(principals), {sid, "SY"})
                self.assertEqual(acl.count("("), 2)
                self.assertEqual(path.read_bytes(), b"fixture-only\n")
            self.assertFalse(path.exists())

    def test_file_is_removed_on_failure_and_interrupt(self):
        with TemporaryDirectory() as scratch:
            for error in (RuntimeError, KeyboardInterrupt):
                with self.subTest(error=error):
                    with self.assertRaises(error):
                        with security.initdb_password_file(Path(scratch), "fixture-only") as path:
                            raise error()
                    self.assertFalse(path.exists())

    def test_cleanup_removes_known_stale_files_and_preserves_other_paths(self):
        with TemporaryDirectory() as scratch:
            directory = Path(scratch)
            stale = directory / ("init-" + "a" * 32)
            partial = directory / (".init-" + "b" * 32 + "." + "c" * 32 + ".new")
            unrelated = directory / "init-documentation.txt"
            for path in (stale, partial, unrelated):
                path.touch()
            security.remove_stale_password_files(directory)
            self.assertFalse(stale.exists())
            self.assertFalse(partial.exists())
            self.assertTrue(unrelated.exists())

    def test_cleanup_cannot_enter_active_credential_directory(self):
        with TemporaryDirectory() as scratch:
            directory = Path(scratch)
            with security.initdb_password_file(directory, "fixture-only") as path:
                with self.assertRaisesRegex(RuntimeError, "Another PostgreSQL initialization"):
                    security.remove_stale_password_files(directory)
                self.assertTrue(path.exists())

    def test_stale_cleanup_refuses_to_remove_a_directory_named_like_a_credential(self):
        with TemporaryDirectory() as scratch:
            directory = Path(scratch)
            unexpected = directory / ("init-" + "a" * 32)
            unexpected.mkdir()
            with self.assertRaisesRegex(RuntimeError, "Unexpected credential artifact"):
                security.remove_stale_password_files(directory)
            self.assertTrue(unexpected.is_dir())


if __name__ == "__main__":
    main(verbosity=2)
