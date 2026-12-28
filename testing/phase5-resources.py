"""Linux Docker only. Disposable internal network, no published ports or external DB settings."""
import base64, json, os, secrets, subprocess, sys, tempfile, time, uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import build_opener, ProxyHandler, Request
from urllib.error import HTTPError

root = Path(__file__).resolve().parents[1]
cloud = root / "database/cloud"
api_image, ai_image = sys.argv[1:3]
extended = "--lifecycle" in sys.argv
if not __debug__:
    raise RuntimeError("Assertions must be enabled")
net = "rs5-" + secrets.token_hex(5)
pg, api, ai = (net + suffix for suffix in ("pg", "api", "ai"))
containers = []
started = {}
cpu = "1" if "--functional" in sys.argv else "0.1"
print("Local test CPU per service",cpu)
limits = f"--cpus={cpu} --memory=512000000 --memory-swap=512000000".split()
token = secrets.token_urlsafe(36)
password = secrets.token_hex(24)
donor_password = secrets.token_hex(24)
key = lambda: base64.b64encode(os.urandom(32)).decode()


def docker(*args, data=None, env=None):
    return subprocess.check_output(["docker", *args], input=data, text=True,
                                   env=os.environ | (env or {})).strip()


def start(name, image, env, *extra, command=()):
    flags = [flag for var in env for flag in ("-e", var)]
    docker("run", "-d", "--name", name, "--network", net, *flags, *extra, image, *command, env=env)
    containers.append(name)
    started[name] = time.monotonic()
    return docker("inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", name)


def sql(script):
    return docker("exec", "-i", pg, "psql", "-XAtq", "-v", "ON_ERROR_STOP=1",
                  "-U", "postgres", "-d", "raktsetu_demo", data=script)


def stats(name, label):
    pid = docker("inspect", "-f", "{{.State.Pid}}", name)
    path = Path("/sys/fs/cgroup") / Path(f"/proc/{pid}/cgroup").read_text().strip().split("::")[1].lstrip("/")
    read = lambda f: (path / f).read_text().strip()
    assert read("cpu.max") == f"{int(float(cpu)*100000)} 100000" and read("memory.max") == "512000000"
    assert read("memory.swap.max") == "0" and "oom_kill 0" in read("memory.events")
    print(label, "current/peak MB", *(round(int(read(f))/1e6, 2) for f in ("memory.current", "memory.peak")), flush=True)


def request(url, headers=None, payload=None, method=None):
    origin = "https://ui.example.invalid"
    browser = ":18091/api/" in url and "/api/v1/" not in url
    req = Request(url, headers=({"Origin": origin} if browser else {}) | (headers or {}),
                  data=payload, method=method)
    with build_opener(ProxyHandler({})).open(req, timeout=90) as res:
        if browser:
            assert res.headers.get_all("Access-Control-Allow-Origin") == [origin]
        if method == "OPTIONS":
            allowed = res.headers["Access-Control-Allow-Headers"].lower().replace(" ", "").split(",")
            assert {"authorization","content-type","idempotency-key"} <= set(allowed)
            assert "POST" in res.headers["Access-Control-Allow-Methods"]
        return res.read()


def ready(url, name, before=None):
    if before is None:
        before = started[name]
    for step in range(600):
        try:
            request(url)
            print(name, "ready seconds", round(time.monotonic()-before, 2))
            stats(name, "startup")
            return
        except OSError:
            if docker("inspect", "-f", "{{.State.Running}}", name) != "true":
                raise RuntimeError(name + " stopped")
            time.sleep(1)
    raise TimeoutError(name)


def database(folder):
    crt = str(Path(folder)/"ca.pem")
    subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1",
                    "-subj","/CN="+pg,"-addext","subjectAltName=DNS:"+pg,
                    "-keyout",folder+"/key","-out",crt],check=True,stderr=subprocess.DEVNULL)
    os.chmod(crt, 0o644)
    start(pg, "postgres:18-alpine", dict(POSTGRES_DB="raktsetu_demo", POSTGRES_PASSWORD=secrets.token_hex(24),
          POSTGRES_INITDB_ARGS="--encoding=UTF8 --locale=C"), "--tmpfs", "/var/lib/postgresql")
    for _ in range(90):
        if docker("exec",pg,"sh","-c","pg_isready -h 127.0.0.1 -U postgres || true").endswith("accepting connections"):
            break
        time.sleep(1)
    docker("cp", folder+"/key",pg+":/tmp/key")
    docker("cp", crt,pg+":/tmp/crt")
    docker("exec",pg,"chown","postgres","/tmp/key")
    sql("ALTER SYSTEM SET ssl_cert_file='/tmp/crt'; ALTER SYSTEM SET ssl_key_file='/tmp/key'; ALTER SYSTEM SET ssl=on; SELECT pg_reload_conf();")
    sql((cloud/"provision.sql").read_text())
    sql("SET ROLE raktsetu_migrator;\n"+subprocess.check_output([sys.executable,str(cloud/"migrate.py")],text=True))
    sql(f"ALTER ROLE raktsetu_persistent_app PASSWORD '{password}';")
    u,h,d,hp,r,c,e = [str(uuid.uuid4()) for _ in range(7)]
    sql(f"""
    BEGIN;
    SET LOCAL TIME ZONE 'Asia/Kolkata';
    INSERT INTO users(enabled,verified,created_at,updated_at,id,phone,role,password_hash,name,email) VALUES
    (true,true,now(),now(),'{u}','0000000001','DONOR',crypt('{donor_password}',gen_salt('bf',10)),'Demo Donor','donor@example.invalid'),
    (true,true,now(),now(),'{h}','0000000002','HOSPITAL',crypt('{donor_password}',gen_salt('bf',10)),'Demo Hospital','hospital@example.invalid'),
    (true,true,now(),now(),gen_random_uuid(),'0000000003','BLOOD_BANK',crypt('{donor_password}',gen_salt('bf',10)),'Demo Bank','blood_bank@example.invalid'),
    (true,true,now(),now(),gen_random_uuid(),'0000000000','ADMIN',crypt('{donor_password}',gen_salt('bf',10)),'Demo Administrator','admin@example.invalid');
    INSERT INTO blood_bank_profiles(id,user_id,name,registration_number,registration_number_normalized,
        city,address,latitude,longitude,verified,verification_status,verified_at,created_at,updated_at)
    SELECT gen_random_uuid(),id,'Demo Bank','DEMOB01','DEMOB01','Demo City','Demo Site',
        0,0,true,'APPROVED',now(),now(),now() FROM users WHERE role='BLOOD_BANK';
    INSERT INTO donor_profiles VALUES ('1990-01-01',0,0,true,now(),0,now(),'{d}','{u}','AVAILABLE','A_POSITIVE','APPROVED','Demo',null,null);
    INSERT INTO hospital_profiles VALUES (0,0,true,now(),now(),now(),'{hp}','{h}','APPROVED','TEST','TEST','Demo','Demo','Synthetic',null);
    INSERT INTO blood_requests VALUES (0,0,1,null,now(),now(),now(),0,'RS0000000001','{hp}','{r}','A_POSITIVE','RBC','FULFILLED','ROUTINE','Demo','Demo');
    INSERT INTO donor_contact_requests VALUES (false,now()-interval '91 days',now()-interval '92 days',now()-interval '91 days',now(),0,'{r}','{d}','{c}','COMPLETED');
    INSERT INTO donor_profile_donation_dates VALUES (current_date-91,'{d}');
    INSERT INTO donor_reward_events VALUES ('{e}','{d}','{c}','{h}','CERTIFICATE','TEST',0,current_date-91,now()-interval '91 days',null,'परीक्षण दाता • Demo','Synthetic Hospital');
    COMMIT;
    """)
    return crt,e


def run(folder):
    crt,event = database(folder)
    env = dict(PORT="18091",RAKTSETU_AI_SERVICE_TOKEN=token)
    extra = []
    if extended:
        edge = net+"edge"
        subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1",
            "-subj","/CN=ai.example.invalid","-addext","subjectAltName=DNS:ai.example.invalid,DNS:api.example.invalid,DNS:ui.example.invalid",
            "-keyout",folder+"/edge.key","-out",folder+"/edge.crt"],check=True,stderr=subprocess.DEVNULL)
        docker("run","--rm","--network","none","--user","0","--entrypoint","keytool","-v",folder+":/work",
               api_image,"-importcert","-noprompt","-alias","edge","-keystore","/work/trust",
               "-file","/work/edge.crt","-storepass","changeit")
        os.chmod(folder+"/trust",0o644)
        extra = ["-v",folder+"/trust:/trust:ro"]
        start(edge,"python:3.14-slim",dict(API=api,AI=ai),"--network-alias","ai.example.invalid",
              "--network-alias","ui.example.invalid","--network-alias","api.example.invalid",
              "-v",folder+"/edge.key:/key:ro","-v",folder+"/edge.crt:/crt:ro",
              "-v",str(root/"testing/phase8-edge.py")+":/edge.py:ro",
              "-v",str(root/"dist")+":/site:ro",command=("python","/edge.py"))
        env.update(JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=/trust -Djavax.net.ssl.trustStorePassword=changeit",
                   RAKTSETU_AI_SERVICE_CONNECTTIMEOUT="10s",RAKTSETU_AI_SERVICE_READTIMEOUT="15s",
                   APP_REWARDS_REMINDERSENABLED="true",APP_REWARDS_REMINDERDAYS="3")
    url = "http://"+start(api,api_image,env | dict(DB_USERNAME="raktsetu_persistent_app",
        DB_PASSWORD=password, DB_URL=f"jdbc:postgresql://{pg}/raktsetu_demo", NEON_CA_FILE="/ca.pem",
        JWT_SECRET_BASE64=key(), APP_ASSISTANCE_CONTACT_KEY=key(), APP_ASSISTANCE_TRACKING_KEYS="1:"+key(),
        APP_CORS_ALLOWED_ORIGINS="https://ui.example.invalid", RAKTSETU_AI_SERVICE_BASEURL="https://ai.example.invalid"),
        *limits,*extra,"-v",crt+":/ca.pem:ro")+":18091/api"
    aiurl = "http://"+start(ai,ai_image,env,*limits)+":18091"
    ready(aiurl+"/healthz",ai)
    headers = {"X-Service-Token":token,"Content-Type":"application/json"}
    body = json.dumps(dict(fixture="synthetic-v1",is_synthetic=True,real_training_eligible=False,production_ready=False)).encode()
    def assess(i):
        path = ("shortage/assess","inventory/assess","donors/recommend")[i%3]
        result = json.loads(request(aiurl+"/api/v1/"+path,headers,body))
        assert result["is_synthetic"] and not result["production_ready"] and result["assessments"]
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(assess,range(60)))
    stats(ai,"AI 60 assessments")
    ready(url+"/health",api)
    preflight = {"Access-Control-Request-Method":"POST",
                 "Access-Control-Request-Headers":"authorization,content-type,idempotency-key"}
    request(url+"/auth/login", preflight, method="OPTIONS")
    try:
        request(url+"/auth/login", preflight | {"Origin":"https://ui.example.invalid.attacker.invalid"}, method="OPTIONS")
        raise AssertionError("Foreign origin accepted")
    except HTTPError as e:
        assert e.code == 403 and not e.headers.get("Access-Control-Allow-Origin")
    print("CORS preflight and foreign origin rejection passed")
    login = json.loads(request(url+"/auth/login",{"Content-Type":"application/json"},
                       json.dumps(dict(email="donor@example.invalid",password=donor_password)).encode()))
    def pdf(i):
        blob = request(url+"/donors/me/rewards/certificates/"+event+"/pdf",
                       {"Authorization":"Bearer "+login["accessToken"]})
        assert blob.startswith(b"%PDF-") and blob.rstrip().endswith(b"%%EOF") and len(blob)>10000
        if i==0:
            Path("synthetic-phase5.pdf").write_bytes(blob)
        return len(blob)
    print("serial PDF bytes", [pdf(i) for i in range(4)])
    stats(api,"serial")
    with ThreadPoolExecutor(4) as pool:
        print("parallel PDF bytes", list(pool.map(pdf,range(1,9))))
    stats(api,"parallel")
    sessions = " FROM pg_stat_activity a JOIN pg_stat_ssl s USING(pid) WHERE usename='raktsetu_persistent_app' AND ssl"
    killed = sql("SELECT pg_terminate_backend(pid)"+sessions).splitlines()
    assert killed and all(x=="t" for x in killed)
    time.sleep(2)
    print("reconnected PDF bytes", pdf(1))
    assert int(sql("SELECT count(*)"+sessions))>0
    stats(api,"reconnect")
    stats(ai,"final AI")
    if extended:
        from phase8_lifecycle import rehearse
        rehearse(docker, sql, edge, api, ai, pg, donor_password, url, ready, stats, pdf)


docker("network","create","--internal",net)
try:
    with tempfile.TemporaryDirectory() as folder:
        run(folder)
except Exception:
    if api in containers:
        logs = docker("logs",api,"--tail","100")
        print("Startup failure types", [line.split()[2].split(":")[0] for line in logs.splitlines()
                                        if line.startswith("Caused by: ") and len(line.split()) > 2])
    raise
finally:
    for name in reversed(containers):
        docker("rm","-fv",name)
    docker("network","rm",net)
