"""Run the Java contract against a disposable local fixture server."""
import os
from pathlib import Path
import secrets
import socket
import subprocess
import threading

import uvicorn
from app.fixture_api import create_app


def main():
    token = secrets.token_urlsafe(32)
    os.environ["RAKTSETU_AI_SERVICE_TOKEN"] = token
    backend = Path(__file__).resolve().parents[1] / "backend"
    wrapper = backend / ("mvnw.cmd" if os.name == "nt" else "mvnw")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = str(sock.getsockname()[1])
        server = uvicorn.Server(uvicorn.Config(create_app(pilot=True), access_log=False))
        thread = threading.Thread(target=server.run, kwargs={"sockets": [sock]}, daemon=True)
        thread.start()
        try:
            env = dict(os.environ, PILOT_FIXTURE_PORT=port, PILOT_FIXTURE_TOKEN=token)
            del env["RAKTSETU_AI_SERVICE_TOKEN"]
            subprocess.run([str(wrapper), "-o", "-Dtest=PilotAiTransportTest", "test"],
                           cwd=backend, env=env, check=True, timeout=240)
        finally:
            server.should_exit = True
            thread.join(timeout=10)


if __name__ == "__main__":
    main()
