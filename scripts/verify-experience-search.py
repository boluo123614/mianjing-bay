"""阶段 4.1：独立 Elasticsearch 7.17.29 + MySQL/Redis 的真实检索验收。

先准备被 Git 忽略的 .runtime/es-stage41（从本机已有 7.17.29 zip 解压并带 analysis-ik）。
脚本只用该目录作为程序副本，在临时目录创建独立配置、data、logs、随机端口，不接触 canal-es-lab 数据。
"""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from urllib.request import Request, ProxyHandler, HTTPCookieProcessor, build_opener, urlopen
from urllib.error import HTTPError
from urllib.parse import urlencode
from xml.etree import ElementTree
import hashlib
import http.cookiejar
import json
import os
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import traceback
import zipfile

repo = Path(__file__).resolve().parents[1]
es_home = Path(os.environ.get("ES_STAGE41_HOME", str(repo / ".runtime/es-stage41")))
if not __debug__:
    raise RuntimeError("Run without Python -O so safety assertions remain active")
temp = Path(tempfile.mkdtemp(prefix="mianjing-search-"))
print("RUN_DIRECTORY", temp, flush=True)
result = {"checks": {}}
procs = []
hidden = getattr(subprocess, "CREATE_NO_WINDOW", 0)
suffix = ".exe" if os.name == "nt" else ""
mysqlbin = Path(os.environ["MYSQL_BIN"])
mysqlsrv, mysqlcli = mysqlbin / ("mysqld" + suffix), mysqlbin / ("mysql" + suffix)
java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java" + suffix)
redis = Path(os.environ["REDIS_SERVER"])
schema = "mianjing_bay_search_qa"


def record(name, ok):
    result["checks"][name] = bool(ok)
    print(name, "PASS" if ok else "FAIL", flush=True)


def require(condition, message):
    if not condition:
        raise AssertionError(message)


with socket.socket() as a, socket.socket() as b, socket.socket() as c, socket.socket() as d, socket.socket() as e:
    for s in (a, b, c, d, e):
        s.bind(("127.0.0.1", 0))
    mysqlport, redisport, appport, esport, transportport = [s.getsockname()[1] for s in (a, b, c, d, e)]
base = f"http://127.0.0.1:{appport}"
esbase = f"http://127.0.0.1:{esport}"
secrets_list = [secrets.token_hex(24) for _ in range(5)]
db_secret, redis_secret, salt, jwt, wx_token = secrets_list
env = {k: v for k, v in os.environ.items() if not k.lower().startswith((
    "invite_rotation_", "paicoding_", "paimall_", "pairesume_", "spring_", "mianjing_bay_", "wx_",
    "java_tool_options", "_java_options", "mysql_", "es_"))}
env.update({
    "WX_SECURITY_CHECK_TOKEN": wx_token, "PAICODING_DB_USERNAME": "brandqa",
    "PAICODING_DB_PASSWORD": db_secret, "PAICODING_DB_NAME": schema,
    "PAICODING_PASSWORD_SALT": salt, "PAICODING_JWT_SECRET": jwt,
    "PAICODING_REDIS_PASSWORD": redis_secret, "PAICODING_REDIS_HOST": "127.0.0.1",
    "PAICODING_ES_OPEN": "true", "PAICODING_ES_HOSTS": f"127.0.0.1:{esport}",
    "PAICODING_ES_SCHEME": "http", "PAICODING_ES_API_COMPATIBILITY_MODE": "false",
    "MIANJING_BAY_EXPERIENCE_SEARCH_ENABLED": "true",
    "MIANJING_BAY_EXPERIENCE_SEARCH_POLL_MS": "200",
    "MIANJING_BAY_EXPERIENCE_SEARCH_MAX_ATTEMPTS": "3",
})
dbaddr = f"127.0.0.1:{mysqlport}"
env.update({k: dbaddr for k in ("PAICODING_DB_ADDRESS", "PAICODING_DB_MASTER_ADDRESS", "PAICODING_DB_SLAVE_ADDRESS")})


def log_process(name, command, process_env=None):
    log = (temp / (name + ".log")).open("wb")
    p = subprocess.Popen([str(x) for x in command], stdout=log, stderr=subprocess.STDOUT, cwd=temp,
                         env=env if process_env is None else process_env, creationflags=hidden)
    p._log_handle = log
    procs.append(p)
    return p


def stop_tree(p):
    if p.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL, timeout=20, creationflags=hidden)
    else:
        p.terminate()
    try:
        p.wait(timeout=20)
    except subprocess.TimeoutExpired:
        p.kill()
        p.wait(timeout=10)


def wait_port(port, child, timeout):
    stop = time.monotonic() + timeout
    while time.monotonic() < stop and child.poll() is None:
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=.5):
                return
        except OSError:
            time.sleep(.3)
    raise RuntimeError(f"local port {port} did not open")


def port_open(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=.4):
            return True
    except OSError:
        return False


def sql(query, for_db=True):
    args = [str(mysqlcli), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}",
            "--user=root", "--default-character-set=utf8mb4", "--batch", "--skip-column-names"]
    if for_db:
        args.append(schema)
    p = subprocess.run(args, input=query.encode(), capture_output=True, cwd=temp, env=env, timeout=30, creationflags=hidden)
    if p.returncode:
        raise RuntimeError("MySQL failed: " + p.stderr.decode("utf-8", "replace")[:500])
    return p.stdout.decode().strip()


def es(method, path, body=None):
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode()
    req = Request(esbase + path, data=data, method=method, headers={"Content-Type": "application/json"})
    try:
        with urlopen(req, timeout=25) as response:
            raw = response.read().decode()
            return response.status, (json.loads(raw) if raw else {})
    except HTTPError as error:
        raw = error.read().decode("utf-8", "replace")
        try:
            return error.code, json.loads(raw)
        except ValueError:
            return error.code, {"text": raw}


def web(opener, path, *, form=None, body=None, endpoint=None, extra_headers=None):
    headers = {"User-Agent": "Mozilla/5.0 Stage41 QA", "Accept": "*/*"}
    headers.update(extra_headers or {})
    payload = None
    if form is not None:
        headers["X-Requested-With"] = "XMLHttpRequest"
        payload = urlencode(form).encode()
    if body is not None:
        payload = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    try:
        with opener.open(Request((endpoint or base) + path, data=payload, headers=headers), timeout=45) as response:
            return response.read().decode("utf-8", "replace")
    except HTTPError as error:
        text = error.read().decode("utf-8", "replace")
        try:
            return json.dumps(json.loads(text), ensure_ascii=False)
        except ValueError:
            return json.dumps({"status": {"code": error.code, "msg": "HTTP " + str(error.code)}})


def payload(text):
    data = json.loads(text)
    require(data.get("status", {}).get("code") == 0, f"business failure: {data.get('status')}")
    return data["result"]


def okay(data):
    return data.get("status", {}).get("code") == 0


def client():
    return build_opener(ProxyHandler({}), HTTPCookieProcessor(http.cookiejar.CookieJar()))


def login(browser, name):
    require(payload(web(browser, "/login/username", form={"username": name, "password": salt})) is True, "login failed")


def api_get(browser, path, params=None):
    return json.loads(web(browser, path + ("?" + urlencode(params) if params else "")))


def api_post(browser, path, body):
    return json.loads(web(browser, path, body=body))


def wait_until(description, fn, timeout=30, interval=.25):
    end = time.monotonic() + timeout
    last = None
    while time.monotonic() < end:
        last = fn()
        if last:
            return last
        time.sleep(interval)
    raise RuntimeError("timeout waiting for " + description)


def start_es():
    command = [os.environ.get("COMSPEC", "cmd.exe"), "/d", "/c", str(es_home / "bin" / "elasticsearch.bat")]
    es_env = dict(env)
    es_env["ES_PATH_CONF"] = str(es_conf)
    es_env["ES_JAVA_HOME"] = str(es_home / "jdk")
    p = log_process("elasticsearch", command, es_env)
    wait_port(esport, p, 75)
    def healthy():
        try:
            status, body = es("GET", "/")
            return status == 200 and body.get("cluster_name") == "mianjing-stage41-qa"
        except Exception:
            return False
    wait_until("elasticsearch health", healthy, 30)
    return p


try:
    require((es_home / "bin" / "elasticsearch.bat").is_file() and (es_home / "plugins" / "analysis-ik").is_dir(),
            "prepare .runtime/es-stage41 with the existing 7.17.29 distribution and IK plugin")
    current = repo / "mianjing-bay-web/target/surefire-reports"
    report = next(current.glob("TEST-*SeoInjectServiceTest.xml"), None)
    require(report is not None, "run Java tests first to produce a Surefire classpath report")
    metadata = ElementTree.parse(report)
    classpath = metadata.find(".//property[@name='java.class.path']").get("value").split(os.pathsep)
    jars = [Path(p).as_uri() for p in classpath if p.endswith(".jar") and Path(p).is_file()]
    classes = [repo / f"mianjing-bay-{m}/target/classes" for m in ("web", "ui", "service", "core", "api")]
    class_path = "Class-Path: " + " ".join([temp.as_uri() + "/"] + [c.as_uri() + "/" for c in classes] + jars)
    manifest = "\r\n ".join(class_path[0:66] if i == 0 else class_path[i:i + 66] for i in range(0, len(class_path), 66))
    jar = temp / "classpath.jar"
    with zipfile.ZipFile(jar, "x") as out:
        out.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\n{manifest}\r\n\r\n")

    # ES is a fresh copy of the checked-out distribution plus separately copied IK plugin.
    es_conf = temp / "es-conf"
    shutil.copytree(es_home / "config", es_conf)
    (es_conf / "jvm.options.d").mkdir(exist_ok=True)
    (es_conf / "jvm.options.d" / "qa-heap.options").write_text("-Xms512m\n-Xmx512m\n", encoding="ascii")
    (es_conf / "elasticsearch.yml").write_text(
        "cluster.name: mianjing-stage41-qa\nnode.name: stage41-qa-node\n"
        f"path.data: {str(temp / 'es-data').replace(os.sep, '/')}\n"
        f"path.logs: {str(temp / 'es-logs').replace(os.sep, '/')}\n"
        f"network.host: 127.0.0.1\nhttp.port: {esport}\ntransport.port: {transportport}\n"
        "discovery.type: single-node\nxpack.security.enabled: false\nxpack.ml.enabled: false\n"
        "ingest.geoip.downloader.enabled: false\n", encoding="utf-8")
    es_process = start_es()
    status, root = es("GET", "/")
    _, plugins = es("GET", "/_cat/plugins?format=json")
    record("isolated_es_7_17_29_with_ik", status == 200 and root["version"]["number"] == "7.17.29"
           and any(p.get("component") == "analysis-ik" for p in plugins))
    record("isolated_es_cluster_name", root.get("cluster_name") == "mianjing-stage41-qa")

    dbdata = temp / "db"
    init = log_process("mysql-init", [mysqlsrv, "--no-defaults", "--initialize-insecure", f"--datadir={dbdata}", "--console"])
    require(init.wait(timeout=90) == 0, "mysql init failed")
    db = log_process("mysql", [mysqlsrv, "--no-defaults", f"--datadir={dbdata}", "--bind-address=127.0.0.1",
                              f"--port={mysqlport}", "--mysqlx=OFF", "--console"])
    wait_port(mysqlport, db, 50)
    sql(f"CREATE USER 'brandqa'@'localhost' IDENTIFIED BY '{db_secret}'; GRANT ALL ON {schema}.* TO 'brandqa'@'localhost';", False)
    rconf = temp / "redis.conf"
    rconf.write_text(f'bind 127.0.0.1\nport {redisport}\nprotected-mode yes\nrequirepass {redis_secret}\nsave ""\nappendonly no\n', encoding="ascii")
    cache = log_process("redis", [redis, rconf])
    wait_port(redisport, cache, 20)
    app = log_process("application", [java, "-Dfile.encoding=UTF-8", "-Dspring.devtools.restart.enabled=false", "-cp", jar,
                                     "mianjingbay.forum.web.MianjingBayApplication", "--server.address=127.0.0.1",
                                     f"--server.port={appport}", f"--spring.redis.port={redisport}", "--management.server.port=-1",
                                     "--spring.devtools.restart.enabled=false", "--spring.devtools.livereload.enabled=false",
                                     "--spring.mail.host=127.0.0.1", "--spring.mail.port=1", "--elasticsearch.open=true",
                                     f"--elasticsearch.hosts=127.0.0.1:{esport}", "--elasticsearch.scheme=http",
                                     "--elasticsearch.api-compatibility-mode=false",
                                     "--mianjing-bay.experience-search.enabled=true",
                                     "--mianjing-bay.experience-search.poll-ms=200",
                                     "--mianjing-bay.experience-search.max-attempts=3"])
    wait_port(appport, app, 100)
    wait_until("application startup", lambda: "Started MianjingBayApplication" in (temp / "application.log").read_text(encoding="utf-8", errors="replace"), 50)
    record("migrations_58_with_search_tables", sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "58"
           and sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN "
                   "('experience_search_outbox','experience_search_index_history');") == "2")

    author_id, reader_id, admin_id = 811, 812, 813
    def fixture(uid, name, role):
        digest = hashlib.md5((salt[:3] + salt + salt[3:]).encode()).hexdigest()
        sql(f"INSERT INTO user(id,user_name,password,login_type) VALUES({uid},'{name}','{digest}',1);"
            f"INSERT INTO user_info(user_id,user_name,photo,profile,user_role,ip) VALUES({uid},'{name}',"
            f"'/img/default-avatar.svg','Stage41 isolated',{role},'{{}}');")
    for uid, name, role in ((author_id, "stage41-author", 0), (reader_id, "stage41-reader", 0), (admin_id, "stage41-admin", 1)):
        fixture(uid, name, role)
    author, reader, admin = client(), client(), client()
    login(author, "stage41-author")
    login(reader, "stage41-reader")
    login(admin, "stage41-admin")
    admin2 = client(); login(admin2, "stage41-admin")
    cat = int(sql("SELECT MIN(id) FROM category;"))
    tag = int(sql("SELECT MIN(id) FROM tag;"))
    company = payload(json.dumps(api_post(admin, "/api/admin/experience/company/save", {"name": "星河科技", "enabled": True})))
    company_id = int(company["id"])
    job = payload(json.dumps(api_post(admin, "/api/admin/experience/job/save", {"name": "Java 后端开发", "categoryCode": "backend", "enabled": True})))
    job_id = int(job["id"])

    def body(title, action="save", content="Redis 缓存 分布式锁 布隆过滤器 合成验收正文"):
        return {"title": title, "shortTitle": title[:30], "summary": "Redis 缓存秋招面经摘要", "content": content,
                "categoryId": cat, "tagIds": [tag], "source": 2, "articleType": "BLOG", "urlSlug": "",
                "actionType": action, "experience": {"companyId": company_id, "jobPositionId": job_id,
                "recruitType": "campus", "batchYear": 2027, "season": "fall", "overallResult": "passed", "difficulty": 4},
                "rounds": [{"stageCode": "technical", "roundResult": "passed"},
                           {"stageCode": "hr", "roundResult": "rejected"},
                           {"stageCode": "technical", "roundResult": "passed"}]}

    def save(browser, data):
        return api_post(browser, "/article/experience/api/save", data)

    def wait_event(article_id, version, processed=True, timeout=30):
        def probe():
            value = sql(f"SELECT COALESCE(processed_at,'') FROM experience_search_outbox WHERE article_id={article_id} AND business_version={version};")
            return (value != "") if processed else (value == "" and sql(f"SELECT attempt_count FROM experience_search_outbox WHERE article_id={article_id} AND business_version={version};") not in ("", "0"))
        wait_until(f"outbox {article_id}/{version}", probe, timeout)

    def status():
        return payload(json.dumps(api_get(admin, "/api/admin/experience/search/status")))

    def search(**params):
        raw = api_get(client(), "/article/experience/api/search", params)
        require(okay(raw), "search returned business error: " + str(raw.get("status")))
        found = raw["result"]
        found["total"] = int(found["total"])
        found["page"] = int(found["page"])
        found["pageSize"] = int(found["pageSize"])
        for buckets in (found.get("aggregations") or {}).values():
            for bucket in buckets:
                bucket["count"] = int(bucket["count"])
        return found

    def es_doc(article_id):
        code, doc = es("GET", f"/{active_alias()}/_doc/{article_id}")
        require(code == 200, "ES document missing " + str(code))
        return doc["_source"]

    def active_alias():
        return status()["activeIndex"]

    a = body("Redis 缓存与分布式锁秋招面经")
    saved = save(author, a)
    aid = int(payload(json.dumps(saved))["articleId"])
    a.update({"articleId": aid, "expectedVersion": 1, "actionType": "post"})
    require(okay(save(author, a)), "A submit failed")
    require(okay(api_post(admin, "/api/admin/experience/review", {"articleId": aid, "expectedVersion": 2, "action": "approve"})), "A approve failed")
    wait_event(aid, 3)
    active = active_alias()
    source = es_doc(aid)
    outbox3 = sql(f"SELECT CONCAT(processed_at IS NOT NULL,'|',attempt_count) FROM experience_search_outbox WHERE article_id={aid} AND business_version=3;")
    record("draft_review_approve_each_create_one_outbox_event_and_index_v3", outbox3.startswith("1|") and active
           and int(source.get("businessVersion")) == 3 and source.get("publicVisible") is True
           and "布隆过滤器" in source.get("content", ""))
    found = search(keyword="Redis", companyId=company_id, difficulty=4, roundStage="technical", roundOrder=2, roundResult="passed")
    record("real_es_search_nested_round_filter_highlight_and_aggregations",
           found["source"] == "elasticsearch" and found["degraded"] is False and found["total"] == 1
           and int(found["list"][0]["article"]["articleId"]) == aid
           and any("<em>" in s["fragment"] for s in found["list"][0]["highlights"])
           and found["aggregations"]["companies"][0]["count"] == 1)
    renamed = api_post(admin, "/api/admin/experience/company/save",
                       {"id":company_id, "name":"OceanReindexLab", "enabled":True})
    require(okay(renamed), "rename company")
    wait_event(aid, 3)
    record("company_rename_reindexes_same_business_version",
           es_doc(aid).get("companyName") == "OceanReindexLab" and search(keyword="OceanReindexLab")["total"] == 1)
    require(okay(api_post(admin, "/api/admin/experience/company/save",
                         {"id":company_id, "name":"星河科技", "enabled":True})), "restore company")
    wait_event(aid, 3)
    no_cross = search(keyword="Redis", roundStage="technical", roundOrder=2, roundResult="rejected")
    record("nested_round_filter_does_not_cross_match_hr_round", no_cross["total"] == 0 and no_cross["list"] == [])
    record("no_hit_is_successful_es_result_not_fallback", search(keyword="绝对不存在的词ZQX")["source"] == "elasticsearch")

    draft = body("包含机密草稿词的未公开面经", content="机密草稿词 ONLY_HIDDEN_DRAFT")
    draft_resp = save(author, draft)
    bid = int(payload(json.dumps(draft_resp))["articleId"])
    wait_event(bid, 1)
    hidden_doc = es_doc(bid)
    record("draft_outbox_only_writes_hidden_version_tombstone_without_content",
           hidden_doc.get("publicVisible") is False and int(hidden_doc.get("businessVersion")) == 1
           and "title" not in hidden_doc and "content" not in hidden_doc)
    record("draft_keyword_never_searchable", search(keyword="机密草稿词")["total"] == 0)
    realtime_page = web(client(), "/article/experience/search")
    record("search_page_rendered", 'id="filterForm"' in realtime_page and 'id="keyword"' in realtime_page and "experience-search.js" in realtime_page)

    a.update({"expectedVersion": 3, "title": "Redis 缓存实战修订版", "content": "REVISED_REDIS_BODY 不应在送审期间公开",
              "actionType": "post"})
    require(okay(save(author, a)), "A online edit failed")
    wait_event(aid, 4)
    revised = es_doc(aid)
    record("resubmission_updates_es_to_hidden_tombstone_and_removes_text",
           revised.get("publicVisible") is False and int(revised.get("businessVersion")) == 4
           and "title" not in revised and "content" not in revised)
    record("pending_revision_removed_from_keyword_search", search(keyword="Redis")["total"] == 0)

    stale_code, _ = es("PUT", f"/{active}/_doc/{aid}?version=3&version_type=external_gte&refresh=wait_for",
                      {"articleId": aid, "businessVersion": 3, "publicVisible": True, "title": "STALE_TITLE",
                       "content": "STALE_SECRET_SHOULD_NOT_RETURN", "firstPublishedAt": 1765800000000})
    still = es_doc(aid)
    record("es_external_version_rejects_stale_online_snapshot", stale_code == 409
           and still.get("publicVisible") is False and int(still.get("businessVersion")) == 4
           and "content" not in still)

    sql(f"UPDATE experience_search_outbox SET processed_at=NULL, attempt_count=0, next_attempt_at=CURRENT_TIMESTAMP(3), "
        f"locked_until=NULL, last_error=NULL WHERE article_id={aid} AND business_version=3;")
    wait_event(aid, 3)
    replayed_old = es_doc(aid)
    record("replayed_old_event_reads_current_hidden_version_not_old_online_state",
           replayed_old.get("publicVisible") is False and int(replayed_old.get("businessVersion")) == 4
           and "content" not in replayed_old and search(keyword="Redis")["total"] == 0)

    # Stop ES only; MySQL remains available. Approval succeeds and queues v5.
    stop_tree(es_process)
    wait_until("elasticsearch stopped", lambda: not port_open(esport), 15)
    approved = api_post(admin, "/api/admin/experience/review", {"articleId": aid, "expectedVersion": 4, "action": "approve"})
    attempts = wait_until("outbox terminal failure recorded", lambda: sql(f"SELECT COUNT(*) FROM experience_search_outbox WHERE article_id={aid} AND business_version=5 AND processed_at IS NULL AND next_attempt_at IS NULL AND last_error IS NOT NULL;") == "1", 15)
    failed_row = sql(f"SELECT CONCAT(attempt_count,'|',COALESCE(last_error,''),'|',next_attempt_at IS NULL) FROM experience_search_outbox WHERE article_id={aid} AND business_version=5;")
    degraded = search(keyword="Redis")
    record("es_down_approval_still_commits_and_outbox_remains_pending", okay(approved)
           and int(sql(f"SELECT COUNT(*) FROM experience_search_outbox WHERE article_id={aid} AND business_version=5 AND processed_at IS NULL;")) == 1
           and "Exception" in failed_row or "Connect" in failed_row)
    record("es_down_search_explicitly_degrades_to_mysql_without_claiming_keyword",
           degraded["source"] == "mysql" and degraded["degraded"] is True and degraded["keywordApplied"] is False
           and degraded["total"] == 1 and degraded["message"])

    es_process = start_es()
    retried = payload(json.dumps(api_post(admin, "/api/admin/experience/search/retry", {})))
    wait_event(aid, 5)
    recovered_doc = es_doc(aid)
    recovered = search(keyword="Redis")
    record("es_restart_manual_retry_replays_outbox_and_restores_search",
           recovered_doc.get("publicVisible") is True and int(recovered_doc.get("businessVersion")) == 5
           and "REVISED_REDIS_BODY" in recovered_doc.get("content", "")
           and recovered["source"] == "elasticsearch" and recovered["total"] == 1
           and any("<em>" in s["fragment"] for s in recovered["list"][0]["highlights"]))

    sql(f"UPDATE experience_search_outbox SET processed_at=NULL, attempt_count=0, next_attempt_at=CURRENT_TIMESTAMP(3), "
        f"locked_until=NULL, last_error=NULL WHERE article_id={aid} AND business_version=5;")
    wait_event(aid, 5)
    record("duplicate_delivery_is_idempotent", int(es_doc(aid).get("businessVersion")) == 5
           and int(status()["outboxTotal"]) == int(sql("SELECT COUNT(*) FROM experience_search_outbox;")))

    # Trusted admin directly publishes C, then edits while a full rebuild is running.
    c = body("Kafka 消息队列面试记录", action="post", content="Kafka 消息队列 STAGE41_REBUILD_ORIGINAL")
    c["summary"] = "Kafka 消息队列面试摘要"
    c_resp = save(admin, c)
    cid = int(payload(json.dumps(c_resp))["articleId"])
    wait_event(cid, 1)
    with ThreadPoolExecutor(max_workers=1) as pool:
        future = pool.submit(lambda: api_post(admin, "/api/admin/experience/search/rebuild", {}))
        time.sleep(.12)
        c.update({"articleId": cid, "expectedVersion": 1, "title": "Kafka 消息队列重建期间更新",
                  "content": "Kafka 消息队列 STAGE41_CONCURRENT_BUILD_UPDATE"})
        concurrent_edit = save(admin2, c)
        rebuild_raw = future.result(timeout=60)
    rebuild = payload(json.dumps(rebuild_raw))
    wait_event(cid, 2)
    wait_until("outbox drained after rebuild", lambda: int(sql("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL;")) == 0, 25)
    new_index, previous_index = rebuild["index"], rebuild["previousIndex"]
    live_status = status()
    record("full_rebuild_creates_new_index_switches_alias_and_keeps_old", okay(concurrent_edit)
           and live_status["activeIndex"] == new_index and previous_index and previous_index != new_index
           and any((i.get("index") or "") == previous_index for i in live_status["indices"])
           and rebuild.get("docCount", 0) >= 3)
    after_build = search(keyword="STAGE41_CONCURRENT_BUILD_UPDATE")
    record("change_during_rebuild_is_replayed_into_new_active_index",
           after_build["source"] == "elasticsearch" and after_build["total"] == 1
           and int(after_build["list"][0]["article"]["articleId"]) == cid
           and search(keyword="Redis")["total"] == 1 and search(keyword="机密草稿词")["total"] == 0)

    rollback = payload(json.dumps(api_post(admin, "/api/admin/experience/search/rollback", {"targetIndex": previous_index})))
    wait_until("outbox drained after rollback", lambda: int(sql("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL;")) == 0, 25)
    record("alias_rolls_back_to_retained_previous_index_and_catches_up",
           status()["activeIndex"] == previous_index
           and search(keyword="STAGE41_CONCURRENT_BUILD_UPDATE")["total"] == 1
           and search(keyword="Redis")["total"] == 1)
    back = payload(json.dumps(api_post(admin, "/api/admin/experience/search/rollback", {"targetIndex": new_index})))
    wait_until("outbox drained after roll-forward", lambda: int(sql("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL;")) == 0, 25)
    record("alias_can_roll_forward_to_retained_newer_index", status()["activeIndex"] == new_index
           and search(keyword="STAGE41_CONCURRENT_BUILD_UPDATE")["total"] == 1)

    deleted = api_post(author, "/article/experience/api/delete", {"articleId": aid, "expectedVersion": 5})
    wait_event(aid, 6)
    deleted_doc = es_doc(aid)
    record("delete_outbox_writes_hidden_tombstone_and_removes_public_hits",
           okay(deleted) and deleted_doc.get("publicVisible") is False and int(deleted_doc.get("businessVersion")) == 6
           and "title" not in deleted_doc and "content" not in deleted_doc
           and search(keyword="Redis")["total"] == 0)
    pending = int(sql("SELECT COUNT(*) FROM experience_search_outbox WHERE processed_at IS NULL;"))
    record("all_expected_outbox_events_processed", pending == 0 and int(status()["failed"]) == 0)
    result["active_index"] = status()["activeIndex"]
    result["outbox_total"] = int(sql("SELECT COUNT(*) FROM experience_search_outbox;"))
except Exception as exc:
    result["failure"] = {"type": type(exc).__name__, "message": str(exc)[:600],
                         "line": [f.lineno for f in traceback.extract_tb(exc.__traceback__) if f.filename == __file__]}
except BaseException as exc:
    result["failure"] = {"type": type(exc).__name__, "message": "fatal"}
finally:
    for p in procs[::-1]:
        if p.poll() is None:
            if p._log_handle and not p._log_handle.closed:
                pass
            stop_tree(p)
    result["all_started_processes_stopped"] = all(p.poll() is not None for p in procs)
    (temp / "outcome.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("checks:", len(result["checks"]), "failure:", result.get("failure"), "stopped:", result["all_started_processes_stopped"], flush=True)
    raise SystemExit(1 if not result["all_started_processes_stopped"] or result.get("failure") or not all(result["checks"].values()) else 0)
