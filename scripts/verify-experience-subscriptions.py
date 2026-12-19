"""阶段 4.2：真实 RabbitMQ 4 + MySQL/Redis 的订阅通知验收（仅临时资源）。"""
from pathlib import Path
from urllib.request import Request, ProxyHandler, HTTPCookieProcessor, build_opener
from urllib.parse import urlencode
from xml.etree import ElementTree
import hashlib, http.cookiejar, json, os, secrets, socket, subprocess, tempfile, time, traceback, zipfile

repo = Path(__file__).resolve().parents[1]
temp = Path(tempfile.mkdtemp(prefix="mianjing-notify-"))
print("RUN_DIRECTORY", temp, flush=True)
checks = {}; procs = []; hidden = getattr(subprocess, "CREATE_NO_WINDOW", 0)
def record(name, ok):
    checks[name] = bool(ok); print(name, "PASS" if ok else "FAIL", flush=True)
def require(ok, message):
    if not ok: raise AssertionError(message)
with socket.socket() as a, socket.socket() as b, socket.socket() as c, socket.socket() as d:
    for s in (a, b, c, d): s.bind(("127.0.0.1", 0))
    mysqlport, redisport, appport, rabbitport = [s.getsockname()[1] for s in (a, b, c, d)]
base = f"http://127.0.0.1:{appport}"
mysqlbin = Path(os.environ["MYSQL_BIN"]); mysqlsrv = mysqlbin / "mysqld.exe"; mysqlcli = mysqlbin / "mysql.exe"
redis = Path(os.environ["REDIS_SERVER"]); java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
schema = "mianjing_bay_notify_qa"
db_secret, redis_secret, salt, jwt, wx_token = [secrets.token_hex(24) for _ in range(5)]
rabbit_user, rabbit_pass = "qa_" + secrets.token_hex(3), secrets.token_hex(12)
container = "mianjing-rabbit-qa-" + secrets.token_hex(4)
env = {k: v for k, v in os.environ.items() if not k.lower().startswith(("paicoding_", "spring_", "mianjing_bay_", "wx_", "mysql_", "java_tool_options", "_java_options"))}
env.update({"WX_SECURITY_CHECK_TOKEN": wx_token, "PAICODING_DB_USERNAME": "brandqa", "PAICODING_DB_PASSWORD": db_secret,
 "PAICODING_DB_NAME": schema, "PAICODING_PASSWORD_SALT": salt, "PAICODING_JWT_SECRET": jwt,
 "PAICODING_REDIS_PASSWORD": redis_secret, "PAICODING_REDIS_HOST": "127.0.0.1", "PAICODING_ES_OPEN": "false"})
dbaddr = f"127.0.0.1:{mysqlport}"
env.update({k: dbaddr for k in ("PAICODING_DB_ADDRESS", "PAICODING_DB_MASTER_ADDRESS", "PAICODING_DB_SLAVE_ADDRESS")})
def start(name, command):
    log = (temp / (name + ".log")).open("wb")
    p = subprocess.Popen([str(x) for x in command], stdout=log, stderr=subprocess.STDOUT, cwd=temp, env=env, creationflags=hidden)
    p._log = log; procs.append(p); return p
def port_open(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=.5): return True
    except OSError: return False
def wait_port(port, child, timeout):
    end = time.monotonic() + timeout
    while time.monotonic() < end and child.poll() is None:
        if port_open(port): return
        time.sleep(.3)
    raise RuntimeError("port did not open: " + str(port))
def wait(desc, fn, timeout=40, interval=.25):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            value = fn()
            if value: return value
        except Exception: pass
        time.sleep(interval)
    raise RuntimeError("timeout: " + desc)
def sql(q, db=True):
    args = [str(mysqlcli), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}", "--user=root",
            "--default-character-set=utf8mb4", "--batch", "--skip-column-names"] + ([schema] if db else [])
    p = subprocess.run(args, input=q.encode(), capture_output=True, cwd=temp, env=env, timeout=40, creationflags=hidden)
    if p.returncode: raise RuntimeError("mysql: " + p.stderr.decode("utf-8", "replace")[:400])
    return p.stdout.decode().strip()
def web(browser, path, form=None, body=None, headers=None):
    hs = {"User-Agent": "Stage42 QA", "Accept": "*/*"}; hs.update(headers or {}); data = None
    if form is not None: hs["X-Requested-With"] = "XMLHttpRequest"; data = urlencode(form).encode()
    if body is not None: hs["Content-Type"] = "application/json"; data = json.dumps(body).encode()
    with browser.open(Request(base + path, data=data, headers=hs), timeout=45) as r: return r.read().decode()
def payload(text):
    d = json.loads(text); require(d["status"]["code"] == 0, str(d["status"])); return d["result"]
def okay(d): return d["status"]["code"] == 0
def browser(): return build_opener(ProxyHandler({}), HTTPCookieProcessor(http.cookiejar.CookieJar()))
def login(b, name):
    require(payload(web(b, "/login/username", form={"username": name, "password": salt})) is True, "login " + name)
def get(b, path, params=None): return json.loads(web(b, path + ("?" + urlencode(params) if params else "")))
def post(b, path, body): return json.loads(web(b, path, body=body))
def docker(*args):
    p = subprocess.run(["docker"] + list(args), capture_output=True, timeout=120, creationflags=hidden)
    if p.returncode: raise RuntimeError("docker: " + p.stderr.decode("utf-8", "replace")[:400])
    return p.stdout.decode().strip()
try:
    report = next((repo / "mianjing-bay-web/target/surefire-reports").glob("TEST-*SeoInjectServiceTest.xml"), None)
    require(report is not None, "run Java tests first")
    cp = ElementTree.parse(report).find(".//property[@name='java.class.path']").get("value").split(os.pathsep)
    jars = [Path(x).as_uri() for x in cp if x.endswith(".jar") and Path(x).is_file()]
    classes = [repo / f"mianjing-bay-{m}/target/classes" for m in ("web", "ui", "service", "core", "api")]
    raw = "Class-Path: " + " ".join([temp.as_uri() + "/"] + [c.as_uri() + "/" for c in classes] + jars)
    manifest = "\r\n ".join(raw[i:i + 66] for i in range(0, len(raw), 66))
    jar = temp / "classpath.jar"
    with zipfile.ZipFile(jar, "x") as z: z.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\n{manifest}\r\n\r\n")
    # Real broker: existing cached image, unique name, loopback host port, credentials created only for this run.
    docker("run", "-d", "--name", container, "-p", f"127.0.0.1:{rabbitport}:5672",
           "-e", "RABBITMQ_DEFAULT_USER=" + rabbit_user, "-e", "RABBITMQ_DEFAULT_PASS=" + rabbit_pass,
           "rabbitmq:4-management")
    wait("rabbit tcp", lambda: port_open(rabbitport), 70)
    dbdata = temp / "db"
    init = start("mysql-init", [mysqlsrv, "--no-defaults", "--initialize-insecure", f"--datadir={dbdata}", "--console"])
    require(init.wait(timeout=90) == 0, "mysql init")
    db = start("mysql", [mysqlsrv, "--no-defaults", f"--datadir={dbdata}", "--bind-address=127.0.0.1", f"--port={mysqlport}", "--mysqlx=OFF", "--console"])
    wait_port(mysqlport, db, 50)
    sql(f"CREATE USER 'brandqa'@'localhost' IDENTIFIED BY '{db_secret}'; GRANT ALL ON {schema}.* TO 'brandqa'@'localhost';", False)
    rconf = temp / "redis.conf"
    rconf.write_text(f'bind 127.0.0.1\nport {redisport}\nprotected-mode yes\nrequirepass {redis_secret}\nsave ""\nappendonly no\n', encoding="ascii")
    cache = start("redis", [redis, rconf]); wait_port(redisport, cache, 20)
    app = start("application", [java, "-Dfile.encoding=UTF-8", "-Dspring.devtools.restart.enabled=false", "-cp", jar,
        "mianjingbay.forum.web.MianjingBayApplication", "--server.address=127.0.0.1", f"--server.port={appport}",
        f"--spring.redis.port={redisport}", "--management.server.port=-1", "--spring.devtools.restart.enabled=false",
        "--spring.mail.host=127.0.0.1", "--spring.mail.port=1", "--mianjing-bay.experience-notify.enabled=true",
        f"--rabbitmq.port={rabbitport}", f"--rabbitmq.username={rabbit_user}", f"--rabbitmq.passport={rabbit_pass}",
        "--mianjing-bay.experience-notify.poll-ms=200", "--mianjing-bay.experience-notify.retry-ttl-ms=300",
        "--mianjing-bay.experience-notify.max-consumer-retries=2", "--mianjing-bay.experience-notify.max-publish-attempts=3",
        "--mianjing-bay.experience-notify.max-consumer-batch=20"])
    wait_port(appport, app, 100)
    wait("app start", lambda: "Started MianjingBayApplication" in (temp / "application.log").read_text(encoding="utf-8", errors="replace"), 50)
    record("migration_58_and_subscription_tables", sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "58"
           and sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN "
                   "('experience_subscription','experience_publish_event','experience_notify_delivery');") == "3")
    users = [(821, "stage42-author", 0), (822, "stage42-reader-a", 0), (823, "stage42-reader-b", 0),
             (824, "stage42-reader-c", 0), (825, "stage42-reader-d", 0), (826, "stage42-admin", 1)]
    for uid, name, role in users:
        digest = hashlib.md5((salt[:3] + salt + salt[3:]).encode()).hexdigest()
        sql(f"INSERT INTO user(id,user_name,password,login_type) VALUES({uid},'{name}','{digest}',1);"
            f"INSERT INTO user_info(user_id,user_name,photo,profile,user_role,ip) VALUES({uid},'{name}','/img/default-avatar.svg','qa',{role},'{{}}');")
    author, a, b, c, d, admin = [browser() for _ in range(6)]
    for br, uid in ((author, 821), (a, 822), (b, 823), (c, 824), (d, 825), (admin, 826)): login(br, f"stage42-reader-a" if uid == 822 else f"stage42-reader-b" if uid == 823 else f"stage42-reader-c" if uid == 824 else f"stage42-reader-d" if uid == 825 else "stage42-admin" if uid == 826 else "stage42-author")
    cat = int(sql("SELECT MIN(id) FROM category;")); tag = int(sql("SELECT MIN(id) FROM tag;"))
    company = payload(json.dumps(post(admin, "/api/admin/experience/company/save", {"name": "订阅测试公司", "enabled": True})))
    job = payload(json.dumps(post(admin, "/api/admin/experience/job/save", {"name": "订阅测试岗位", "categoryCode": "backend", "enabled": True})))
    cid, jid = int(company["id"]), int(job["id"])
    def subscribe(br, typ, tid=0): return post(br, "/article/experience/api/subscriptions/subscribe", {"targetType": typ, "targetId": tid or (cid if typ == "company" else jid)})
    def unsubscribe(br, typ, tid=0): return post(br, "/article/experience/api/subscriptions/unsubscribe", {"targetType": typ, "targetId": tid or (cid if typ == "company" else jid)})
    require(okay(subscribe(a, "company")) and okay(subscribe(a, "company")), "A subscribe")
    require(okay(subscribe(b, "job_position")) and okay(subscribe(c, "company")) and okay(subscribe(author, "company")) and okay(subscribe(author, "job_position")), "subscribe setup")
    require(okay(subscribe(a, "job_position")), "reader matches both targets")
    require(okay(unsubscribe(c, "company")), "C unsubscribe")
    record("subscription_unique_upsert_and_my_list", sql(f"SELECT COUNT(*) FROM experience_subscription WHERE user_id=822 AND target_type='company';") == "1"
           and any(int(x["targetId"]) == cid for x in payload(web(a, "/article/experience/api/subscriptions"))))
    def article(title, action="save", body_text="订阅验收正文"):
        return {"title": title, "shortTitle": title[:30], "summary": "RabbitMQ 订阅验收摘要 " + title, "content": body_text + " " + title,
            "categoryId": cat, "tagIds": [tag], "source": 2, "articleType": "BLOG", "urlSlug": "", "actionType": action,
            "experience": {"companyId": cid, "jobPositionId": jid, "recruitType": "campus", "batchYear": 2027, "season": "fall", "overallResult": "passed", "difficulty": 3},
            "rounds": [{"stageCode": "technical", "roundResult": "passed"}]}
    def save(br, data): return post(br, "/article/experience/api/save", data)
    def status(): return payload(web(admin, "/api/admin/experience/notify/status"))
    def event_state(article_id): return sql(f"SELECT COALESCE((SELECT publish_state FROM experience_publish_event WHERE article_id={article_id}),'NONE');")
    def deliveries(article_id): return int(sql(f"SELECT COUNT(*) FROM experience_notify_delivery WHERE article_id={article_id};"))
    first = article("订阅首次上线通知")
    aid = int(payload(json.dumps(save(author, first)))["articleId"])
    first.update({"articleId": aid, "expectedVersion": 1, "actionType": "post"}); require(okay(save(author, first)), "submit")
    require(okay(post(admin, "/api/admin/experience/review", {"articleId": aid, "expectedVersion": 2, "action": "approve"})), "approve")
    wait("first event published", lambda: event_state(aid) == "PUBLISHED", 30)
    wait("first two deliveries", lambda: deliveries(aid) == 2, 30)
    record("first_publish_fans_out_to_company_and_job_once_excludes_author_and_inactive", sql(f"SELECT COUNT(*) FROM experience_publish_event WHERE article_id={aid};") == "1"
           and sql(f"SELECT GROUP_CONCAT(user_id ORDER BY user_id) FROM experience_notify_delivery WHERE article_id={aid};") == "822,823"
           and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={aid} AND type=6 AND notify_user_id IN (821,824);") == "0"
           and sql(f"SELECT COUNT(*) FROM experience_notify_delivery WHERE article_id={aid} AND notify_msg_id IS NOT NULL;") == "2")
    notice_a = payload(web(a, "/notice/api/list?type=system&page=1&pageSize=20"))
    notice_b = payload(web(b, "/notice/api/list?type=system&page=1&pageSize=20"))
    record("offline_subscription_notifications_queryable_via_existing_notice_list",
           "订阅首次上线通知" in json.dumps(notice_a, ensure_ascii=False) and "订阅首次上线通知" in json.dumps(notice_b, ensure_ascii=False)
           and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={aid} AND state=1;") == "2")
    # Republish same event; database unique delivery must not duplicate notifications.
    sql(f"UPDATE experience_publish_event SET publish_state='PENDING',next_attempt_at=CURRENT_TIMESTAMP(3),locked_until=NULL WHERE article_id={aid};")
    wait("duplicate event republished", lambda: event_state(aid) == "PUBLISHED", 20)
    wait("duplicate notifications settled", lambda: deliveries(aid) == 2, 20)
    record("duplicate_delivery_is_idempotent", sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={aid};") == "2"
           and int(status()["published"]) >= 1)
    # Reapproval is not a first publish and must not create another event.
    require(okay(post(admin, "/api/admin/experience/review", {"articleId": aid, "expectedVersion": 3, "action": "offline"}))
            , "offline")
    hidden_notice = json.dumps(payload(web(a, "/notice/api/list?type=system&page=1&pageSize=20")), ensure_ascii=False)
    record("offline_notification_hides_title", "订阅首次上线通知" not in hidden_notice and "已不可查看" in hidden_notice)
    require(okay(post(admin, "/api/admin/experience/review", {"articleId": aid, "expectedVersion": 4, "action": "approve"})), "reapprove")
    time.sleep(.6)
    record("reapproval_does_not_create_second_publish_event", sql(f"SELECT COUNT(*) FROM experience_publish_event WHERE article_id={aid};") == "1"
           and deliveries(aid) == 2 and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={aid};") == "2")
    # Later subscribers only apply to future articles; C's re-subscribe gets a fresh timestamp.
    require(okay(subscribe(d, "company")) and okay(subscribe(c, "company")) and okay(unsubscribe(b, "job_position")), "subscription changes")
    second = article("第二篇通知只给当前有效订阅", action="post")
    bid = int(payload(json.dumps(save(admin, second)))["articleId"])
    wait("second event", lambda: event_state(bid) == "PUBLISHED" and deliveries(bid) == 4, 30)
    record("active_at_publish_and_still_active_at_consume_excludes_unsub_and_late_subscriber",
           sql(f"SELECT GROUP_CONCAT(user_id ORDER BY user_id) FROM experience_notify_delivery WHERE article_id={bid};") == "821,822,824,825"
           and deliveries(aid) == 2)
    # Trigger fails only D's notification insert: A/C commit, D rolls back; retries exhaust into real Rabbit dead queue.
    sql("CREATE TRIGGER qa_fail_sub_notify BEFORE INSERT ON notify_msg FOR EACH ROW SET NEW.msg = IF(NEW.notify_user_id=825, NULL, NEW.msg);")
    third = article("部分失败后重放补齐", action="post")
    tid = int(payload(json.dumps(save(admin, third)))["articleId"])
    wait("partial delivery dead letter", lambda: int(status().get("deadQueueMessages") or 0) >= 1, 30)
    record("partial_recipient_failure_commits_prior_recipients_and_dead_letters_rest",
           deliveries(tid) == 3 and sql(f"SELECT GROUP_CONCAT(user_id ORDER BY user_id) FROM experience_notify_delivery WHERE article_id={tid};") == "821,822,824"
           and sql(f"SELECT COUNT(*) FROM experience_notify_delivery WHERE article_id={tid} AND user_id=825;") == "0"
           and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={tid};") == "3")
    sql("DROP TRIGGER qa_fail_sub_notify;")
    replayed = payload(web(admin, "/api/admin/experience/notify/replay-dead", body={}))
    wait("dead replay fills missing recipient", lambda: deliveries(tid) == 4, 30)
    record("manual_dead_letter_replay_fills_missing_without_duplicating_existing",
           int(replayed) >= 1 and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={tid};") == "4"
           and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={tid} AND notify_user_id=825;") == "1")
    # Broker outage: article transaction still commits and event waits; after restart retry publishes and delivers.
    docker("stop", container); wait("rabbit stopped", lambda: not port_open(rabbitport), 20)
    fourth = article("Rabbit 停机期间上线恢复后补发", action="post")
    fid = int(payload(json.dumps(save(admin, fourth)))["articleId"])
    wait("publisher dead after retries", lambda: event_state(fid) == "DEAD", 25)
    record("rabbit_down_article_commits_and_publish_event_retries_to_dead", sql(f"SELECT status FROM article WHERE id={fid};") == "1"
           and int(status().get("pending") or 0) >= 0 and status().get("rabbitReachable") is False)
    require(okay(subscribe(d, "company")), "retry active subscription during outage")
    docker("start", container); wait("rabbit restarted", lambda: port_open(rabbitport) and status().get("rabbitReachable") is True, 60)
    retried = payload(web(admin, "/api/admin/experience/notify/retry", body={}))
    wait("outage article delivered after retry", lambda: event_state(fid) == "PUBLISHED" and deliveries(fid) == 4, 45)
    record("manual_retry_publishes_dead_outbox_and_offline_notifications_survive_restart",
           int(retried.get("reset") or 0) >= 1 and sql(f"SELECT COUNT(*) FROM notify_msg WHERE related_id={fid};") == "4"
           and "Rabbit 停机期间上线恢复后补发" in json.dumps(payload(web(d, "/notice/api/list?type=system&page=1&pageSize=20")), ensure_ascii=False))
    record("final_event_and_delivery_totals", sql("SELECT COUNT(*) FROM experience_publish_event;") == "4"
           and sql("SELECT COUNT(*) FROM experience_notify_delivery;") == "14"
           and sql("SELECT COUNT(*) FROM notify_msg WHERE msg LIKE '你订阅的公司或岗位发布了新面经%';") == "14"
           and status().get("rabbitReachable") is True)
    result = {"checks": checks, "container": container, "published_events": 4, "deliveries": 14}
except BaseException as exc:
    result = {"checks": checks, "failure": {"type": type(exc).__name__, "message": str(exc)[:500],
              "line": [f.lineno for f in traceback.extract_tb(exc.__traceback__) if f.filename == __file__]}}
finally:
    try: docker("rm", "-f", container)
    except Exception: pass
    for p in procs[::-1]:
        if p.poll() is None:
            if os.name == "nt": subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=hidden)
            else: p.terminate()
    result["all_started_processes_stopped"] = all(p.poll() is not None or p is procs[0] for p in procs)
    (temp / "outcome.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("checks:", len(checks), "failure:", result.get("failure"), flush=True)
    raise SystemExit(1 if result.get("failure") or not all(checks.values()) else 0)
