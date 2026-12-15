"""阶段 5：用打包后的可执行 JAR 在全新临时 MySQL/Redis 中启动并演练备份恢复。"""
from pathlib import Path
from urllib.request import ProxyHandler, build_opener, urlopen
import json, os, secrets, shutil, socket, subprocess, tempfile, time, traceback

repo = Path(__file__).resolve().parents[1]
jar = repo / "mianjing-bay-web/target/mianjing-bay-web-0.0.1-SNAPSHOT.jar"
temp = Path(tempfile.mkdtemp(prefix="mianjing-deploy-")); print("RUN_DIRECTORY", temp, flush=True)
checks = {}; procs = []; hidden = getattr(subprocess, "CREATE_NO_WINDOW", 0)
def record(n, ok):
    checks[n] = bool(ok); print(n, "PASS" if ok else "FAIL", flush=True)
def require(ok, msg):
    if not ok: raise AssertionError(msg)
with socket.socket() as a, socket.socket() as b, socket.socket() as c:
    for s in (a, b, c): s.bind(("127.0.0.1", 0))
    mysqlport, redisport, appport = [s.getsockname()[1] for s in (a, b, c)]
binpath = Path(os.environ["MYSQL_BIN"]); redis = Path(os.environ["REDIS_SERVER"]); java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
schema = "mianjing_bay_deploy_qa"
db_pass, redis_pass, salt, jwt, wx = [secrets.token_hex(24) for _ in range(5)]
env = {k: v for k, v in os.environ.items() if not k.lower().startswith(("paicoding_", "spring_", "mianjing_bay_", "wx_", "mysql_", "java_tool_options", "_java_options"))}
env.update({"WX_SECURITY_CHECK_TOKEN": wx, "PAICODING_DB_USERNAME": "deployqa", "PAICODING_DB_PASSWORD": db_pass,
 "PAICODING_DB_NAME": schema, "PAICODING_PASSWORD_SALT": salt, "PAICODING_JWT_SECRET": jwt,
 "PAICODING_REDIS_PASSWORD": redis_pass, "PAICODING_REDIS_HOST": "127.0.0.1", "PAICODING_ES_OPEN": "false"})
addr = f"127.0.0.1:{mysqlport}"
env.update({k: addr for k in ("PAICODING_DB_ADDRESS", "PAICODING_DB_MASTER_ADDRESS", "PAICODING_DB_SLAVE_ADDRESS")})
def spawn(name, cmd, e=None):
    f = (temp / (name + ".log")).open("wb"); p = subprocess.Popen([str(x) for x in cmd], stdout=f, stderr=subprocess.STDOUT, cwd=temp, env=env if e is None else e, creationflags=hidden); p._log = f; procs.append(p); return p
def sql(q, db=True):
    args = [str(binpath / "mysql.exe"), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}", "--user=root", "--default-character-set=utf8mb4", "--batch", "--skip-column-names"] + ([schema] if db else [])
    p = subprocess.run(args, input=q.encode(), capture_output=True, cwd=temp, env=env, timeout=40, creationflags=hidden)
    if p.returncode: raise RuntimeError("mysql failed")
    return p.stdout.decode().strip()
def portopen(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=.4): return True
    except OSError: return False
def wait_for(desc, fn, timeout=90):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            v = fn()
            if v: return v
        except Exception: pass
        time.sleep(.5)
    raise RuntimeError("timeout: " + desc)
def http(path):
    with urlopen(f"http://127.0.0.1:{appport}{path}", timeout=15) as r: return r.status, r.read().decode("utf-8", "replace")
def start_app():
    return spawn("application", [java, "-Dfile.encoding=UTF-8", "-Dspring.devtools.restart.enabled=false", "-Xms256m", "-Xmx512m", "-jar", jar,
        "--server.address=127.0.0.1", f"--server.port={appport}", f"--spring.redis.port={redisport}", "--management.server.port=-1",
        "--spring.devtools.restart.enabled=false", "--spring.devtools.livereload.enabled=false", "--spring.mail.host=127.0.0.1", "--spring.mail.port=1"])
def stop(p):
    if p.poll() is None:
        subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=hidden)
        try: p.wait(timeout=20)
        except Exception: p.kill()
try:
    require(jar.is_file() and jar.stat().st_size > 20_000_000, "build executable jar first with mvn -Pdev -DskipTests package")
    init = spawn("mysql-init", [binpath / "mysqld.exe", "--no-defaults", "--initialize-insecure", f"--datadir={temp/'db'}", "--console"]); require(init.wait(timeout=90) == 0, "mysql init")
    db = spawn("mysql", [binpath / "mysqld.exe", "--no-defaults", f"--datadir={temp/'db'}", "--bind-address=127.0.0.1", f"--port={mysqlport}", "--mysqlx=OFF", "--console"])
    wait_for("mysql", lambda: portopen(mysqlport), 50)
    sql(f"CREATE USER 'deployqa'@'localhost' IDENTIFIED BY '{db_pass}'; GRANT ALL ON {schema}.* TO 'deployqa'@'localhost';", False)
    rc = temp / "redis.conf"; rc.write_text(f'bind 127.0.0.1\nport {redisport}\nprotected-mode yes\nrequirepass {redis_pass}\nsave ""\nappendonly no\n', encoding="ascii")
    cache = spawn("redis", [redis, rc]); wait_for("redis", lambda: portopen(redisport), 20)
    app = start_app()
    wait_for("app", lambda: "Started MianjingBayApplication" in (temp / "application.log").read_text(encoding="utf-8", errors="replace"), 100)
    status, home = http("/")
    record("packaged_jar_starts_on_empty_mysql_redis", status == 200 and "面经湾" in home and sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "56")
    record("new_environment_serves_experience_pages", http("/article/experience")[0] == 200 and "面经库" in http("/article/experience")[1])
    sql("INSERT INTO company(company_name,normalized_name,enabled) VALUES('部署演练标记公司','deployment-drill-marker',1);")
    record("app_reads_new_database_write", "部署演练标记公司" in http("/article/experience/api/options")[1])
    dump = temp / "backup.sql"
    with dump.open("wb") as out:
        backup = subprocess.run([str(binpath / "mysqldump.exe"), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}", "--user=root", "--single-transaction", "--routines", "--triggers", "--set-gtid-purged=OFF", "--no-tablespaces", "--databases", schema], stdout=out, stderr=subprocess.PIPE, env=env, timeout=60, creationflags=hidden)
    require(backup.returncode == 0 and dump.stat().st_size > 10000, "backup failed")
    record("mysql_backup_is_nonempty", dump.stat().st_size > 10000)
    sql("DELETE FROM company WHERE normalized_name='deployment-drill-marker';")
    record("mutation_after_backup_visible_before_restore", "部署演练标记公司" not in http("/article/experience/api/options")[1])
    stop(app); wait_for("app stopped", lambda: not portopen(appport), 20)
    sql(f"DROP DATABASE `{schema}`; CREATE DATABASE `{schema}` CHARACTER SET utf8mb4;", False)
    with dump.open("rb") as src:
        restore = subprocess.run([str(binpath / "mysql.exe"), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1", f"--port={mysqlport}", "--user=root", "--default-character-set=utf8mb4"], stdin=src, stderr=subprocess.PIPE, env=env, timeout=60, creationflags=hidden)
    require(restore.returncode == 0, "restore failed")
    record("backup_restore_recovers_schema_and_data", sql("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE EXECTYPE='EXECUTED';") == "56"
           and sql("SELECT company_name FROM company WHERE normalized_name='deployment-drill-marker';") == "部署演练标记公司")
    app2 = start_app(); wait_for("restored app", lambda: "Started MianjingBayApplication" in (temp / "application.log").read_text(encoding="utf-8", errors="replace")[-200000:], 100)
    record("jar_restarts_against_restored_database_and_serves_marker", "部署演练标记公司" in http("/article/experience/api/options")[1] and http("/article/experience")[0] == 200)
    result = {"checks": checks}
except BaseException as exc:
    result = {"checks": checks, "failure": {"type": type(exc).__name__, "message": str(exc)[:500], "line": [f.lineno for f in traceback.extract_tb(exc.__traceback__) if f.filename == __file__]}}
finally:
    try:
        subprocess.run([str(binpath / "mysqladmin.exe"), "--no-defaults", "--protocol=TCP", "--host=127.0.0.1",
                        f"--port={mysqlport}", "--user=root", "shutdown"], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL, timeout=20, creationflags=hidden)
    except Exception:
        pass
    for p in procs[::-1]:
        if p.poll() is None:
            subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=hidden)
            try:
                p.wait(timeout=15)
            except Exception:
                p.kill()
    time.sleep(.5)
    result["all_started_processes_stopped"] = all(p.poll() is not None for p in procs)
    (temp / "outcome.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print("checks:", len(checks), "failure:", result.get("failure"), "stopped:", result["all_started_processes_stopped"], flush=True)
    raise SystemExit(1 if result.get("failure") or not all(checks.values()) or not result["all_started_processes_stopped"] else 0)
