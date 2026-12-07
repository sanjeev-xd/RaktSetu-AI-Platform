"""Verify Persistent Mode in an isolated Windows test home, without touching real databases."""
from contextlib import ExitStack
import importlib.util
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("persistent", ROOT / "backend/scripts/raktsetu-persistent.py")
persistent = importlib.util.module_from_spec(spec)
spec.loader.exec_module(persistent)
tools = persistent.tools


def browser(base, web, workspace, password, stage):
    edge = Path(os.environ["ProgramFiles(x86)"]) / "Microsoft/Edge/Application/msedge.exe"
    with ExitStack() as stack:
        port = tools.port()
        driver = tools.start(stack, workspace, "edge", [edge, "--headless=new", "--no-first-run",
                             "--disable-background-networking", "--no-default-browser-check",
                             f"--remote-debugging-port={port}", f"--user-data-dir={workspace / 'edge-profile'}",
                             "about:blank"], ROOT, tools.local_env())
        address = f"http://127.0.0.1:{port}"
        tools.wait_for(driver, lambda: tools.http_ok(address + "/json/list"), "Edge DevTools did not start.")
        subprocess.run(["node", ROOT / "testing/fresh-feature-browser.mjs"], text=True, timeout=200, check=True,
                       input=json.dumps({"address": address, "web": web, "base": base,
                                         "password": password, "accounts": {"admin": "local-admin@persistent.example"},
                                         "persistentStage": stage}))


def snapshot(sql):
    return sql("""SELECT count(*) FROM public.users;
SELECT count(*) FROM public.users WHERE role='ADMIN';
SELECT count(*) FROM public.donor_profiles WHERE verification_status='APPROVED';
SELECT count(*) FROM public.hospital_profiles WHERE verified;
SELECT count(*) FROM public.blood_bank_profiles WHERE verified;
SELECT count(*) FROM public.blood_bank_inventory;
SELECT count(*) FROM public.blood_requests;
SELECT count(*) FROM public.blood_bank_donation_intake;
SELECT count(*) FROM public.user_notifications;
SELECT count(*) FROM public.admin_audit_logs;
SELECT count(*) FROM public.ai_models;
SELECT count(*) FROM raktsetu_meta.initial_setup;
""").splitlines()


def stopped(home, processes):
    assert all(process.poll() is not None for process in processes)
    assert not (home / "postgres/postmaster.pid").exists()
    for port in persistent.configuration(home)["ports"]:
        with socket.socket() as probe:
            probe.settimeout(1)
            assert probe.connect_ex(("127.0.0.1", port)) != 0


def main():
    workspace = Path(tempfile.mkdtemp(prefix="raktsetu-persistent-e2e-"))
    home = workspace / "instance"
    password = secrets.token_urlsafe(24)
    calls = []

    def credentials():
        calls.append(True)
        return "local-admin@persistent.example", "+910000000041", password

    with persistent.running(home, credentials) as (base, web, logs, sql, processes, marker, session):
        assert snapshot(sql) == ["1", "1", "0", "0", "0", "0", "0", "0", "0", "0", "0", "1"]
        browser(base, web, logs, password, "create")
        before = snapshot(sql)
        assert before[:8] == ["4", "1", "1", "1", "1", "1", "1", "1"], before
        assert int(before[8]) > 0 and int(before[9]) > 0 and before[10:] == ["0", "1"]
        credentials_before = sql("SELECT id, email, password_hash FROM public.users ORDER BY email;")
        identities_before = sql("SELECT id FROM public.blood_requests; SELECT id FROM public.blood_bank_inventory;")
        signalled = threading.Thread(target=persistent.request_stop, args=(home,))
        signalled.start()
        deadline = time.monotonic() + 10
        while not marker.exists() and time.monotonic() < deadline:
            time.sleep(.05)
        assert marker.read_text() == session
    signalled.join(timeout=20)
    assert not signalled.is_alive()
    stopped(home, processes)
    persistent.atomic(home / "session.json", b'{"session":"stale-test"}')
    with persistent.running(home, credentials) as (base, web, logs, sql, processes, _, _):
        assert calls == [True]
        assert snapshot(sql) == before
        assert sql("SELECT id, email, password_hash FROM public.users ORDER BY email;") == credentials_before
        assert sql("SELECT id FROM public.blood_requests; SELECT id FROM public.blood_bank_inventory;") == identities_before
        browser(base, web, logs, password, "restart")
    stopped(home, processes)

    backup = workspace / "backup"
    restored = workspace / "restored"
    persistent.offline_copy(home, backup)
    persistent.offline_copy(restored, backup, restore=True)
    with persistent.running(restored, credentials) as (_, _, _, sql, processes, _, _):
        assert snapshot(sql) == before and calls == [True]
        assert sql("SELECT id, email, password_hash FROM public.users ORDER BY email;") == credentials_before
    stopped(restored, processes)
    print("Persistent PostgreSQL restart, unchanged accounts and credentials, stale recovery, backup and restore passed.")


if __name__ == "__main__":
    main()
