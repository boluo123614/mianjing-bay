"""阶段 3 面经真实 MySQL/Redis 集成验收。

只创建临时数据库、临时 Redis 和随机本地端口。需要先完成 Java 8 编译并至少跑过
SeoInjectServiceTest，以便从 Surefire 报告取得运行时依赖。
"""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
import base64
import hashlib
import http.cookiejar
import json
import os
import secrets
import socket
import subprocess
import tempfile
import time
import traceback
import zipfile
import platform
import statistics
import sys
from urllib.parse import urlencode
from urllib.request import Request, ProxyHandler, HTTPCookieProcessor, build_opener
from urllib.error import HTTPError
from xml.etree import ElementTree

repo = Path(__file__).resolve().parents[1]
if not __debug__:
    raise RuntimeError("Run without Python -O so safety assertions remain active")
temp = Path(tempfile.mkdtemp(prefix="mianjing-experience-"))
print("RUN_DIRECTORY", temp, flush=True)
result = {"checks": {}, "explanations": []}
procs = []
hidden = getattr(subprocess, "CREATE_NO_WINDOW", 0)
suffix = ".exe" if os.name == "nt" else ""
mysqlbin = Path(os.environ["MYSQL_BIN"])
mysqlsrv = mysqlbin / ("mysqld" + suffix)
mysqlcli = mysqlbin / ("mysql" + suffix)
java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java" + suffix)
redis = Path(os.environ["REDIS_SERVER"])
schema = "mianjing_bay_experience_qa"
secrets_list = [secrets.token_hex(24) for _ in range(5)]
db_secret, redis_secret, salt, jwt, wx_token = secrets_list
env = {k: v for k, v in os.environ.items() if not k.lower().startswith((
    "invite_rotation_", "paicoding_", "paimall_", "pairesume_", "spring_",
    "mianjing_bay_", "wx_", "java_tool_options", "_java_options", "mysql_"))}
env.update({
    "WX_SECURITY_CHECK_TOKEN": wx_token,
    "PAICODING_DB_USERNAME": "brandqa",
    "PAICODING_DB_PASSWORD": db_secret,
    "PAICODING_DB_NAME": schema,
    "PAICODING_PASSWORD_SALT": salt,
    "PAICODING_JWT_SECRET": jwt,
    "PAICODING_REDIS_PASSWORD": redis_secret,
    "PAICODING_REDIS_HOST": "127.0.0.1",
    "PAICODING_ES_OPEN": "false",
})
with socket.socket() as a, socket.socket() as b, socket.socket() as c:
    for sock in (a, b, c):
        sock.bind(("127.0.0.1", 0))
    mysqlport, redisport, appport = [sock.getsockname()[1] for sock in (a, b, c)]
result["ports"] = {"app": appport, "mysql": mysqlport, "redis": redisport}
base = f"http://127.0.0.1:{appport}"
address = f"127.0.0.1:{mysqlport}"
env.update({key: address for key in (
    "PAICODING_DB_ADDRESS", "PAICODING_DB_MASTER_ADDRESS", "PAICODING_DB_SLAVE_ADDRESS")})


def record(name, ok):
    result["checks"][name] = bool(ok)
    print(name, "PASS" if ok else "FAIL", flush=True)


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def log_process(name, command):
    with (temp / (name + ".log")).open("wb") as log:
        child = subprocess.Popen([str(x) for x in command], stdout=log, stderr=subprocess.STDOUT,
                                 cwd=temp, env=env, creationflags=hidden)
    procs.append(child)
    return child


def wait_port(port, child, timeout):
    stop = time.monotonic() + timeout
    while time.monotonic() < stop and child.poll() is None:
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=.5):
                return
        except OSError:
            time.sleep(.25)
    raise RuntimeError(f"local port {port} did not open")


def sql(query, for_db=True):
    args = [str(mysqlcli), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1",
            f"--port={mysqlport}", "--user=root", "--default-character-set=utf8mb4",
            "--batch", "--skip-column-names"]
    if for_db:
        args.append(schema)
    completed = subprocess.run(args, input=query.encode("utf-8"), capture_output=True,
                               cwd=temp, env=env, timeout=30, creationflags=hidden)
    if completed.returncode:
        message = completed.stderr.decode("utf-8", "replace")[:500]
        raise RuntimeError("MySQL query failed: " + message)
    return completed.stdout.decode("utf-8").strip()


def sql_table(query):
    if query.startswith("EXPLAIN "):
        query = "EXPLAIN FORMAT=TRADITIONAL " + query[len("EXPLAIN "):]
    args = [str(mysqlcli), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1",
            f"--port={mysqlport}", "--user=root", "--default-character-set=utf8mb4",
            "--batch", schema]
    completed = subprocess.run(args, input=query.encode("utf-8"), capture_output=True,
                               cwd=temp, env=env, timeout=30, creationflags=hidden)
    if completed.returncode:
        raise RuntimeError("MySQL EXPLAIN failed: " + completed.stderr.decode("utf-8", "replace")[:500])
    return completed.stdout.decode("utf-8").strip()


def web(opener, path, *, form=None, body=None, endpoint=None, extra_headers=None):
    headers = {"User-Agent": "Mozilla/5.0 Stage3 QA", "Accept": "*/*"}
    headers.update(extra_headers or {})
    payload = None
    if form is not None:
        headers["X-Requested-With"] = "XMLHttpRequest"
        payload = urlencode(form).encode()
    if body is not None:
        payload = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    with opener.open(Request((endpoint or base) + path, data=payload, headers=headers), timeout=30) as response:
        return response.read().decode("utf-8", "replace")


def payload(text):
    data = json.loads(text)
    require(data.get("status", {}).get("code") == 0, f"unexpected business error: {data.get('status')}")
    return data["result"]


def okay(data):
    return data.get("status", {}).get("code") == 0


def code(data):
    return data.get("status", {}).get("code")


def client():
    return build_opener(ProxyHandler({}), HTTPCookieProcessor(http.cookiejar.CookieJar()))


def login(browser, username):
    require(payload(web(browser, "/login/username",
                        form={"username": username, "password": salt})) is True, "login failed")


def api_get(browser, path, params=None):
    suffix = "?" + urlencode(params) if params else ""
    try:
        return json.loads(web(browser, path + suffix))
    except HTTPError as error:
        return http_error_response(error)


def api_post(browser, path, body):
    try:
        return json.loads(web(browser, path, body=body))
    except HTTPError as error:
        return http_error_response(error)


def http_error_response(error):
    body = error.read().decode("utf-8", "replace")
    try:
        return json.loads(body)
    except ValueError:
        return {"status": {"code": error.code, "msg": "HTTP " + str(error.code)}}


def as_long(value):
    return int(str(value))


def date_scalar(sql_text):
    value = sql(sql_text)
    return "" if value in ("", "NULL", "None") else value


try:
    current = repo / "mianjing-bay-web/target/surefire-reports"
    report = next(current.glob("TEST-*SeoInjectServiceTest.xml"), None)
    require(report is not None, "Run Java 8 tests first to produce a Surefire classpath report")
    metadata = ElementTree.parse(report)
    classpath = metadata.find(".//property[@name='java.class.path']").get("value").split(os.pathsep)
    jars = [Path(p).as_uri() for p in classpath if p.endswith(".jar") and Path(p).is_file()]
    modules = ("web", "ui", "service", "core", "api")
    classes = [repo / f"mianjing-bay-{module}/target/classes" for module in modules]
    require((classes[0] / "mianjingbay/forum/web/MianjingBayApplication.class").is_file(),
            "web classes are missing")
    class_path = "Class-Path: " + " ".join([temp.as_uri() + "/"] + [path.as_uri() + "/" for path in classes] + jars)
    manifest = "\r\n ".join(class_path[0:66] if i == 0 else class_path[i:i + 66]
                              for i in range(0, len(class_path), 66))
    jar = temp / "classpath.jar"
    with zipfile.ZipFile(jar, "x") as output:
        output.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\n{manifest}\r\n\r\n")

    dbdata = temp / "db"
    initialization = log_process("mysql-init", [mysqlsrv, "--no-defaults", "--initialize-insecure",
                                                f"--datadir={dbdata}", "--console"])
    require(initialization.wait(timeout=90) == 0, "mysql initialize failed")
    db = log_process("mysql", [mysqlsrv, "--no-defaults", f"--datadir={dbdata}", "--bind-address=127.0.0.1",
                                f"--port={mysqlport}", "--mysqlx=OFF", "--console"])
    wait_port(mysqlport, db, 50)
    require(db.poll() is None and Path(sql("SELECT @@datadir;", False).replace("\\\\", "\\")).resolve() == dbdata.resolve(),
            "MySQL datadir mismatch")
    own_server = True
    sql(f"CREATE USER 'brandqa'@'localhost' IDENTIFIED BY '{db_secret}'; GRANT ALL ON {schema}.* TO 'brandqa'@'localhost';", False)
    require(sql(f"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='{schema}';", False) == "0",
            "QA schema is not empty")
    rconf = temp / "redis.conf"
    rconf.write_text(f'bind 127.0.0.1\nport {redisport}\nprotected-mode yes\nrequirepass {redis_secret}\nsave ""\nappendonly no\n',
                     encoding="ascii")
    cache = log_process("redis", [redis, rconf])
    wait_port(redisport, cache, 20)
    app = log_process("application", [java, "-Dfile.encoding=UTF-8", "-Dspring.devtools.restart.enabled=false",
                                     "-cp", jar, "mianjingbay.forum.web.MianjingBayApplication",
                                     "--server.address=127.0.0.1", f"--server.port={appport}",
                                     f"--spring.redis.port={redisport}", "--management.server.port=-1",
                                     "--spring.devtools.restart.enabled=false", "--spring.devtools.livereload.enabled=false",
                                     "--spring.mail.host=127.0.0.1", "--spring.mail.port=1"])
    wait_port(appport, app, 95)
    stop = time.monotonic() + 55
    while app.poll() is None and time.monotonic() < stop:
        if "Started MianjingBayApplication" in (temp / "application.log").read_text(encoding="utf-8", errors="replace"):
            time.sleep(.5)
            break
        time.sleep(.3)
    require(app.poll() is None, "Spring Boot did not finish startup")
    record("empty_database_58_changesets", sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "58")
    record("all_four_domain_tables_exist", sql(
        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
        "AND table_name IN ('company','job_position','experience_meta','experience_round');") == "4")
    record("ordinary_articles_have_no_experience_rows", sql(
        "SELECT COUNT(*) FROM experience_meta;") == "0")

    author_id, reader_id, admin_id = 701, 702, 703

    def fixture(user_id, name, role):
        digest = hashlib.md5((salt[:3] + salt + salt[3:]).encode()).hexdigest()
        sql(f"INSERT INTO user (id,user_name,password,login_type) VALUES ({user_id},'{name}','{digest}',1); "
            f"INSERT INTO user_info (user_id,user_name,photo,profile,user_role,ip) VALUES ({user_id},'{name}',"
            f"'/img/default-avatar.svg','Stage 3 isolated fixture',{role},'{{}}');")

    fixture(author_id, "stage3-author", 0)
    fixture(reader_id, "stage3-reader", 0)
    fixture(admin_id, "stage3-admin", 1)
    author, reader, admin = client(), client(), client()
    login(author, "stage3-author")
    login(reader, "stage3-reader")
    login(admin, "stage3-admin")
    category_id = int(sql("SELECT MIN(id) FROM category;"))
    tag_ids = [int(x) for x in sql("SELECT id FROM tag ORDER BY id LIMIT 2;").splitlines()]
    require(tag_ids, "seed tags are missing")

    # 公司与岗位维护、归一化判重和权限。
    company_resp = api_post(admin, "/api/admin/experience/company/save", {"name": "星河科技", "enabled": True})
    company = payload(json.dumps(company_resp))
    company_id = as_long(company["id"])
    duplicate_company = api_post(admin, "/api/admin/experience/company/save", {"name": "  星河科技  ", "enabled": True})
    record("company_create_and_normalized_duplicate", company.get("name") == "星河科技" and not okay(duplicate_company))
    job_resp = api_post(admin, "/api/admin/experience/job/save",
                        {"name": "Java 后端开发", "categoryCode": "backend", "enabled": True})
    job = payload(json.dumps(job_resp))
    job_id = as_long(job["id"])
    record("job_create_with_category", job.get("name") == "Java 后端开发" and job.get("categoryLabel") == "后端开发")
    invalid_job = api_post(admin, "/api/admin/experience/job/save",
                           {"name": "未知岗位", "categoryCode": "not-a-category", "enabled": True})
    forbidden_company = api_post(author, "/api/admin/experience/company/save", {"name": "越权公司", "enabled": True})
    record("invalid_category_and_non_admin_rejected", not okay(invalid_job) and not okay(forbidden_company)
           and sql("SELECT COUNT(*) FROM company WHERE company_name='越权公司';") == "0")
    options = payload(web(client(), "/article/experience/api/options"))
    record("public_options_include_active_company_and_enums",
           any(as_long(item["id"]) == company_id for item in options["companies"])
           and any(item["code"] == "technical" and item["label"] == "技术面" for item in options["stages"]))
    private_pages = (web(author, "/article/experience/mine"), web(author, "/article/experience/edit"),
                     web(admin, "/admin-view/experience"))
    try:
        web(author, "/admin-view/experience")
        admin_page_blocked = False
    except HTTPError as error:
        admin_page_blocked = error.code in (401, 403)
    record("mine_edit_and_admin_pages_render_with_route_guard",
           "我的面经" in private_pages[0] and "正文 Markdown" in private_pages[1]
           and "/editormd/editormd.js" in private_pages[1] and "面经管理" in private_pages[2]
           and admin_page_blocked)

    def article_body(title, action="save", marker="BODY_MAIN"):
        return {
            "title": title, "shortTitle": title[:30], "summary": "阶段三合成验收摘要",
            "content": "SYNTHETIC_STAGE3\n\n" + marker + "\n\n" + ("仅供隔离验收的正文内容。" * 35),
            "categoryId": category_id, "tagIds": tag_ids[:1], "source": 2,
            "articleType": "BLOG", "urlSlug": "", "actionType": action,
            "experience": None, "rounds": [],
        }

    def full_meta(cid=None, jid=None):
        return {"companyId": cid or company_id, "jobPositionId": jid or job_id,
                "recruitType": "campus", "batchYear": 2027, "season": "fall",
                "overallResult": "passed", "difficulty": 4}

    def full_rounds():
        return [{"stageCode": "technical", "roundResult": "passed"},
                {"stageCode": "technical", "roundResult": "passed"},
                {"stageCode": "hr", "roundResult": None}]

    def save_as(browser, body):
        return api_post(browser, "/article/experience/api/save", body)

    def article_state(article_id):
        row = sql("SELECT CONCAT_WS('|',a.status,a.deleted,COALESCE(a.review_required,0),"
                  "COALESCE(a.published_once,0),em.version,COALESCE(DATE_FORMAT(em.first_published_at,'%Y-%m-%d %H:%i:%s.%f'),'')) "
                  "FROM article a JOIN experience_meta em ON em.article_id=a.id WHERE a.id=" + str(article_id) + ";")
        parts = row.split("|")
        return {"status": int(parts[0]), "deleted": int(parts[1]), "review_required": int(parts[2]),
                "published_once": int(parts[3]), "version": int(parts[4]), "first_published_at": parts[5] if len(parts) > 5 else ""}

    def public_list(params, browser=None):
        return api_get(browser or client(), "/article/experience/api/list", params)

    def write_counts():
        return sql("SELECT (SELECT COUNT(*) FROM article),(SELECT COUNT(*) FROM article_detail),"
                   "(SELECT COUNT(*) FROM experience_meta),(SELECT COUNT(*) FROM experience_round),"
                   "(SELECT COUNT(*) FROM content_slug_claim),(SELECT COUNT(*) FROM experience_search_outbox),"
                   "(SELECT COUNT(*) FROM experience_publish_event);")
    initial = write_counts()
    for field, value in (("categoryId", 99999991), ("tagIds", [99999992])):
        bad = article_body("无效字典检查", "post", "INVALID_DICTIONARY_BODY")
        bad.update({"experience": full_meta(), "rounds": full_rounds(), field: value})
        record("invalid_dictionary_no_side_effects_" + field, not okay(save_as(author, bad)) and write_counts() == initial)
    main_payload = article_body("星河科技 Java 后端秋招面经")
    draft_resp = save_as(author, main_payload)
    main_id = as_long(payload(json.dumps(draft_resp))["articleId"])
    main_slug = payload(json.dumps(draft_resp))["urlSlug"]
    main_state = article_state(main_id)
    record("incomplete_draft_creates_article_and_meta_v1",
           main_state["status"] == 0 and main_state["version"] == 1 and main_state["first_published_at"] == ""
           and sql(f"SELECT COUNT(*) FROM article_detail WHERE article_id={main_id};") == "1"
           and sql(f"SELECT COUNT(*) FROM experience_round WHERE article_id={main_id};") == "0")

    invalid_update = article_body("星河科技 Java 后端秋招面经", "save", "BODY_MAIN")
    invalid_update.update({"articleId": main_id, "expectedVersion": 1, "experience": dict(full_meta(), difficulty=6),
                           "rounds": []})
    invalid_resp = save_as(author, invalid_update)
    record("invalid_difficulty_rejected_without_version_change",
           not okay(invalid_resp) and article_state(main_id)["version"] == 1)

    incomplete_submit = article_body("星河科技 Java 后端秋招面经", "post", "BODY_MAIN")
    incomplete_submit.update({"articleId": main_id, "expectedVersion": 1, "experience": {}, "rounds": []})
    incomplete_resp = save_as(author, incomplete_submit)
    record("incomplete_submission_rejected", not okay(incomplete_resp) and article_state(main_id)["status"] == 0)

    submitted = article_body("星河科技 Java 后端秋招面经", "post", "BODY_MAIN")
    submitted.update({"articleId": main_id, "expectedVersion": 1, "experience": full_meta(), "rounds": full_rounds()})
    submitted_resp = save_as(author, submitted)
    require(okay(submitted_resp), "complete submission failed: " + str(submitted_resp.get("status")))
    main_state = article_state(main_id)
    round_orders = sql(f"SELECT GROUP_CONCAT(CONCAT(display_order,':',stage_code,':',stage_order,':',COALESCE(round_result,'-')) ORDER BY display_order) "
                       f"FROM experience_round WHERE article_id={main_id};")
    record("ordinary_author_submission_waits_for_review",
           main_state["status"] == 2 and main_state["version"] == 2 and main_state["first_published_at"] == ""
           and round_orders == "1:technical:1:passed,2:technical:2:passed,3:hr:1:-")
    before_public = public_list({"companyId": company_id, "roundStage": "technical", "roundOrder": 2})
    record("pending_experience_absent_from_public_filter",
           okay(before_public) and int(before_public["result"]["total"]) == 0
           and main_slug not in web(client(), "/sitemap.xml"))

    generic_post = article_body("普通入口试图绕过面经校验", "post", "BYPASS_MARKER")
    generic_post.update({"articleId": main_id, "expectedVersion": 2, "experience": {"difficulty": 1}, "rounds": []})
    generic_resp = api_post(author, "/article/api/post", generic_post)
    admin_old_resp = api_post(admin, "/api/admin/article/update",
                              {"articleId": main_id, "status": 1, "title": "旧后台试图直接上线"})
    record("old_author_and_admin_endpoints_cannot_bypass_experience",
           not okay(generic_resp) and not okay(admin_old_resp) and article_state(main_id)["status"] == 2
           and sql(f"SELECT title FROM article WHERE id={main_id};") == "星河科技 Java 后端秋招面经")

    admin_preview = payload(web(admin, f"/api/admin/article/detail?articleId={main_id}"))
    record("reviewer_admin_preview_has_body_and_rounds",
           "BODY_MAIN" in admin_preview["content"]
           and as_long(admin_preview.get("experience", {}).get("meta", {}).get("version")) == 2
           and len(admin_preview["experience"]["rounds"]) == 3)

    approve = api_post(admin, "/api/admin/experience/review",
                       {"articleId": main_id, "expectedVersion": 2, "action": "approve"})
    require(okay(approve), "approval failed: " + str(approve.get("status")))
    main_state = article_state(main_id)
    first_time = main_state["first_published_at"]
    record("first_approval_publishes_and_records_first_time",
           main_state["status"] == 1 and main_state["published_once"] == 1 and main_state["version"] == 3
           and bool(first_time))
    repeat_approve = api_post(admin, "/api/admin/experience/review",
                              {"articleId": main_id, "expectedVersion": 3, "action": "approve"})
    stale_approve = api_post(admin, "/api/admin/experience/review",
                             {"articleId": main_id, "expectedVersion": 2, "action": "approve"})
    record("repeat_approval_is_noop_and_stale_approval_conflicts",
           okay(repeat_approve) and code(stale_approve) == 100409001
           and article_state(main_id)["version"] == 3 and article_state(main_id)["first_published_at"] == first_time)

    filtered = public_list({"companyId": company_id, "jobPositionId": job_id, "recruitType": "campus",
                            "batchYear": 2027, "season": "fall", "overallResult": "passed", "difficulty": 4,
                            "roundStage": "technical", "roundOrder": 2, "roundResult": "passed"})
    fp = payload(json.dumps(filtered))
    record("combined_filter_returns_one_despite_two_matching_technical_rounds",
           int(fp["total"]) == 1 and len(fp["list"]) == 1 and as_long(fp["list"][0]["articleId"]) == main_id
           and len(fp["list"][0]["rounds"]) == 3)
    anonymous_rounds = public_list({"roundStage": "technical", "roundOrder": 2})
    record("stage_only_filter_still_deduplicates_rounds",
           okay(anonymous_rounds) and int(anonymous_rounds["result"]["total"]) == 1)
    # 本轮专用 Redis，只移除合成面经对应的统计键，验证历史阅读数回源加一。
    sql(f"INSERT INTO read_count(document_type,document_id,cnt) VALUES(1,{main_id},169) ON DUPLICATE KEY UPDATE cnt=169;")
    with socket.create_connection(("127.0.0.1",redisport),timeout=3) as conn:
        conn.sendall(f"AUTH {redis_secret}\r\nDEL pai_article_statistic_{main_id}\r\n".encode())
        with conn.makefile("rb") as reply:
            require(reply.readline().strip() == b"+OK" and reply.readline().startswith(b":"), "isolated Redis reset failed")
    detail_json = payload(web(client(), f"/article/api/data/detail/{main_id}"))
    record("cold_read_count_restored_then_incremented", int(detail_json["article"]["count"]["readCount"]) == 170)
    api_meta = detail_json["article"]["experience"]["meta"]
    record("public_detail_reuses_article_and_exposes_structured_meta",
           "BODY_MAIN" in detail_json["article"]["content"]
           and as_long(api_meta["version"]) == 3 and api_meta.get("companyName") == "星河科技"
           and len(detail_json["article"]["experience"]["rounds"]) == 3)
    detail_page = web(client(), "/" + main_slug)
    list_page = web(client(), "/article/experience")
    record("web_pages_render_experience_shell_and_structured_detail",
           "面试概况" in detail_page and detail_page.index("面试概况") < detail_page.index('id="highlightRelocation"') and "星河科技" in detail_page and "技术二面" in detail_page
           and "面经库" in list_page and "/js/biz/experience.js" in list_page)

    comment_resp = api_post(reader, "/comment/api/post",
                            {"articleId": main_id, "commentContent": "STAGE3_READER_COMMENT_QA", "skipAiTrigger": True})
    favor_resp = json.loads(web(reader, f"/article/api/favor?articleId={main_id}&type=3"))
    record("comments_and_collections_work_for_online_experience",
           okay(comment_resp) and okay(favor_resp)
           and sql(f"SELECT COUNT(*) FROM comment WHERE article_id={main_id} AND content='STAGE3_READER_COMMENT_QA';") == "1"
           and sql(f"SELECT COUNT(*) FROM user_foot WHERE document_id={main_id} AND user_id={reader_id} AND collection_stat=1;") == "1")

    offline = api_post(admin, "/api/admin/experience/review",
                       {"articleId": main_id, "expectedVersion": 3, "action": "offline"})
    require(okay(offline), "offline failed")
    main_state = article_state(main_id)
    public_after_offline = public_list({"companyId": company_id})
    owner_detail = json.loads(web(author, f"/article/api/data/detail/{main_id}"))
    reader_detail = json.loads(web(reader, f"/article/api/data/detail/{main_id}"))
    comments_after = web(client(), f"/comment/api/list?articleId={main_id}")
    record("managed_offline_hides_every_public_path_but_keeps_owner_preview",
           main_state["status"] == 0 and main_state["review_required"] == 1
           and int(public_after_offline["result"]["total"]) == 0
           and not okay(reader_detail) and "BODY_MAIN" not in json.dumps(reader_detail)
           and "BODY_MAIN" in json.dumps(owner_detail, ensure_ascii=False)
           and "STAGE3_READER_COMMENT_QA" not in comments_after
           and main_slug not in web(client(), "/sitemap.xml")
           and "星河科技 Java 后端秋招面经" not in web(client(), "/llms.txt"))

    resubmit = article_body("星河科技 Java 后端秋招面经", "post", "BODY_MAIN")
    resubmit.update({"articleId": main_id, "expectedVersion": 4, "experience": full_meta(), "rounds": full_rounds()})
    resubmit_resp = save_as(author, resubmit)
    record("author_can_resubmit_managed_offline_without_clearing_review_gate",
           okay(resubmit_resp) and article_state(main_id)["status"] == 2
           and article_state(main_id)["version"] == 5 and article_state(main_id)["first_published_at"] == first_time)
    approve_again = api_post(admin, "/api/admin/experience/review",
                             {"articleId": main_id, "expectedVersion": 5, "action": "approve"})
    record("reapproval_keeps_first_published_time",
           okay(approve_again) and article_state(main_id)["status"] == 1
           and article_state(main_id)["version"] == 6 and article_state(main_id)["first_published_at"] == first_time)

    edited = article_body("星河科技 Java 后端秋招面经 · 修订", "post", "EDITED_BODY_STAGE3")
    edited.update({"articleId": main_id, "expectedVersion": 6, "experience": full_meta(),
                   "rounds": [{"stageCode": "written", "roundResult": "passed"},
                              {"stageCode": "technical", "roundResult": "passed"},
                              {"stageCode": "hr", "roundResult": "unknown"},
                              {"stageCode": "technical", "roundResult": "passed"}]})
    edit_resp = save_as(author, edited)
    reordered = sql(f"SELECT GROUP_CONCAT(CONCAT(display_order,':',stage_code,':',stage_order) ORDER BY display_order) "
                    f"FROM experience_round WHERE article_id={main_id};")
    hidden_review = public_list({"companyId": company_id})
    record("online_edit_pauses_public_and_recomputes_round_orders",
           okay(edit_resp) and article_state(main_id)["status"] == 2 and article_state(main_id)["version"] == 7
           and article_state(main_id)["first_published_at"] == first_time
           and reordered == "1:written:1,2:technical:1,3:hr:1,4:technical:2"
           and int(hidden_review["result"]["total"]) == 0 and sql(f"SELECT url_slug FROM article WHERE id={main_id};") == main_slug)
    final_approve = api_post(admin, "/api/admin/experience/review",
                             {"articleId": main_id, "expectedVersion": 7, "action": "approve"})
    require(okay(final_approve), "final approve failed")
    record("edit_approval_preserves_first_published_and_slug",
           article_state(main_id)["status"] == 1 and article_state(main_id)["version"] == 8
           and article_state(main_id)["first_published_at"] == first_time
           and sql(f"SELECT url_slug FROM article WHERE id={main_id};") == main_slug)

    stale_edit = article_body("过期编辑不允许覆盖", "save", "STALE_EDIT")
    stale_edit.update({"articleId": main_id, "expectedVersion": 7, "experience": full_meta(), "rounds": full_rounds()})
    stale_edit_resp = save_as(author, stale_edit)
    record("stale_edit_conflicts_and_does_not_overwrite",
           code(stale_edit_resp) == 100409001 and article_state(main_id)["version"] == 8
           and sql(f"SELECT title FROM article WHERE id={main_id};") == "星河科技 Java 后端秋招面经 · 修订")

    # 同时提交两个携带相同版本的真实请求，只允许一个获胜。
    concurrent_a, concurrent_b = client(), client()
    login(concurrent_a, "stage3-author")
    login(concurrent_b, "stage3-author")
    concurrent_payloads = []
    for i, marker in enumerate(("CONCURRENT_A", "CONCURRENT_B")):
        item = article_body("并发保存胜者标记" + marker[-1], "save", marker)
        item.update({"articleId": main_id, "expectedVersion": 8, "experience": full_meta(),
                     "rounds": [{"stageCode": "technical", "roundResult": "passed"}] if i == 0 else full_rounds()})
        concurrent_payloads.append(item)
    barrier = Barrier(2)

    def concurrent_save(index):
        opener = concurrent_a if index == 0 else concurrent_b
        barrier.wait(timeout=10)
        return save_as(opener, concurrent_payloads[index])

    with ThreadPoolExecutor(max_workers=2) as pool:
        race = list(pool.map(concurrent_save, range(2)))
    winners = [i for i, response in enumerate(race) if okay(response)]
    losers = [response for response in race if not okay(response)]
    winner_title = concurrent_payloads[winners[0]]["title"] if len(winners) == 1 else ""
    record("concurrent_edit_same_version_has_exactly_one_winner",
           len(winners) == 1 and len(losers) == 1 and code(losers[0]) == 100409001
           and article_state(main_id)["version"] == 9
           and sql(f"SELECT title FROM article WHERE id={main_id};") == winner_title
           and int(sql(f"SELECT COUNT(*) FROM experience_round WHERE article_id={main_id};")) ==
           (1 if winners[0] == 0 else 3))

    # 同一账号新开会话可能使旧会话退出，因此后续继续使用重新登录后的作者会话。
    author = client()
    login(author, "stage3-author")
    mine_all = api_get(author, "/article/experience/api/mine", {"bucket": "all", "size": 20})
    mine_drafts = api_get(author, "/article/experience/api/mine", {"bucket": "draft", "size": 20})
    record("my_experiences_are_owner_scoped_and_include_new_draft_bucket",
           okay(mine_all) and any(as_long(x["articleId"]) == main_id for x in mine_all["result"]["list"])
           and any(as_long(x["articleId"]) == main_id for x in mine_drafts["result"]["list"])
           and int(api_get(reader, "/article/experience/api/mine", {"bucket": "all"})["result"]["total"]) == 0)
    delete_stale = api_post(author, "/article/experience/api/delete", {"articleId": main_id, "expectedVersion": 8})
    delete_ok = api_post(author, "/article/experience/api/delete", {"articleId": main_id, "expectedVersion": 9})
    after_delete = api_get(author, "/article/experience/api/mine", {"bucket": "all", "size": 20})
    record("delete_requires_current_version_and_removes_from_public_and_mine",
           code(delete_stale) == 100409001 and okay(delete_ok) and article_state(main_id)["deleted"] == 1
           and article_state(main_id)["version"] == 10
           and article_state(main_id)["first_published_at"] == first_time
           and not any(as_long(x["articleId"]) == main_id for x in after_delete["result"]["list"])
           and int(public_list({"companyId": company_id})["result"]["total"]) == 0)

    # 小程序发布面经草稿时必须走结构化校验并保留元数据。
    mini_company = payload(json.dumps(api_post(admin, "/api/admin/experience/company/save",
                                               {"name": "迷你测试公司", "enabled": True})))
    mini_job = payload(json.dumps(api_post(admin, "/api/admin/experience/job/save",
                                           {"name": "迷你测试岗位", "categoryCode": "backend", "enabled": True})))
    mini_payload = article_body("小程序保留结构化元数据", "save", "MINI_BODY")
    mini_payload.update({"experience": full_meta(as_long(mini_company["id"]), as_long(mini_job["id"])),
                         "rounds": [{"stageCode": "technical", "roundResult": "passed"},
                                    {"stageCode": "technical", "roundResult": "passed"},
                                    {"stageCode": "hr", "roundResult": None}]})
    mini_saved = save_as(author, mini_payload)
    mini_id = as_long(payload(json.dumps(mini_saved))["articleId"])
    mini_token = payload(web(client(), "/mini/api/auth/login/pwd",
                             body={"username": "stage3-author", "password": salt}))["authorizationValue"]
    mini_pub = payload(web(client(), f"/mini/api/user/articles/{mini_id}/publish", body={},
                           extra_headers={"Authorization": mini_token}))
    mini_state = article_state(mini_id)
    record("mini_draft_publish_uses_experience_flow_and_preserves_meta",
           as_long(mini_pub["articleId"]) == mini_id and mini_state["status"] == 2 and mini_state["version"] == 2
           and sql(f"SELECT company_id FROM experience_meta WHERE article_id={mini_id};") == str(as_long(mini_company["id"]))
           and sql(f"SELECT COUNT(*) FROM experience_round WHERE article_id={mini_id};") == "3"
           and sql(f"SELECT title FROM article WHERE id={mini_id};") == "小程序保留结构化元数据")
    mini_approve = api_post(admin, "/api/admin/experience/review",
                            {"articleId": mini_id, "expectedVersion": 2, "action": "approve"})
    require(okay(mini_approve), "mini experience approval failed")
    mini_filter = public_list({"companyId": as_long(mini_company["id"]), "roundStage": "technical",
                               "roundOrder": 2, "roundResult": "passed"})
    record("filter_technical_second_with_duplicate_passed_round_still_one_row",
           int(mini_filter["result"]["total"]) == 1
           and len(mini_filter["result"]["list"][0]["rounds"]) == 3
           and any(r["roundLabel"] == "技术二面" for r in mini_filter["result"]["list"][0]["rounds"]))

    # 可信管理员直接上线；后续用于回滚更新验证。
    admin_payload = article_body("管理员直接上线面经", "post", "ADMIN_DIRECT_BODY")
    admin_payload.update({"experience": full_meta(), "rounds": full_rounds(), "urlSlug": "admin-direct-stage3"})
    admin_create_resp = save_as(admin, admin_payload)
    require(okay(admin_create_resp), "trusted admin direct publish failed: " + str(admin_create_resp.get("status")))
    admin_article_id = as_long(payload(json.dumps(admin_create_resp))["articleId"])
    admin_state = article_state(admin_article_id)
    record("trusted_admin_direct_publish_sets_first_time_in_same_transaction",
           admin_state["status"] == 1 and admin_state["version"] == 1
           and admin_state["published_once"] == 1 and bool(admin_state["first_published_at"]))

    # 停用公司：新选择禁止，既有引用仍可送审和公开追溯。
    old_company = payload(json.dumps(api_post(admin, "/api/admin/experience/company/save",
                                              {"name": "将停用公司", "enabled": True})))
    old_company_id = as_long(old_company["id"])
    old_draft = article_body("引用停用公司的既有面经", "save", "DISABLED_OLD_BODY")
    old_draft.update({"experience": full_meta(old_company_id, job_id),
                      "rounds": [{"stageCode": "technical", "roundResult": "unknown"}]})
    old_draft_resp = save_as(author, old_draft)
    old_article_id = as_long(payload(json.dumps(old_draft_resp))["articleId"])
    disable = api_post(admin, "/api/admin/experience/company/save",
                       {"id": old_company_id, "name": "将停用公司", "enabled": False})
    active_options = payload(web(client(), "/article/experience/api/options"))
    new_disabled = article_body("新面经选择停用公司应失败", "save", "DISABLED_NEW")
    new_disabled.update({"experience": full_meta(old_company_id, job_id), "rounds": []})
    new_disabled_resp = save_as(author, new_disabled)
    old_submit = article_body("引用停用公司的既有面经", "post", "DISABLED_OLD_BODY")
    old_submit.update({"articleId": old_article_id, "expectedVersion": 1,
                       "experience": full_meta(old_company_id, job_id),
                       "rounds": [{"stageCode": "technical", "roundResult": "unknown"}]})
    old_submit_resp = save_as(author, old_submit)
    old_approve = api_post(admin, "/api/admin/experience/review",
                           {"articleId": old_article_id, "expectedVersion": 2, "action": "approve"})
    old_public = public_list({"companyId": old_company_id})
    record("disabled_company_blocks_new_choice_but_allows_existing_history",
           okay(disable) and not any(as_long(c["id"]) == old_company_id for c in active_options["companies"])
           and not okay(new_disabled_resp) and sql("SELECT COUNT(*) FROM article WHERE title='新面经选择停用公司应失败';") == "0"
           and okay(old_submit_resp) and okay(old_approve)
           and article_state(old_article_id)["status"] == 1
           and int(old_public["result"]["total"]) == 1 and "将停用公司" in web(client(), "/" + payload(json.dumps(old_draft_resp))["urlSlug"]))

    # 用真实数据库触发器让“最后一轮插入”失败，验证整笔写入回滚。
    tables = ("article", "article_detail", "article_tag", "content_slug_claim", "experience_meta", "experience_round")
    before_counts = {table: int(sql(f"SELECT COUNT(*) FROM {table};")) for table in tables}
    sql("CREATE TRIGGER fixture_fail_round BEFORE INSERT ON experience_round FOR EACH ROW "
        "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture round failure';")
    rollback_new = article_body("ROLLBACK_FAIL_FIXTURE", "post", "ROLLBACK_BODY")
    rollback_new.update({"experience": full_meta(), "rounds": full_rounds(), "urlSlug": "rollback-experience-qa"})
    rollback_new_resp = save_as(admin, rollback_new)
    sql("DROP TRIGGER fixture_fail_round;")
    after_counts = {table: int(sql(f"SELECT COUNT(*) FROM {table};")) for table in tables}
    record("last_round_failure_rolls_back_all_article_tables_and_slug_claim",
           not okay(rollback_new_resp) and before_counts == after_counts
           and sql("SELECT COUNT(*) FROM article WHERE title='ROLLBACK_FAIL_FIXTURE';") == "0")

    before_title = sql(f"SELECT title FROM article WHERE id={admin_article_id};")
    before_content = sql(f"SELECT content FROM article_detail WHERE article_id={admin_article_id} ORDER BY version DESC LIMIT 1;")
    before_rounds = sql(f"SELECT GROUP_CONCAT(CONCAT(stage_code,':',stage_order) ORDER BY display_order) FROM experience_round WHERE article_id={admin_article_id};")
    before_admin_state = article_state(admin_article_id)
    sql("CREATE TRIGGER fixture_fail_round BEFORE INSERT ON experience_round FOR EACH ROW "
        "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture round failure';")
    rollback_update = article_body("回滚更新不应提交", "post", "ROLLBACK_UPDATE_BODY")
    other_company = payload(json.dumps(api_post(admin, "/api/admin/experience/company/save",
                                                {"name": "回滚目标公司", "enabled": True})))
    rollback_update.update({"articleId": admin_article_id, "expectedVersion": 1,
                            "experience": full_meta(as_long(other_company["id"]), job_id),
                            "rounds": [{"stageCode": "hr", "roundResult": "passed"},
                                       {"stageCode": "technical", "roundResult": "passed"}]})
    rollback_update_resp = save_as(admin, rollback_update)
    sql("DROP TRIGGER fixture_fail_round;")
    record("existing_experience_update_rolls_back_article_meta_rounds_version_and_first_time",
           not okay(rollback_update_resp)
           and sql(f"SELECT title FROM article WHERE id={admin_article_id};") == before_title
           and sql(f"SELECT content FROM article_detail WHERE article_id={admin_article_id} ORDER BY version DESC LIMIT 1;") == before_content
           and article_state(admin_article_id) == before_admin_state
           and sql(f"SELECT company_id FROM experience_meta WHERE article_id={admin_article_id};") == str(company_id)
           and sql(f"SELECT GROUP_CONCAT(CONCAT(stage_code,':',stage_order) ORDER BY display_order) FROM experience_round WHERE article_id={admin_article_id};") == before_rounds)

    # 独立合成游标数据：55 条相同发布时间，验证超过 50 条和 (时间, ID) 稳定分页。
    cursor_company = payload(json.dumps(api_post(admin, "/api/admin/experience/company/save",
                                                 {"name": "游标测试公司", "enabled": True})))
    cursor_job = payload(json.dumps(api_post(admin, "/api/admin/experience/job/save",
                                             {"name": "游标测试岗位", "categoryCode": "backend", "enabled": True})))
    cursor_company_id, cursor_job_id = as_long(cursor_company["id"]), as_long(cursor_job["id"])
    article_values, meta_values, round_values = [], [], []
    for i in range(1, 56):
        article_id = 9000 + i
        article_values.append(
            f"({article_id},{author_id},1,'CURSOR_FIXTURE_{i:02d}','游标{i:02d}','stage3-cursor-{i:02d}',"
            f"'游标分页合成摘要 {i:02d}',{category_id},2,'1',1,0,0,1,0,0,1,0,NOW(),NOW())")
        meta_values.append(
            f"({article_id},{cursor_company_id},{cursor_job_id},'campus',2030,'spring','unknown',2,"
            f"'2026-12-01 10:00:00.000',1,NOW(),NOW())")
        round_values.append(f"({article_id},{i}, 'technical',1,'passed',NOW(),NOW())")
    sql("INSERT INTO article (id,user_id,article_type,title,short_title,url_slug,summary,category_id,source,source_url,"
        "offical_stat,topping_stat,cream_stat,status,read_type,review_required,published_once,deleted,create_time,update_time) VALUES "
        + ",".join(article_values) + ";")
    sql("INSERT INTO experience_meta (article_id,company_id,job_position_id,recruit_type,batch_year,season,overall_result,"
        "difficulty,first_published_at,version,create_time,update_time) VALUES " + ",".join(meta_values) + ";")
    sql("INSERT INTO experience_round (article_id,display_order,stage_code,stage_order,round_result,create_time,update_time) VALUES "
        + ",".join(round_values) + ";")
    cursor_page = public_list({"companyId": cursor_company_id, "jobPositionId": cursor_job_id,
                               "batchYear": 2030, "season": "spring", "size": 7})
    collected, seen_ids = [], set()
    pages = 0
    cursor = ""
    while True:
        params = {"companyId": cursor_company_id, "jobPositionId": cursor_job_id,
                  "batchYear": 2030, "season": "spring", "size": 7}
        if cursor:
            params["cursor"] = cursor
        page_resp = public_list(params)
        require(okay(page_resp), "cursor page request failed: " + str(page_resp.get("status")))
        page = page_resp["result"]
        require(int(page["total"]) == 55, "total count differs from exact filtered total")
        pages += 1
        for row in page["list"]:
            value = as_long(row["articleId"])
            require(value not in seen_ids, "duplicate article across cursor pages")
            seen_ids.add(value)
            collected.append(value)
        if not page["hasMore"]:
            require(not page.get("nextCursor"), "last page must not return a next cursor")
            break
        require(page.get("nextCursor"), "hasMore without nextCursor")
        cursor = page["nextCursor"]
        require(pages < 20, "cursor did not terminate")
    record("cursor_walks_more_than_50_rows_without_duplicates_or_omissions",
           len(collected) == 55 and collected == sorted(collected, reverse=True))
    record("cursor_same_timestamp_walk_has_expected_pages",
           pages == 8 and collected[0] == 9055 and collected[-1] == 9001)
    bad_cursor = public_list({"companyId": cursor_company_id, "cursor": "not-a-valid-cursor"})
    bad_difficulty = public_list({"difficulty": 6})
    bad_round = public_list({"roundStage": "technical"})
    bad_enum = public_list({"season": "winter"})
    empty_filter = public_list({"batchYear": 2099})
    record("invalid_filter_and_cursor_inputs_are_rejected",
           not okay(bad_cursor) and not okay(bad_difficulty) and not okay(bad_round) and not okay(bad_enum))
    record("empty_result_is_success_with_zero_total", okay(empty_filter)
           and int(empty_filter["result"]["total"]) == 0 and empty_filter["result"]["list"] == [])

    # 管理员删除，保留软删除记录。
    admin_delete = api_post(admin, "/api/admin/experience/delete",
                            {"articleId": admin_article_id, "expectedVersion": 1})
    admin_after = article_state(admin_article_id)
    record("admin_delete_is_versioned_soft_delete",
           okay(admin_delete) and admin_after["deleted"] == 1 and admin_after["version"] == 2
           and bool(admin_after["first_published_at"]))

    if "--benchmark" in sys.argv:
        # 独立基准数据：20,000 篇已公开合成面经，目标公司 400 篇，用于同环境索引前后对照。
        benchmark_companies = ",".join(
            f"('基准测试公司{i}','benchmark-company-{i}',1)" for i in range(8))
        sql("INSERT INTO company (company_name,normalized_name,enabled) VALUES " + benchmark_companies + ";")
        benchmark_company_ids = [int(x) for x in sql(
            "SELECT id FROM company WHERE normalized_name LIKE 'benchmark-company-%' ORDER BY id;").splitlines()]
        benchmark_jobs = ",".join(
            f"('基准测试岗位{i}','benchmark-job-{i}','backend',1)" for i in range(5))
        sql("INSERT INTO job_position (position_name,normalized_name,category_code,enabled) VALUES " + benchmark_jobs + ";")
        benchmark_job_ids = [int(x) for x in sql(
            "SELECT id FROM job_position WHERE normalized_name LIKE 'benchmark-job-%' ORDER BY id;").splitlines()]
        require(len(benchmark_company_ids) >= 8 and len(benchmark_job_ids) >= 5, "benchmark dimension rows missing")
        target_company_id = benchmark_company_ids[1]
        target_job_id = benchmark_job_ids[0]
        benchmark_total = 20000
        for start in range(1, benchmark_total + 1, 1000):
            article_rows, meta_rows, round_rows = [], [], []
            for i in range(start, min(start + 1000, benchmark_total + 1)):
                article_id = 100000 + i
                cid = target_company_id if i % 50 == 0 else benchmark_company_ids[2 + (i % 6)]
                jid = target_job_id if i % 5 == 0 else benchmark_job_ids[1 + (i % 4)]
                article_rows.append(
                    f"({article_id},{author_id},1,'BENCHMARK_EXPERIENCE_{i:05d}','基准{i:05d}',"
                    f"'benchmark-experience-{i:05d}','基准查询合成摘要 {i:05d}',{category_id},2,'1',"
                    f"1,0,0,1,0,0,1,0,DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE),"
                    f"DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE))")
                meta_rows.append(
                    f"({article_id},{cid},{jid},'campus',2028,'fall','unknown',3,"
                    f"DATE_SUB('2026-12-15 12:00:00.000', INTERVAL {i} MINUTE),1,"
                    f"DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE),"
                    f"DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE))")
                round_rows.append(
                    f"({article_id},1,'technical',{(i % 5) + 1},'passed',"
                    f"DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE),"
                    f"DATE_SUB('2026-12-15 12:00:00', INTERVAL {i} MINUTE))")
            sql("INSERT INTO article (id,user_id,article_type,title,short_title,url_slug,summary,category_id,source,source_url,"
                "offical_stat,topping_stat,cream_stat,status,read_type,review_required,published_once,deleted,create_time,update_time) VALUES "
                + ",".join(article_rows) + ";")
            sql("INSERT INTO experience_meta (article_id,company_id,job_position_id,recruit_type,batch_year,season,overall_result,"
                "difficulty,first_published_at,version,create_time,update_time) VALUES " + ",".join(meta_rows) + ";")
            sql("INSERT INTO experience_round (article_id,display_order,stage_code,stage_order,round_result,create_time,update_time) VALUES "
                + ",".join(round_rows) + ";")
        require(sql(f"SELECT COUNT(*) FROM experience_meta WHERE company_id={target_company_id};") == "400",
                "benchmark target distribution mismatch")
        sql("ANALYZE TABLE experience_meta, article, experience_round;")
        bench_client = client()
        bench_params = {"companyId": target_company_id, "size": 20}

        def percentile(samples, fraction):
            ordered = sorted(samples)
            index = max(0, min(len(ordered) - 1, int((len(ordered) - 1) * fraction)))
            return ordered[index]

        def measure_benchmark(variant, measured_requests=30, warmup_requests=8):
            for _ in range(warmup_requests):
                warm = public_list(bench_params, bench_client)
                require(okay(warm), "benchmark warmup failed")
            samples_ms, ids, total, hashes = [], None, None, []
            started = time.perf_counter()
            for _ in range(measured_requests):
                one_start = time.perf_counter()
                response = public_list(bench_params, bench_client)
                samples_ms.append((time.perf_counter() - one_start) * 1000)
                require(okay(response), "benchmark measured request failed")
                ids = [as_long(item["articleId"]) for item in response["result"]["list"]]
                total = int(response["result"]["total"])
                hashes.append(hashlib.sha256(json.dumps([total, ids]).encode()).hexdigest())
                require(hashes[-1] == hashes[0] and total == 400, "benchmark result changed between requests")
            elapsed = time.perf_counter() - started
            return {
                "variant": variant, "requests": measured_requests, "warmup": warmup_requests,
                "errors": 0, "duration_seconds": round(elapsed, 4),
                "throughput_rps": round(measured_requests / elapsed, 2),
                "avg_ms": round(statistics.mean(samples_ms), 3),
                "p50_ms": round(percentile(samples_ms, .50), 3),
                "p95_ms": round(percentile(samples_ms, .95), 3),
                "min_ms": round(min(samples_ms), 3), "max_ms": round(max(samples_ms), 3),
                "first_page_ids": ids, "total": total, "sample_ms": samples_ms, "sample_id_hashes": hashes,
            }

        # 与 ExperienceMetaMapper.listPublic 共用投影和可见性条件，首屏多查一行判断是否还有下一页。
        mapper = ElementTree.parse(repo / "mianjing-bay-service/src/main/resources/mapper/ExperienceMetaMapper.xml")
        projection = mapper.find(".//sql[@id='publicColumns']").text.strip()
        visibility = mapper.find(".//sql[@id='publicWhere']").text.strip()
        query_head = "EXPLAIN " + projection + " " + visibility
        query_tail = " ORDER BY em.first_published_at DESC, a.id DESC LIMIT 21;"
        baseline_plan_sql = query_head + f" AND em.company_id={target_company_id}" + query_tail
        benchmark_rounds = []
        baseline_explain = optimized_explain = None
        for round_no in range(1, 4):
            # MySQL 会复用该联合索引支持外键；临时移除外键只为构造同数据的无索引基线。
            sql("ALTER TABLE experience_meta DROP FOREIGN KEY fk_experience_company;")
            sql("ALTER TABLE experience_meta DROP INDEX idx_experience_company_published;")
            sql("ANALYZE TABLE experience_meta, article;")
            if round_no == 1:
                baseline_explain = sql_table(baseline_plan_sql)
            baseline_run = measure_benchmark("company_index_absent")
            sql("ALTER TABLE experience_meta ADD INDEX idx_experience_company_published "
                "(company_id, first_published_at, article_id);")
            sql("ALTER TABLE experience_meta ADD CONSTRAINT fk_experience_company "
                "FOREIGN KEY (company_id) REFERENCES company (id) ON DELETE RESTRICT;")
            sql("ANALYZE TABLE experience_meta, article;")
            if round_no == 1:
                optimized_explain = sql_table(baseline_plan_sql)
            optimized_run = measure_benchmark("company_index_present")
            require(baseline_run["first_page_ids"] == optimized_run["first_page_ids"]
                    and baseline_run["total"] == optimized_run["total"] == 400,
                    "index changed the API result")
            benchmark_rounds.append({"round": round_no, "without_company_index": baseline_run,
                                     "with_company_index": optimized_run})
        default_plan = sql_table(query_head + query_tail)
        round_plan = sql_table(query_head + " AND EXISTS ("
            "SELECT 1 FROM experience_round er WHERE er.article_id=em.article_id "
            "AND er.stage_code='technical' AND er.stage_order=2 AND er.round_result='passed')" + query_tail)
        result["benchmark"] = {
            "environment": {
                "platform": platform.platform(), "python": platform.python_version(),
                "cpu_count": os.cpu_count(), "java_home": os.environ.get("JAVA_HOME"),
                "concurrency": 1, "benchmark_rows": benchmark_total,
                "target_company_rows": 400, "target_company_share": "2%",
                "rounds_per_article": 1, "other_experience_rows": "functional fixtures only",
                "measured_requests_per_variant_per_round": 30, "warmup_requests_per_variant_per_round": 8,
            },
            "query": "/article/experience/api/list?companyId=<target>&size=20",
            "rounds": benchmark_rounds,
            "explain": {
                "company_sql": baseline_plan_sql,
                "company_without_company_index": baseline_explain,
                "company_with_company_index": optimized_explain,
                "default_latest": default_plan,
                "round_exists": round_plan,
            },
        }
        record("benchmark_index_on_off_rounds_return_identical_400_total_and_same_first_page",
               all(r["without_company_index"]["first_page_ids"] == r["with_company_index"]["first_page_ids"]
                   and r["without_company_index"]["total"] == 400 for r in benchmark_rounds))
        print("BENCHMARK_SUMMARY", json.dumps({
            "without_company_index": [r["without_company_index"] for r in benchmark_rounds],
            "with_company_index": [r["with_company_index"] for r in benchmark_rounds],
        }, ensure_ascii=False), flush=True)

    # 记录最终表数据规模，供文档与查询优化复现引用。
    result["scale"] = {table: int(sql(f"SELECT COUNT(*) FROM {table};")) for table in tables}
except Exception as exc:
    result["failure"] = {
        "type": type(exc).__name__,
        "message": str(exc)[:500],
        "line": [frame.lineno for frame in traceback.extract_tb(exc.__traceback__) if frame.filename == __file__],
    }
except BaseException as exc:
    result["failure"] = {"type": type(exc).__name__, "message": "fatal"}
finally:
    if locals().get("own_server") and locals().get("db") is not None and db.poll() is None:
        subprocess.run([str(mysqlbin / ("mysqladmin" + suffix)), "--no-defaults", "--protocol=TCP",
                        "--host=127.0.0.1", f"--port={mysqlport}", "--user=root", "shutdown"],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20, creationflags=hidden)
    for child in procs[::-1]:
        if child.poll() is None:
            child.terminate()
            try:
                child.wait(timeout=20)
            except subprocess.TimeoutExpired:
                child.kill()
                child.wait(timeout=10)
    result["all_started_processes_stopped"] = all(child.poll() is not None for child in procs)
    (temp / "outcome.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("checks:", len(result["checks"]), "failure:", result.get("failure"),
          "stopped:", result["all_started_processes_stopped"], flush=True)
    raise SystemExit(1 if not result["all_started_processes_stopped"] or result.get("failure")
                     or not all(result["checks"].values()) else 0)
