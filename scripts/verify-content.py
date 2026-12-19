from pathlib import Path
import base64
import http.client
import traceback
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
import hashlib, http.cookiejar, json, os, re, secrets, socket, subprocess, tempfile, time, zipfile
from urllib.parse import urlencode
from urllib.request import Request, ProxyHandler, HTTPCookieProcessor, build_opener
from xml.etree import ElementTree

repo = Path(__file__).resolve().parents[1]
if not __debug__:
    raise RuntimeError("Run without Python -O so safety assertions are active")
temp = Path(tempfile.mkdtemp(prefix="mianjing-content-"))
print("RUN_DIRECTORY", temp, flush=True)
result = {"checks": {}}
procs = []
hidden = getattr(subprocess, "CREATE_NO_WINDOW", 0)
suffix = ".exe" if os.name == "nt" else ""
mysqlbin = Path(os.environ["MYSQL_BIN"])
mysqlsrv = mysqlbin / ("mysqld" + suffix)
mysqlcli = mysqlbin / ("mysql" + suffix)
java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java" + suffix)
redis = Path(os.environ["REDIS_SERVER"])
schema = "mianjing_bay_content_qa"
user_secret, db_secret, redis_secret, salt, jwt = (secrets.token_hex(24) for _ in range(5))
env = {k:v for k,v in os.environ.items() if not k.lower().startswith(("invite_rotation_", "paicoding_", "paimall_", "pairesume_", "spring_", "mianjing_bay_", "wx_", "java_tool_options", "_java_options", "mysql_"))}
wx_token = secrets.token_hex(24)
env.update({"WX_SECURITY_CHECK_TOKEN":wx_token, "PAICODING_DB_USERNAME":"brandqa", "PAICODING_DB_PASSWORD":db_secret, "PAICODING_DB_NAME":schema,
            "PAICODING_PASSWORD_SALT":salt, "PAICODING_JWT_SECRET":jwt, "PAICODING_REDIS_PASSWORD":redis_secret,
            "PAICODING_REDIS_HOST":"127.0.0.1", "PAICODING_ES_OPEN":"false"})
with socket.socket() as a, socket.socket() as b, socket.socket() as c, socket.socket() as d:
    for sock in (a,b,c,d):
        sock.bind(("127.0.0.1", 0))
    mysqlport, redisport, appport, app_port_two = [sock.getsockname()[1] for sock in (a,b,c,d)]
result["ports"] = {"app":appport, "mysql":mysqlport, "redis":redisport}
base = f"http://127.0.0.1:{appport}"
db_address = f"127.0.0.1:{mysqlport}"
env.update({key:db_address for key in ("PAICODING_DB_ADDRESS","PAICODING_DB_MASTER_ADDRESS","PAICODING_DB_SLAVE_ADDRESS")})

def log_process(name, command, run_env=None):
    with (temp / (name + ".log")).open("wb") as log:
        child = subprocess.Popen([str(x) for x in command], stdout=log, stderr=subprocess.STDOUT, cwd=temp,
                                 env=env if run_env is None else run_env, creationflags=hidden)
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
    args = [str(mysqlcli), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}",
            "--user=root", "--default-character-set=utf8mb4", "--batch", "--skip-column-names"]
    if for_db:
        args.append(schema)
    cmd = subprocess.run(args, input=query.encode("utf-8"), capture_output=True, cwd=temp, env=env, timeout=20, creationflags=hidden)
    if cmd.returncode:
        err = re.search(rb"ERROR [0-9]+",cmd.stderr)
        raise RuntimeError(f"MySQL query failed ({err[0].decode() if err else cmd.returncode})")
    return cmd.stdout.decode("utf-8").strip()

def record(name, ok):
    result["checks"][name] = bool(ok)
    print(name, "PASS" if ok else "FAIL", flush=True)

def web(opener, path, *, form=None, body=None, endpoint=None, extra_headers=None):
    headers = {"User-Agent": "Mozilla/5.0 Stage21 QA", "Accept": "*/*"}
    headers.update(extra_headers or {})
    payload = None
    if form is not None:
        headers["X-Requested-With"] = "XMLHttpRequest"
        payload = urlencode(form).encode()
    if body is not None:
        payload = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    try:
        with opener.open(Request((endpoint or base) + path, data=payload, headers=headers), timeout=25) as response:
            return response.read().decode("utf-8", "replace")
    except Exception as exc:
        raise RuntimeError(f"Request failed at {path.split(chr(63))[0]} ({getattr(exc, 'code', type(exc).__name__)})") from None

def payload(text):
    data = json.loads(text)
    code = data["status"]["code"]
    if code != 0:
        raise RuntimeError(f"unexpected app business code {code}")
    return data["result"]

try:
    current = repo / "mianjing-bay-web/target/surefire-reports"
    report = next(current.glob("TEST-*SeoInjectServiceTest.xml"), None)
    if report:
        metadata = ElementTree.parse(report)
        classpath = metadata.find(".//property[@name='java.class.path']").get("value").split(os.pathsep)
        jars = [Path(p).as_uri() for p in classpath if p.endswith(".jar") and Path(p).is_file()]
    else:
        raise RuntimeError("Run the Java 8 core tests first")
    modules = ("web","ui","service","core","api")
    classes = [repo / f"mianjing-bay-{module}/target/classes" for module in modules]
    assert (classes[0] / "mianjingbay/forum/web/MianjingBayApplication.class").is_file()
    assert any("spring-boot-2.7.1.jar" in url for url in jars)
    class_path = "Class-Path: " + " ".join([temp.as_uri()+"/"] + [path.as_uri() + "/" for path in classes] + jars)
    manifest = "\r\n ".join(class_path[0:66] if i == 0 else class_path[i:i+66] for i in range(0, len(class_path), 66))
    jar = temp/"classpath.jar"
    with zipfile.ZipFile(jar, "x") as output:
        output.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\n{manifest}\r\n\r\n")
    dbdata = temp / "db"
    initialization = log_process("mysql-init", [mysqlsrv, "--no-defaults", "--initialize-insecure", f"--datadir={dbdata}", "--console"])
    assert initialization.wait(timeout=90) == 0, "mysql initialize failed"
    db = log_process("mysql", [mysqlsrv, "--no-defaults", f"--datadir={dbdata}", "--bind-address=127.0.0.1",
                              f"--port={mysqlport}", "--mysqlx=OFF", "--console"])
    wait_port(mysqlport, db, 50)
    assert db.poll() is None and Path(sql("SELECT @@datadir;", False).replace("\\\\", "\\" )).resolve() == dbdata.resolve()
    own_server = True
    sql(f"CREATE USER 'brandqa'@'localhost' IDENTIFIED BY '{db_secret}'; GRANT ALL ON {schema}.* TO 'brandqa'@'localhost';", False)
    assert sql(f"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='{schema}';", False) == "0"
    rconf = temp / "redis.conf"
    rconf.write_text(f'bind 127.0.0.1\nport {redisport}\nprotected-mode yes\nrequirepass {redis_secret}\nsave ""\nappendonly no\n', encoding="ascii")
    cache = log_process("redis", [redis, rconf])
    wait_port(redisport, cache, 20)
    with socket.create_connection(("127.0.0.1", redisport), timeout=5) as sock:
        sock.sendall(f"AUTH {redis_secret}\r\nPING\r\n".encode())
        reply = sock.makefile("rb")
        record("redis_auth_ping", reply.readline() == b"+OK\r\n" and reply.readline() == b"+PONG\r\n")
        reply.close()
    def launch(name, extra_args=()):
        app = log_process(name, [java, "-Dfile.encoding=UTF-8", "-Dspring.devtools.restart.enabled=false", "-cp", jar,
                                  "mianjingbay.forum.web.MianjingBayApplication", "--server.address=127.0.0.1",
                                  f"--server.port={appport}", f"--spring.redis.port={redisport}", "--management.server.port=-1",
                                  "--spring.devtools.restart.enabled=false", "--spring.devtools.livereload.enabled=false",
                                  "--spring.mail.host=127.0.0.1", "--spring.mail.port=1", *extra_args])
        wait_port(appport, app, 95)
        stop = time.monotonic() + 50
        while app.poll() is None and time.monotonic() < stop:
            if "Started MianjingBayApplication" in (temp / (name + ".log")).read_text(encoding="utf-8", errors="replace"):
                time.sleep(.6)
                if app.poll() is None:
                    return app
                break
            time.sleep(.4)
        raise RuntimeError("Spring Boot did not finish startup: " + name)

    password_digest = hashlib.md5((user_secret[:3] + salt + user_secret[3:]).encode()).hexdigest()
    def fixture(user_id, name, role=0):
        sql(f"INSERT INTO user (id,user_name,password,login_type) VALUES ({user_id},'{name}','{password_digest}',1); "
            f"INSERT INTO user_info (user_id,user_name,photo,profile,user_role,ip) VALUES ({user_id},'{name}',"
            f"'/img/default-avatar.svg','Only in QA',{role},'{{}}');")

    upgrade = "--upgrade" in os.sys.argv
    if upgrade:
        old_master = temp / "article-legacy-master.xml"
        master = classes[0] / "liquibase/master.xml"
        old_master.write_text(re.sub(r'    <include file="liquibase/changelog/(?:00[89]|010)_[a-z_]+.xml"[^\n]*\n', '',
                                     master.read_text(encoding="utf-8")), encoding="utf-8")
        old_app = launch("baseline-55", ("--spring.liquibase.change-log=classpath:article-legacy-master.xml",))
        record("baseline_migrations_55", sql("SELECT COUNT(*) FROM DATABASECHANGELOG;") == "55")
        record("baseline_article_slug_duplicate_groups", sql(
            "SELECT COUNT(*) FROM (SELECT url_slug FROM article WHERE url_slug<>'' GROUP BY url_slug HAVING COUNT(*)>1) d;") == "0")
        old_app.terminate()
        old_app.wait(timeout=20)
        fixture(501, "qa-editor", 1)
        fixture(502, "qa-reader")
        fixture(503, "qa-existing-member")
        fixture(504, "qa-paid-reader")
        sql("INSERT INTO user_ai (user_id,star_number,star_type,invite_code,state,strategy,star_expire_time) "
            "VALUES (503,'00042',1,'12ABCD',2,4,DATE_ADD(NOW(), INTERVAL 1 DAY));")
        # Historical rows are created only in this isolated 55-changeset fixture.
        sql("INSERT INTO article (id,user_id,title,short_title,url_slug,summary,category_id,source,status,read_type,pay_way,pay_amount) VALUES "
            "(401,501,'Legacy normal article','Legacy','legacy-normal-qa','isolated QA',1,2,1,0,'email',0),"
            "(402,501,'Legacy numeric article','Legacy number','','isolated QA',1,2,1,0,'email',0),"
            "(403,501,'Legacy member article','Legacy member','legacy-member-qa','isolated QA',1,2,1,3,'email',0),"
            "(404,501,'Legacy paid article','Legacy paid','legacy-paid-qa','isolated QA',1,2,1,4,'email',850),"
            "(405,501,'Legacy duplicate first','Legacy duplicate','legacy-duplicate-qa','isolated QA',1,2,0,0,'email',0),"
            "(406,501,'Legacy duplicate second','Legacy duplicate','legacy-duplicate-qa','isolated QA',1,2,0,0,'email',0);")
        for article_id, marker in [(401,"OLD_NORMAL_END"),(402,"OLD_NUMBER_END"),(403,"OLD_MEMBER_END"),(404,"OLD_PAID_END"),(405,"OLD_OFFLINE_END")]:
            sql(f"INSERT INTO article_detail(article_id,version,content) VALUES ({article_id},1,CONCAT(REPEAT('preview ',250),'{marker}'));")
        sql("INSERT INTO article_pay_record (article_id,pay_user_id,receive_user_id,pay_status,pay_way,pay_amount) "
            "VALUES (404,504,501,2,'email',850);")
        record("synthetic_legacy_duplicate_exists_before_upgrade", sql("SELECT COUNT(*) FROM article WHERE url_slug='legacy-duplicate-qa';") == "2")
        before = sql("SELECT id,url_slug,read_type,pay_way,COALESCE(pay_amount,0) FROM article ORDER BY id;")
        # A test-only, non-credential placeholder and a loopback endpoint which cannot connect.
        env["PAICODING_DEEPSEEK_API_KEY"]="fixture-unavailable-model"
        extra = ("--deepseek.api-host=http://127.0.0.1:1", "--ai.source[0]=DEEP_SEEK")
    else:
        assert "PAICODING_DEEPSEEK_API_KEY" not in env
        extra = ()
    primary = launch("application", extra)
    record("all_58_changesets_executed", sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "58")
    record("claim_table_primary_key", sql("SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                                         "AND TABLE_NAME='content_slug_claim' AND INDEX_NAME='PRIMARY' AND COLUMN_NAME='slug';") == "1")
    record("claims_start_empty", sql("SELECT COUNT(*) FROM content_slug_claim;") == "0")
    if upgrade:
        record("all_legacy_ids_slugs_and_access_fields_unchanged", sql(
            "SELECT id,url_slug,read_type,pay_way,COALESCE(pay_amount,0) FROM article ORDER BY id;") == before)
    else:
        fixture(501, "qa-editor", 1)
        fixture(502, "qa-reader")

    def client():
        return build_opener(ProxyHandler({}), HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def status_code(browser, path, upgrade_socket=False):
        request = Request(base + path)
        for handler in browser.handlers:
            if isinstance(handler, HTTPCookieProcessor):
                handler.cookiejar.add_cookie_header(request)
        headers = dict(request.header_items())
        headers.update({"User-Agent":"Mozilla/5.0 Local QA","Origin":base})
        if upgrade_socket:
            headers.update({"Connection":"Upgrade", "Upgrade":"websocket", "Sec-WebSocket-Version":"13",
                            "Sec-WebSocket-Key":base64.b64encode(secrets.token_bytes(16)).decode()})
        connection = http.client.HTTPConnection("127.0.0.1", appport, timeout=8)
        try:
            connection.request("GET", path, headers=headers)
            response = connection.getresponse()
            if upgrade_socket:
                print("websocket", path.split("/")[1], response.status, flush=True)
            return response.status
        finally:
            connection.close()

    def login(browser, name):
        return payload(web(browser, "/login/username", form={"username":name, "password":user_secret}))
    unauthenticated = client()
    editor, reader = client(), client()
    wrong = json.loads(web(client(), "/login/username", form={"username":"qa-reader","password":"wrong-fixture"}))
    record("incorrect_legacy_password_does_not_upgrade", wrong["status"]["code"] != 0
           and sql("SELECT LENGTH(password) FROM user WHERE id=502;") == "32")
    login(editor, "qa-editor")
    with ThreadPoolExecutor(max_workers=2) as pool:
        record("concurrent_legacy_logins_succeed", all(pool.map(lambda c: login(c, "qa-reader"), [client(), reader])))
    record("legacy_login_upgraded_once", sql("SELECT COUNT(*) FROM user WHERE id IN (501,502) AND password LIKE '{pbkdf2-v1}%';") == "2")
    record("unique_login_index_present", sql("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user' AND index_name='uk_user_active_login' AND non_unique=0") == "1")
    cat = int(sql("SELECT MIN(id) FROM category;"))
    tag = int(sql("SELECT MIN(id) FROM tag;"))
    def article_request(title, **values):
        req = {"title":title,"content":"A complete QA publishing fixture body with enough text.",
               "summary":"A local QA publishing fixture","categoryId":cat,"tagIds":[tag],
               "articleType":"BLOG","source":2,"actionType":"post"}
        req.update(values)
        return req
    def publish(browser, article, endpoint=None):
        return json.loads(web(browser, "/article/api/post", body=article, endpoint=endpoint))
    def success(data):
        return payload(json.dumps(data))
    def okay(data):
        return data["status"]["code"] == 0

    record("empty_site_seo", "<urlset" in web(unauthenticated,"/sitemap.xml")
           and base in web(unauthenticated,"/llms.txt"))
    home = web(unauthenticated,"/")
    record("stable_legal_pages_on_empty_site", all(link in home and title in web(unauthenticated,link)
           for link,title in [("/legal/terms","用户协议"),("/legal/privacy","隐私政策")])
           and "/article/detail/141" not in home and "/article/detail/142" not in home)
    record("no_chat_nav", 'href="/chat"' not in home)
    record("no_chat_view", status_code(reader,"/chat")==404)
    record("no_chat_api", status_code(reader,"/chat/api/listSession")==404)
    record("no_chat_socket",status_code(reader,"/gpt/fixture/AI",True)!=101)
    record("notification_socket",status_code(reader,"/notify",True)==101)
    registered = client()
    test_name = "localqa" + secrets.token_hex(4)
    new_id = payload(web(registered, "/login/register", form={"username":test_name,"password":user_secret}))
    record("new_password_is_versioned", sql(f"SELECT password LIKE '{{pbkdf2-v1}}%' FROM user WHERE id={int(new_id)};") == "1")
    record("ordinary_registration_and_password_login",int(new_id)>0 and login(client(),test_name) is True)
    invite = json.loads(web(client(),"/login/register",
                             form={"username":"qaNoInvite","password":user_secret,"invitationCode":"OLD"}))
    record("redemption_disabled",not okay(invite) and "暂不可用" in invite["status"]["msg"])
    mixed = success(publish(editor, article_request("Java 面试 2026", shortTitle="Java 面试 2026")))
    aid = int(mixed["articleId"])
    slug = mixed["urlSlug"]
    record("automatic_publishes_with_deepseek_unavailable" if upgrade else "automatic_publishes_with_no_key",
           slug == f"java-mian-shi-2026-{aid}" and sql(f"SELECT status FROM article WHERE id={aid};") == "1")
    record("root_detail_and_canonical", all(marker in web(unauthenticated, f"/{slug}") for marker in
           ("A complete QA publishing fixture", f'rel="canonical"', f"{base}/{slug}")))
    def final_url(path):
        with unauthenticated.open(base + path, timeout=15) as response:
            return response.geturl()
    record("numeric_and_old_nested_links_redirect", final_url(f"/article/detail/{aid}") ==
           final_url(f"/article/detail/{aid}/old-alias") == base + "/" + slug)
    record("list_and_detail_api", str(aid) in json.dumps(payload(web(unauthenticated,
           "/article/api/data/detail/"+str(aid)))) and "java-mian-shi" in web(unauthenticated, "/?tab=articles"))
    editor_page = web(editor, f"/article/edit?articleId={aid}")
    creation_page = web(editor, "/article/edit")
    record("web_creation_optional_and_edit_readonly", "留空时根据标题自动生成" in creation_page
           and "文章保存后保留原地址" in editor_page and f'value="{slug}"' in editor_page
           and bool(re.search(r'<input[^>]+id="articleSlug"[^>]+readonly', editor_page)))
    record("vod_upload_hidden", "/aliyun-vod/lib/" not in creation_page and "上传本地视频到阿里云" not in creation_page)
    for path, params in [("auth",{"fileName":"qa.mp4"}),("refresh",{"videoId":"qa"})]:
        result_vod = json.loads(web(editor,"/video/upload/"+path,form=params))
        record("vod_disabled_"+path,not okay(result_vod) and "上传未启用" in result_vod["status"]["msg"])
    article_page = web(reader,"/"+slug)
    record("ai_ui_disabled","/js/biz/ai-comment.js" not in article_page
           and 'class="ai-bot-selector"' not in article_page)
    for action in ("commentAiStream","highlightAiStream"):
        stream = web(reader,"/comment/api/"+action,body={"articleId":aid,"bot":"QA_BOT","commentContent":"qa"})
        record(action+"_disabled", "未启用" in stream and '"error"' in stream)
    manual = success(publish(editor, article_request("Explicit root", urlSlug="learn-nodejs")))
    manual_id = int(manual["articleId"])
    record("manual_slug_honored_and_nodejs_route_uses_context",
           manual["urlSlug"] == "learn-nodejs" and "Explicit root" in web(unauthenticated, "/learn-nodejs"))
    for bad in ("sitemap", "Search", "42", "contains spaces", "-malformed", "a"*101):
        denied = publish(editor, article_request("Rejected slug QA", urlSlug=bad))
        if okay(denied):
            raise RuntimeError("invalid slug accepted")
    record("invalid_or_reserved_manual_values_rejected_atomically",
           sql("SELECT COUNT(*) FROM article WHERE title='Rejected slug QA';") == "0")
    denied = publish(editor, article_request("Duplicate manual QA", urlSlug="learn-nodejs"))
    record("duplicate_has_explicit_error_and_rolls_back_article", not okay(denied) and "已被占用" in denied["status"]["msg"]
           and sql("SELECT COUNT(*) FROM article WHERE title='Duplicate manual QA';") == "0")
    edited = success(publish(editor, article_request("Renamed after publication", articleId=aid)))
    record("title_edit_preserves_url", edited["urlSlug"] == slug
           and "Renamed after publication" in web(unauthenticated, "/"+slug))
    denied = publish(editor, article_request("Try changing the URL", articleId=aid, urlSlug="new-alias-denied"))
    record("cannot_overwrite_assigned_url", not okay(denied) and sql(f"SELECT url_slug FROM article WHERE id={aid};") == slug)
    payload(web(editor,"/api/admin/article/update",body={"articleId":aid,"status":0,"urlSlug":""}))
    off = sql(f"SELECT status,url_slug FROM article WHERE id={aid};") == f"0\t{slug}"
    payload(web(editor,"/api/admin/article/update",body={"articleId":aid,"status":1}))
    record("offline_then_republish_retains_address",off and sql(f"SELECT status,url_slug FROM article WHERE id={aid};") == f"1\t{slug}")

    draft = success(publish(editor, article_request("Ship the draft", actionType="save")))
    did = int(draft["articleId"])
    saved_slug = draft["urlSlug"]
    record("draft_is_allocated_without_ai", sql(f"SELECT status,url_slug FROM article WHERE id={did};") == f"0\t{saved_slug}")
    mini_login = payload(web(client(), "/mini/api/auth/login/pwd", body={"username":"qa-editor","password":user_secret}))
    mini_headers = {"Authorization":mini_login["authorizationValue"]}
    mini_published = payload(web(client(), f"/mini/api/user/articles/{did}/publish", body={}, extra_headers=mini_headers))
    record("mini_actual_shared_publication_uses_the_same_id_and_slug", int(mini_published["articleId"]) == did
           and sql(f"SELECT status,url_slug FROM article WHERE id={did};") == f"1\t{saved_slug}")
    mini_page = payload(web(client(), f"/mini/api/articles/{did}", extra_headers=mini_headers))
    record("mini_detail_contains_assigned_slug", mini_page["urlSlug"] == saved_slug)

    normal = success(publish(reader, article_request("Ordinary author requires review")))
    record("ordinary_moderation_still_applies", sql(f"SELECT status FROM article WHERE id={int(normal['articleId'])};") == "2")
    payload(web(reader, "/comment/api/post", body={"articleId":aid,"commentContent":"Slug stage comment fixture"}))
    payload(web(reader,"/article/api/favor?articleId="+str(aid)+"&type=3"))
    record("collection_persisted", sql(f"SELECT COUNT(*) FROM user_foot WHERE document_id={aid} AND user_id=502 AND collection_stat=1")=="1")
    payload(web(client(),"/mini/api/users/502/follow",body={"followed":True},extra_headers=mini_headers))
    record("follow_persisted",sql("SELECT COUNT(*) FROM user_relation WHERE user_id=502 AND follow_user_id=501 AND follow_state=1")=="1")
    for _ in range(25):
        if int(sql("SELECT COUNT(*) FROM notify_msg WHERE notify_user_id=501 AND operate_user_id=502")):
            break
        time.sleep(.2)
    record("notification_persisted",int(sql("SELECT COUNT(*) FROM notify_msg WHERE notify_user_id=501 AND operate_user_id=502"))>0)
    record("ordinary_comment_displays_via_root_link", "Slug stage comment fixture" in web(unauthenticated,"/"+slug))
    sitemap = web(unauthenticated,"/sitemap.xml")
    record("sitemap_uses_canonical_public_slugs", f"{base}/{slug}" in sitemap and f"{base}/{saved_slug}" in sitemap)
    record("local_preview_api_needs_no_ai", payload(web(editor, "/api/admin/article/generate/slug",
           body={"title":"Spring 中文"})) == "spring-zhong-wen")

    def moderate(article_id, state):
        payload(web(editor,"/api/admin/article/update",body={"articleId":article_id,"status":state}))

    def state(article_id):
        return sql(f"SELECT status FROM article WHERE id={article_id};")

    def rest(browser, article_id):
        return web(browser,f"/article/api/data/detail/{article_id}")

    def hidden_from(browser, article_id, marker):
        return all(marker not in text and not okay(json.loads(text)) for text in
                   (rest(browser, article_id), web(browser,f"/mini/api/articles/{article_id}")))

    nid = int(normal["articleId"])
    marker = "ISOLATED_REVIEW_BODY"
    moderate(nid, 1)
    moderate(nid, 1)
    record("approved_once", sql(f"SELECT COUNT(*) FROM article WHERE id={nid} AND published_once=1 AND status=1")=="1")
    record("approved_body", "A complete QA" in rest(unauthenticated, nid))
    success(publish(reader, article_request("Ordinary author revised",articleId=nid,content=marker)))
    record("resubmission_pauses_publication", state(nid)=="2" and hidden_from(unauthenticated,nid,marker)
           and marker in rest(reader,nid) and marker in web(editor,f"/api/admin/article/detail?articleId={nid}")
           and marker not in rest(editor,nid))
    record("no_unauthorized_footprints",sql(f"SELECT COUNT(*) FROM user_foot WHERE document_id={nid} AND user_id=501")=="0")
    record("hidden_search_metadata","Ordinary author revised" not in web(unauthenticated,"/mini/api/search?key=Ordinary"))
    record("no_hidden_metadata", "Ordinary author revised" not in web(unauthenticated,"/")
           and "Ordinary author revised" not in web(unauthenticated,"/llms.txt"))
    record("rejected_comment",not okay(json.loads(web(reader, "/comment/api/post",
           body={"articleId":nid,"commentContent":"Hidden QA","skipAiTrigger":True}))))
    moderate(aid,0)
    record("hidden_comment_quotes", "Slug stage comment fixture" not in web(unauthenticated,f"/mini/api/articles/{aid}/comments")
           and "Slug stage comment fixture" not in web(unauthenticated,f"/comment/api/list?articleId={aid}"))
    success(publish(editor,article_request("Save offline", articleId=aid,actionType="save")))
    success(publish(editor,article_request("Resubmit offline",articleId=aid)))
    record("managed_offline_cannot_bypass_review",state(aid)=="2" and slug not in web(unauthenticated,"/sitemap.xml")
           and slug not in web(unauthenticated,"/llms.txt"))
    moderate(aid,1)
    sql(f"UPDATE article SET status=0 WHERE id={aid};")
    record("stale_sitemap_filtered",slug not in web(unauthenticated,"/sitemap.xml")
           and slug not in web(unauthenticated,"/llms.txt"))
    moderate(aid,1)
    failed = publish(editor,article_request("Rollback QA",urlSlug="rollback-qa",columnId=987654321))
    record("rollback_including_details_slug_and_sitemap",not okay(failed)
           and sql("SELECT COUNT(*) FROM article WHERE url_slug='rollback-qa'")=="0"
           and sql("SELECT COUNT(*) FROM content_slug_claim WHERE slug='rollback-qa'")=="0"
           and sql("SELECT COUNT(*) FROM article_detail d LEFT JOIN article a ON a.id=d.article_id WHERE a.id IS NULL")=="0"
           and "rollback-qa" not in web(unauthenticated,"/sitemap.xml"))
    payload(web(editor,f"/article/api/delete?articleId={manual_id}"))
    record("deleted_hidden",hidden_from(unauthenticated,manual_id,"A complete QA") and "learn-nodejs" not in web(reader,"/sitemap.xml"))

    if not upgrade:
        # Different JVMs share the same isolated schema.
        original_port = appport
        appport = app_port_two
        second_app = launch("second-instance", extra)
        appport = original_port
        second_base = f"http://127.0.0.1:{app_port_two}"
        def register_same_name(endpoint):
            name = "qaRaceUser" if endpoint == base else "QARACEUSER"
            return json.loads(web(client(), "/login/register", form={"username":name,"password":user_secret}, endpoint=endpoint))
        with ThreadPoolExecutor(max_workers=2) as pool:
            attempts = list(pool.map(register_same_name, [base,second_base]))
        record("concurrent_registration_single_winner", sum(okay(a) for a in attempts) == 1
               and sql("SELECT COUNT(*) FROM user WHERE user_name='qaRaceUser' AND deleted=0;") == "1")
        clients = [client(), client()]
        for auth in clients:
            login(auth, "qa-editor")
        def automatic(index):
            return success(publish(clients[index % 2],article_request("Concurrent Title 并发"),[base,second_base][index % 2]))
        with ThreadPoolExecutor(max_workers=4) as pool:
            creates = list(pool.map(automatic, range(8)))
        ids = {int(c["articleId"]) for c in creates}
        slugs = {c["urlSlug"] for c in creates}
        record("two_instances_concurrent_automatic_publications_unique",len(ids)==len(slugs)==8
               and all(c["urlSlug"].endswith("-"+str(c["articleId"])) for c in creates))
        barrier = Barrier(2)
        def manual_race(index):
            barrier.wait()
            return publish(clients[index],article_request("Race "+str(index),urlSlug="shared-race-qa"),[base,second_base][index])
        with ThreadPoolExecutor(max_workers=2) as pool:
            race = list(pool.map(manual_race, range(2)))
        record("two_instances_manual_collision_one_winner",sum(map(okay,race)) == 1
               and any("已被占用" in r["status"]["msg"] for r in race if not okay(r))
               and sql("SELECT COUNT(*) FROM article WHERE url_slug='shared-race-qa';") == "1")
        barrier = Barrier(2)
        def edit_or_offline(index):
            barrier.wait(timeout=10)
            if index:
                return success(publish(clients[1],article_request("Concurrent edit",articleId=aid),second_base))
            return payload(web(clients[0],"/api/admin/article/update",body={"articleId":aid,"status":0}))
        with ThreadPoolExecutor(max_workers=2) as pool:
            list(pool.map(edit_or_offline,range(2)))
        record("concurrent_moderation_wins",state(aid) in ("0","2")
               and sql(f"SELECT COUNT(*) FROM article WHERE id={aid} AND review_required=1")=="1")
        editor = client()
        login(editor, "qa-editor")
        payload(web(editor, "/api/admin/column/saveColumn", body={"column":"QA shared namespace",
                    "urlSlug":"shared-race-qa","author":501,"introduction":"QA column",
                    "state":1,"type":1,"freeStartTime":0,"freeEndTime":0}))
        record("new_column_does_not_shadow_article", sql("SELECT COUNT(*) FROM column_info WHERE url_slug='shared-race-qa-2';")=="1"
               and "Race " in web(unauthenticated,"/shared-race-qa"))
        cid = int(sql("SELECT id FROM column_info WHERE url_slug='shared-race-qa-2'"))
        chapter = success(publish(editor,article_request("Batch draft",actionType="save",columnId=cid)))
        cid_article = int(chapter["articleId"])
        sql(f"UPDATE column_info SET state=0 WHERE id={cid};"
            f"INSERT INTO column_article(column_id,article_id,section) VALUES ({cid},{aid},2)")
        payload(web(editor, "/api/admin/column/saveColumn", body={"columnId":cid,"column":"QA shared namespace",
                    "urlSlug":"shared-race-qa-2","author":501,"introduction":"QA column",
                    "state":1,"type":1,"freeStartTime":0,"freeEndTime":0}))
        record("batch_only_eligible",state(cid_article)=="1" and state(aid) in ("0","2"))
        wx_browser = client()
        event_request = Request(base + "/subscribe?deviceId=isolated-content-wechat-fixture", headers={"Accept":"text/event-stream"})
        with wx_browser.open(event_request, timeout=12) as stream:
            for _ in range(14):
                line = stream.readline().decode("utf-8").strip()
                if "init#" in line:
                    wx_code = line.split("init#",1)[1].strip('"')
                    break
            else:
                raise RuntimeError("test WeChat verification event did not arrive")
            record("local_wechat_login_and_registration_preserved",
                   payload(web(wx_browser, "/wx/mock/login", form={"code":wx_code,
                               "fromUserName":"stage-content-wechat-fixture"})) is True)
        record("one_root_claim_matches_each_new_article", sql(
            "SELECT COUNT(*) FROM article a LEFT JOIN content_slug_claim c "
            "ON c.slug=a.url_slug AND c.owner_kind='article' AND c.owner_id=a.id WHERE a.url_slug<>'' AND c.slug IS NULL;") == "0")
    else:
        member, paid_reader = client(),client()
        login(member,"qa-existing-member")
        login(paid_reader,"qa-paid-reader")
        record("historical_root_and_numeric_addresses", "OLD_NORMAL_END" in web(unauthenticated,"/legacy-normal-qa")
               and "OLD_NUMBER_END" in web(unauthenticated,"/article/detail/402"))
        record("existing_member_full_and_ordinary_preview", "OLD_MEMBER_END" in web(member,"/legacy-member-qa")
               and "OLD_MEMBER_END" not in web(reader,"/legacy-member-qa"))
        record("previous_paid_access_and_unpaid_preview", "OLD_PAID_END" in web(paid_reader,"/legacy-paid-qa")
               and "OLD_PAID_END" not in web(reader,"/legacy-paid-qa"))
        for old_id, end, privileged in [(403,"OLD_MEMBER_END",member),(404,"OLD_PAID_END",paid_reader)]:
            record("rest_mini_preview_"+str(old_id),end in rest(privileged,old_id)
                   and end not in rest(reader,old_id) and end not in web(unauthenticated,f"/mini/api/articles/{old_id}"))
        success(publish(editor,article_request("Unknown offline",articleId=405)))
        record("legacy_unknown_requires_review",state(405)=="2")
        payload(web(editor, "/api/admin/column/saveColumn", body={"column":"QA members",
                    "urlSlug":"qa-members","author":501,"introduction":"QA column",
                    "state":1,"type":3,"freeStartTime":0,"freeEndTime":0}))
        sql("INSERT INTO column_article(column_id,article_id,section,read_type) "
            "SELECT id,401,1,0 FROM column_info WHERE url_slug='qa-members';"
            "INSERT INTO column_article(column_id,article_id,section,read_type) "
            "SELECT id,403,2,1 FROM column_info WHERE url_slug='qa-members';"
            "INSERT INTO column_article(column_id,article_id,section,read_type) "
            "SELECT id,404,3,0 FROM column_info WHERE url_slug='qa-members';")
        record("inherited_and_independent_restrictions", "OLD_NORMAL_END" not in rest(reader,401)
               and "OLD_NORMAL_END" in rest(member,401) and "OLD_MEMBER_END" not in rest(reader,403)
               and "OLD_PAID_END" in rest(paid_reader,404) and "OLD_PAID_END" not in rest(member,404))
        record("column_web_paid", "OLD_PAID_END" in web(paid_reader,"/column/qa-members/3")
               and "OLD_PAID_END" not in web(reader,"/column/qa-members/3"))
        success(publish(editor, article_request("Updated paid title", articleId=404, content="preview "*280+"UPDATED_PAID_END")))
        record("omitted_read_type_keeps_paid_access_and_price", sql(
            "SELECT read_type,pay_way,pay_amount,url_slug FROM article WHERE id=404;") == "4\temail\t850\tlegacy-paid-qa"
            and "UPDATED_PAID_END" in web(paid_reader,"/legacy-paid-qa") and "UPDATED_PAID_END" not in web(reader,"/legacy-paid-qa"))
        success(publish(editor, article_request("Updated numeric title", articleId=402)))
        record("legacy_empty_slug_keeps_numeric_address",sql("SELECT LENGTH(url_slug) FROM article WHERE id=402;")=="0"
               and "Updated numeric title" in web(unauthenticated,"/article/detail/402"))
        record("historical_duplicate_rows_keep_unmodified", sql("SELECT COUNT(*) FROM article WHERE url_slug='legacy-duplicate-qa';")=="2")
        existing_conflict = publish(editor, article_request("Attempt reuse legacy address",urlSlug="legacy-normal-qa"))
        record("old_unregistered_slugs_remain_reserved",not okay(existing_conflict) and "已被占用" in existing_conflict["status"]["msg"])
except Exception as exc:
    result["failure"] = {"line":[frame.lineno for frame in traceback.extract_tb(exc.__traceback__) if frame.filename == __file__], "type":type(exc).__name__, "code":getattr(exc,"code",None), "message":str(exc) if isinstance(exc, RuntimeError) else ""}
finally:
    if locals().get("own_server") and db.poll() is None:
        subprocess.run([str(mysqlbin/("mysqladmin"+suffix)), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1",
                        f"--port={mysqlport}", "--user=root", "shutdown"], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL, timeout=20, creationflags=hidden)
    for child in procs[::-1]:
        if child.poll() is None:
            child.terminate()
            child.wait(timeout=20)
    result["all_started_processes_stopped"] = all(child.poll() is not None for child in procs)
    (temp/"outcome.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("checks:", len(result["checks"]), "failure:", result.get("failure"), "stopped:", result["all_started_processes_stopped"], flush=True)
    raise SystemExit(1 if not result["all_started_processes_stopped"] or result.get("failure") or not all(result["checks"].values()) else 0)
