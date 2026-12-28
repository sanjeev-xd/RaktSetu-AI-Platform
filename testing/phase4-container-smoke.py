"""Build both images with a local Linux Docker engine. No credentials or host ports needed."""
from pathlib import Path
import os
import secrets
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[1]
CHECK = """
import json, os, time
from urllib.error import HTTPError
from urllib.request import Request, urlopen

def check(path, code, *, authenticated=False, body=None):
    headers = {"Content-Type": "application/json"}
    if authenticated:
        headers["X-Service-Token"] = os.environ["RAKTSETU_AI_SERVICE_TOKEN"]
    req = Request("http://127.0.0.1:18091"+path, data=body, headers=headers)
    try:
        response = urlopen(req, timeout=4)
    except HTTPError as exc:
        response = exc
    with response:
        if response.status != code:
            raise RuntimeError(path + " unexpected HTTP status " + str(response.status))
        if code == 200:
            return json.load(response)

for attempt in range(30):
    try:
        check("/healthz", 200)
        break
    except OSError:
        if attempt == 29:
            raise
        time.sleep(1)
for path in ("/docs","/openapi.json","/redoc"):
    check(path,404)
check("/api/v1/readyz",401)
ready = check("/api/v1/readyz",200,authenticated=True)
if ready != dict(fixture_ready=True,fixture="synthetic-v1",is_synthetic=True,
                 model_activated=False,production_ready=False):
    raise RuntimeError("Unsafe readiness")
body = json.dumps(dict(fixture="synthetic-v1",is_synthetic=True,
                       real_training_eligible=False,production_ready=False)).encode()
for path in ("shortage/assess","inventory/assess","donors/recommend"):
    data = check("/api/v1/"+path,200,authenticated=True,body=body)
    if not data["assessments"] or data["is_synthetic"] is not True or data["production_ready"] is not False:
        raise RuntimeError("Unexpected fixture")
if check("/v1/model-info",200,authenticated=True)["readiness"] != "MODEL_NOT_READY":
    raise RuntimeError("Unexpected model activation")
"""


def docker(*args, env=None, check=True):
    return subprocess.run(["docker", *args], cwd=ROOT, check=check, env=env)


def main():
    # Older Docker clients skip nested packages with recursive exceptions alone.
    for directory, source, extension in (("backend", "src/main/java", "java"),
                                          ("ai-service", "app", "py")):
        context = ROOT / directory
        rules = (context / ".dockerignore").read_text().splitlines()
        required = {"!" + path.parent.relative_to(context).as_posix() + "/*." + extension
                    for path in (context / source).rglob("*." + extension)}
        if not required or required.difference(rules):
            raise RuntimeError(f"Check {directory}/.dockerignore packages: {sorted(required.difference(rules))}")
    key = uuid.uuid4().hex[:12]
    api, ai = ("raktsetu-" + service + ":" + key for service in ("api", "ai"))
    for tag, directory in ((api, "backend"), (ai, "ai-service")):
        docker("build", "--tag", tag, directory)
        docker("run", "--rm", "--network=none", "--entrypoint", "/bin/sh",
               tag, "-ec", 'test "$(id -u)" = 10001')
    docker("run", "--rm", "--network=none", "--entrypoint", "/bin/sh", api, "-ec",
           'test -r app.jar && test -x ./start.sh && sh -n ./start.sh && '
           'fc-list :lang=hi | grep -q Devanagari && java -version')
    for tag in (api, ai):
        failed = docker("run", "--rm", "--network=none", tag, check=False)
        if failed.returncode != 1:
            raise RuntimeError("Expected a configuration failure without credentials")
    name = "rs-ai-smoke-" + key
    docker("run", "--detach", "--network=none", "--name", name,
           "-e", "PORT=18091", "-e", "RAKTSETU_AI_SERVICE_TOKEN", ai,
           env=os.environ | {"RAKTSETU_AI_SERVICE_TOKEN": secrets.token_urlsafe(32)})
    try:
        docker("exec", name, "/service/.venv/bin/python", "-c", CHECK)
    finally:
        docker("stop", "--time", "15", name)
        docker("rm", name)
    print("PASS image smoke checks. Local image tags:", api, ai)


if __name__ == "__main__":
    main()
