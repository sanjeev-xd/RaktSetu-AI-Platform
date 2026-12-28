"""Extended checks for phase5-resources.py --lifecycle. Only generated test identities."""
import json
import secrets
import time

CLIENT = """
import http.client,json,ssl,sys
host,method,path,headers,body=json.load(sys.stdin)
client=http.client.HTTPSConnection(host,context=ssl.create_default_context(cafile='/crt'),timeout=90)
client.request(method,path,body,headers)
res=client.getresponse()
print(json.dumps([res.status,res.getheader('Access-Control-Allow-Origin'),res.read().decode()]))
"""


def rehearse(docker, sql, edge, api, ai, pg, password, url, ready, stats, pdf):
    origin = "https://ui.example.invalid"
    tokens = {}
    def call(path, who=None, body=None, method=None, expected=(200,), headers=None, host="api"):
        h = {"Origin":origin, **(headers or {})}
        if who:
            h["Authorization"] = "Bearer "+tokens[who]
        if body is not None:
            h["Content-Type"] = "application/json"
        args = [host+".example.invalid", method or ("POST" if body is not None else "GET"),
                ("/api" if host=="api" else "")+path, h, json.dumps(body) if body is not None else None]
        status, cors, payload = json.loads(docker("exec","-i",edge,"python","-c",CLIENT,data=json.dumps(args)))
        assert status in expected, (path,status)
        if host=="api" and status < 400:
            assert cors==origin
        if host=="ui":
            return payload
        return json.loads(payload) if payload and status < 400 else None

    html = call("/app/models",host="ui")
    assert "Synthetic demo only" in html and "Content-Security-Policy" in html and "https://api.example.invalid" in html
    call("/api/v1/readyz",host="ai",expected=(401,))
    call("/docs",host="ai",expected=(404,))
    call("/auth/login",body=dict(email="donor@example.invalid",password="wrong-password"),expected=(401,))
    form = dict(name="Demo Donor",email="demo1234@example.invalid",phone="0000001234",password=secrets.token_urlsafe(20),role="DONOR")
    for changed in [dict(email="other@example.invalid"),dict(phone="9999999999"),dict(name="Other Person")]:
        call("/auth/register",body=form|changed,expected=(400,))
    call("/auth/register",body=form|dict(role="ADMIN"),expected=(403,))
    call("/auth/register",body=form,expected=(200,201))
    for who in ("donor","admin","hospital","blood_bank"):
        user=call("/auth/login",body=dict(email=who+"@example.invalid",password=password))
        assert user["role"]==who.upper()
        tokens[who]=user["accessToken"]
        call("/auth/me",who)
    call("/admin/dashboard","donor",expected=(403,))
    call("/admin/users","admin")
    call("/donors/me/rewards","donor")
    call("/blood-banks/me","blood_bank")
    call("/hospitals/me","hospital")
    preferences="/users/me/notification-preferences"
    snapshot=call(preferences,"donor")
    call(preferences,"donor",dict(expectedRevision=snapshot["revision"],
         changes=[dict(channel="IN_APP",category="ELIGIBILITY_REMINDERS",enabled=True)]),"PUT")
    print("PASS HTTPS, demo validation, failed login, admin protection and four roles")
    base="/admin/ai/intelligence"
    def ai_state(state):
        for _ in range(8):
            info=call(base+"/status","admin")
            if info["state"]==state:
                return
            time.sleep(2)
        raise AssertionError(("AI status",info["state"]))
    ai_state("ready")
    for path in ("shortage/assess","inventory/assess","donors/recommend"):
        result=call(base+"/"+path,"admin",method="POST")
        assert result["synthetic"] and not result["productionReady"] and result["data"]["assessments"]
    docker("stop","-t","12",ai)
    ai_state("unavailable")
    call("/auth/me","donor")
    docker("start",ai)
    for _ in range(90):
        if docker("exec",ai,"/service/.venv/bin/python","-c",
                  "import socket;print(socket.socket().connect_ex(('127.0.0.1',18091)))")=="0":
            break
        time.sleep(2)
    ai_state("ready")
    print("PASS AI isolation, outage, recovery and authenticated synthetic assessments")
    hospital="/hospitals/me/blood-assistance"
    public="/public/blood-assistance"
    call(hospital+"/participation","hospital",dict(participating=True),"PUT")
    hid=sql("SELECT id FROM hospital_profiles LIMIT 1")
    data=dict(hospitalId=hid,representativeName="Demo Contact",callbackNumber="0000001234",
              bloodGroup="A_POSITIVE",component="RBC",units=1,reportedUrgency="ROUTINE")
    header={"Idempotency-Key":secrets.token_urlsafe(32)}
    call(public+"/requests",body=data|dict(representativeName="Other Person"),headers=header,expected=(400,))
    first=call(public+"/requests",body=data,headers=header,expected=(201,))
    second=call(public+"/requests",body=data,headers=header)
    assert second["replay"] and first["trackingCredential"]==second["trackingCredential"]
    call(public+"/requests",body=data|dict(units=2),headers=header,expected=(409,))
    rid=sql("SELECT id FROM public_blood_assistance_requests")
    def verify():
        assert sql("SELECT count(*) FROM public_blood_assistance_requests")=="1"
        assert call(public+"/tracking",body={"credential":first["trackingCredential"]})["state"]=="PENDING_VERIFICATION"
        detail=call(hospital+"/"+rid,"hospital")
        assert detail["callbackNumber"]==data["callbackNumber"]
        assert sql("SELECT count(*) FROM user_notifications WHERE type='DONOR_ELIGIBILITY_REMINDER'")=="1"
    verify()
    for i in range(5):
        call("/auth/register",body=form|dict(phone="invalid"),headers={"X-Forwarded-For":"192.0.2."+str(i)},expected=(400,))
    call("/auth/register",body=form,headers={"X-Forwarded-For":"192.0.2.99"},expected=(429,))
    print("PASS encrypted contact, tracking, idempotency, reminders, forwarded header isolation and throttling")
    docker("exec",pg,"pg_dump","-U","postgres","-d","raktsetu_demo","-Fc","-f","/var/lib/postgresql/demo.dump")
    docker("exec",pg,"createdb","-U","postgres","restore_check")
    docker("exec",pg,"pg_restore","-U","postgres","-d","restore_check","--exit-on-error","/var/lib/postgresql/demo.dump")
    query="SELECT count(*) FROM users; SELECT count(*) FROM donor_reward_events; SELECT md5(encrypted_contact) FROM public_blood_assistance_requests;"
    assert docker("exec",pg,"psql","-XAtq","-U","postgres","-d","restore_check","-c",query)==sql(query)
    print("PASS temporary backup and separate restore")
    # Hold a synthetic write open, interrupt its own database session and verify rollback.
    docker("exec","-d","-e","PGAPPNAME=rs8-interrupt",pg,"psql","-X","-U","postgres",
           "-d","raktsetu_demo","-c","BEGIN; UPDATE users SET name='Demo Test' WHERE role='DONOR'; SELECT pg_sleep(120); COMMIT;")
    for _ in range(30):
        killed=sql("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name='rs8-interrupt' AND wait_event='PgSleep'")
        if killed=="t":
            break
        time.sleep(1)
    assert killed=="t" and sql("SELECT name FROM users WHERE role='DONOR' AND email='donor@example.invalid'")=="Demo Donor"
    print("PASS interrupted transaction rollback")
    docker("kill",api)
    before=time.monotonic()
    docker("start",api)
    addr=docker("inspect","-f","{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}",api)
    ready("http://"+addr+":18091/api/health",api, before)
    verify()
    assert call(public+"/requests",body=data,headers=header)["trackingCredential"]==first["trackingCredential"]
    call("/auth/me","donor")
    ai_state("ready")
    stats(api,"after restart")
    print("PASS abrupt restart, previous JWT, contact, tracking, reminder deduplication and AI")
