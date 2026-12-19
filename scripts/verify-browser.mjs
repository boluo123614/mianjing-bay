// 阶段 6 后续：真实 Chrome 验收。依赖：npm install --prefix .runtime/browser-tools playwright-core
// 运行：BROWSER_BASE_URL=http://127.0.0.1:58664 BROWSER_PASSWORD=<salt> node scripts/verify-browser.mjs
import fs from "node:fs";
import path from "node:path";
import assert from "node:assert/strict";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_CORE || path.resolve(".runtime/browser-tools/node_modules/playwright-core"));
const base = process.env.BROWSER_BASE_URL;
const password = process.env.BROWSER_PASSWORD;
assert(base && password, "BROWSER_BASE_URL and BROWSER_PASSWORD are required");
const out = path.resolve(process.env.BROWSER_SHOTS || "docs/stage6/browser-evidence");
fs.mkdirSync(out, { recursive: true });
// 原有展示层会混排部分数字字形，使用纯字母后缀避免按标题精确匹配时受字体转换影响。
const suffix = Array.from(String(Date.now()).slice(-6)).map(d => String.fromCharCode(97 + Number(d))).join("");
const companyName = `验收星河科技${suffix}`, jobName = `验收Java后端${suffix}`;
const title = `验收星河 Java 后端秋招面经 ${suffix}`;
const title2 = `验收星河 Redis 二面复盘记录 ${suffix}`;
const markdown = `# Redis 与 MySQL 复盘\n\n- 本次**技术二面**重点追问 Redis 持久化、缓存穿透和索引失效。\n- MySQL 使用组合索引，注意最左前缀。\n\n> 这是真实浏览器的验收正文。`;
const markdown2 = `# Redis 二面通知验收\n\n技术二面再次追问 Redis 缓存一致性，正文用于验证首次上线消息。`;
const checks = {};
const shots = [];
const record = (name, ok) => { checks[name] = Boolean(ok); console.log(name, ok ? "PASS" : "FAIL"); };
const browser = await chromium.launch({
  headless: process.env.BROWSER_HEADED !== "1",
  executablePath: process.env.CHROME_PATH || "C:/Program Files/Google/Chrome/Application/chrome.exe",
  args: ["--no-sandbox"]
});
let failure = null;
try {
  const admin = await makePage("admin");
  await login(admin.page, "browser-admin");
  await admin.page.goto(base + "/admin-view/experience", { waitUntil: "load" });
  await admin.page.locator("#companyName").fill(companyName);
  await admin.page.locator("#saveCompany").click();
  await admin.page.locator("#companyRows tr", { hasText: companyName }).waitFor();
  const companyId = Number(await admin.page.locator("#companyRows tr", { hasText: companyName }).locator("td").first().innerText());
  assert(companyId > 0);
  await admin.page.locator("#jobName").fill(jobName);
  await admin.page.locator("#jobCategory").selectOption("backend");
  await admin.page.locator("#saveJob").click();
  await admin.page.locator("#jobRows tr", { hasText: jobName }).waitFor();
  const jobId = Number(await admin.page.locator("#jobRows tr", { hasText: jobName }).locator("td").first().innerText());
  assert(jobId > 0);
  record("admin_ui_creates_company_and_position", true);
  await shot(admin.page, "01-admin-company-position");

  const author = await makePage("author");
  await login(author.page, "browser-author");
  await createExperience(author, { title, markdown, companyId, jobId, saveDraft: true, rounds: [["technical", "passed"], ["hr", "passed"], ["technical", "passed"]] });
  await author.page.goto(base + "/article/experience/mine", { waitUntil: "load" });
  await author.page.locator("body", { hasText: title }).waitFor();
  record("author_ui_saves_real_markdown_and_rounds_as_draft", await author.page.locator("body").innerText().then(t => t.includes("草稿")));
  await shot(author.page, "02-author-draft-mine");

  const reader = await makePage("reader");
  await login(reader.page, "browser-reader");
  await reader.page.goto(base + "/article/experience", { waitUntil: "load" });
  await reader.page.locator("#resultSummary", {hasText: "已显示"}).waitFor();
  assert(!(await reader.page.locator("body").innerText()).includes(title), "draft must not be public");
  record("draft_not_visible_in_public_library", true);

  await reader.page.goto(base + "/article/experience/companies");
  await reader.page.locator("#findCompany").fill(companyName);
  const directoryCard = reader.page.locator("#companies article", {hasText: companyName});
  await directoryCard.getByText("0 篇面经").waitFor();
  await directoryCard.getByRole("button", {name:"订阅", exact:true}).click();
  await directoryCard.getByRole("button", {name:"取消订阅"}).click();
  await directoryCard.getByRole("button", {name:"订阅", exact:true}).waitFor();
  record("company_directory_supports_subscription_before_publication", true);

  // Continue the editor after saving draft, then submit through normal author flow.
  await author.page.goto(base + "/article/experience/edit?articleId=" + author.articleId, { waitUntil: "load" });
  await author.page.locator("#title").waitFor();
  await author.page.waitForFunction(expected => document.querySelector("#title").value === expected, title);
  assert((await author.page.locator(".CodeMirror").first().evaluate(el => el.CodeMirror.getValue())).includes("Redis"));
  await clickAndWait(author.page, "#submitPost", "/experience/api/save");
  await admin.page.reload({ waitUntil: "load" });
  const adminRow = admin.page.locator("#experienceRows tr", { hasText: title });
  await adminRow.waitFor();
  record("author_submit_enters_review_and_admin_sees_it", (await adminRow.innerText()).includes("待审核"));
  await adminRow.getByRole("button", { name: "预览", exact: true }).click();
  await admin.page.locator("#previewMask").waitFor({ state: "visible" });
  assert((await admin.page.locator("#previewContent").innerText()).includes("Redis 与 MySQL 复盘"));
  record("admin_preview_renders_real_author_content", true);
  await admin.page.locator("#closePreview").click();
  await approve(admin.page, title);
  await author.page.goto(base + "/article/experience/mine", { waitUntil: "load" });
  await author.page.locator("body", { hasText: title }).waitFor();
  record("admin_ui_approve_publishes_author_experience", (await author.page.locator("body").innerText()).includes("已上线"));

  // Reader opens the public detail from the library UI and subscribes both targets.
  await reader.page.goto(base + "/article/experience?companyId=" + companyId, { waitUntil: "load" });
  const cardLink = reader.page.locator("#experienceList a", { hasText: title }).first();
  await cardLink.waitFor();
  await cardLink.click();
  await reader.page.locator('[data-sub-type="company"]').waitFor();
  assert((await reader.page.locator("body").innerText()).includes("Redis 与 MySQL 复盘"));
  assert.equal((await reader.page.locator(".selected-domain .nav-link").innerText()).trim(), "面经库");
  record("experience_detail_marks_experience_library_as_active_navigation_item", true);
  await toggleSubscription(reader.page, '[data-sub-type="company"]', "取消订阅公司");
  await toggleSubscription(reader.page, '[data-sub-type="job_position"]', "取消订阅岗位");
  record("reader_detail_subscribes_company_and_position_through_ui", true);
  await reader.page.waitForTimeout(1000);
  assert(reader.frames.some(f => f.includes("CONNECTED")) && reader.sent.some(f => f.includes("SUBSCRIBE") && f.includes("/user/msg")));
  record("reader_browser_opens_real_stomp_websocket_and_subscribes_private_channel", true);
  await reader.page.locator(".toast").first().waitFor({state: "hidden", timeout: 12000});
  await shot(reader.page, "03-reader-experience-detail");

  const otherTab = await reader.context.newPage();
  const subscribed = new Promise(resolve => otherTab.on("websocket", ws => {
    ws.on("framesent", f => {
      if (String(f.payload).includes("/user/msg")) resolve(true);
    });
  }));
  await otherTab.goto(base + "/");
  await Promise.race([subscribed, otherTab.waitForTimeout(8000).then(() => { throw Error("second tab subscription timeout"); })]);
  await otherTab.close();

  // Second article: author submits new experience, admin approves; reader remains connected.
  await createExperience(author, { title: title2, markdown: markdown2, companyId, jobId, saveDraft: false, rounds: [["technical", "passed"], ["technical", "passed"]] });
  await admin.page.reload({ waitUntil: "load" });
  await approve(admin.page, title2);
  const notificationFrame = await waitFor(() => reader.frames.find(f => f.includes("新面经") && f.includes(title2)), 20000);
  assert(notificationFrame.includes('system'));
  const toast = await waitFor(async () => {
    const text = await reader.page.locator("body").innerText();
    return text.includes("新面经") && text.includes(title2) ? text : null;
  }, 8000);
  record("reader_receives_one_real_websocket_subscription_notification", toast.includes("新面经") && toast.includes(title2));
  await shot(reader.page, "04-reader-real-websocket-toast");

  // Public library filters and public detail rendering.
  await reader.page.goto(base + "/article/experience", { waitUntil: "load" });
  await reader.page.locator("#companyId option").filter({ hasText: companyName }).waitFor({ state: "attached" });
  await reader.page.locator("#companyId").selectOption(String(companyId));
  await reader.page.locator("#jobPositionId").selectOption(String(jobId));
  await reader.page.locator("#advanced summary").click();
  await reader.page.locator("#batchYear").fill("2027");
  await reader.page.locator("#season").selectOption("fall");
  await reader.page.locator("#overallResult").selectOption("passed");
  await reader.page.locator("#difficulty").selectOption("4");
  await reader.page.locator("#roundStage").selectOption("technical");
  await reader.page.locator("#roundOrder").fill("2");
  await reader.page.locator("#roundResult").selectOption("passed");
  const filtered = reader.page.waitForResponse(r => {
    const u = new URL(r.url());
    return u.pathname.endsWith("/experience/api/list") && u.searchParams.get("roundOrder") === "2"
      && u.searchParams.get("roundStage") === "technical" && u.searchParams.get("companyId") === String(companyId)
      && u.searchParams.get("jobPositionId") === String(jobId);
  });
  await reader.page.getByRole("button", {name:"应用筛选"}).click();
  const filteredJson = await (await filtered).json();
  assert.equal(filteredJson.status.code, 0);
  assert.equal(Number(filteredJson.result.total), 2);
  await reader.page.locator("#experienceList .mj-exp-card").first().waitFor();
  const listText = await reader.page.locator("#experienceList").innerText();
  assert(listText.includes(title) && listText.includes(title2));
  record("browser_company_job_batch_difficulty_round_filter_returns_matching_experiences", true);
  await shot(reader.page, "05-filtered-experience-library");

  // Real ES search UI: wait for sync to be searchable, then submit filter form.
  await reader.page.goto(base + "/article/experience/search", { waitUntil: "load" });
  await reader.page.locator("#advanced summary").click();
  await reader.page.locator("#keyword").fill("Redis");
  await reader.page.locator("#companyId").selectOption(String(companyId));
  await reader.page.locator("#roundStage").selectOption("technical");
  await reader.page.locator("#roundOrder").fill("2");
  const searched = reader.page.waitForResponse(r => r.url().includes("/experience/api/search?") && r.url().includes("roundOrder=2"));
  await reader.page.locator("#filterForm").evaluate(form => form.requestSubmit());
  const hit = (await (await searched).json()).result;
  assert.equal(hit.source, "elasticsearch");
  assert.equal(hit.keywordApplied, true);
  await reader.page.waitForFunction(() => document.querySelector("#resultSummary")?.innerText.includes("全文") && !document.querySelector("#resultSummary")?.innerText.includes("正在加载"), null, { timeout: 25000 });
  const searchText = await reader.page.locator("body").innerText();
  assert(searchText.includes(title) && searchText.includes("全文检索"));
  record("real_es_search_ui_renders_company_technical_second_round_result", true);
  await shot(reader.page, "06-fulltext-search");

  // Persisted offline list via existing notice page.
  await reader.page.goto(base + "/notice/system", { waitUntil: "load" });
  await reader.page.waitForFunction(t => document.body.innerText.includes(t), title2, { timeout: 8000 }).catch(() => {});
  const noticeText = await reader.page.locator("body").innerText();
  assert(noticeText.includes(title2));
  record("subscription_notification_is_persisted_and_visible_on_notice_page", true);
  await shot(reader.page, "07-notice-list");
  assert.equal(reader.frames.filter(f => f.includes("新面经") && f.includes(title2)).length, 1);
  record("single_notification_frame_for_dual_subscription", true);
  record("remaining_tab_receives_notification_after_other_tab_closes", true);
  await reader.page.goto(base + "/");
  await reader.page.locator("#bayHome .mj-exp-card", {hasText:title2}).waitFor();
  await shot(reader.page, "09-home");
  await reader.page.goto(base + "/article/experience/companies");
  await reader.page.locator("#companies article", {hasText:companyName}).getByText("2 篇面经").waitFor();
  await shot(reader.page, "10-companies");
  for (const type of ["article","collection","read"]) {
    await reader.page.goto(base + "/user/902?homeSelectType=" + type);
    await reader.page.locator(".bay-personal").waitFor();
    if (type === "article") await shot(reader.page, "11-profile");
  }
  const historyPath = base + "/user/api/articleList?userId=902&homeSelectType=read&page=1";
  const guest = await browser.newContext();
  for (const context of [reader.context, author.context, guest]) {
    const response = await context.request.get(historyPath);
    const data = await response.json();
    assert.equal(data.status.code, 0);
    assert.equal(JSON.stringify(data.result).includes(title), context === reader.context);
  }
  await guest.close();
  record("reading_history_visible_to_owner_only", true);
  await reader.page.goto(base + "/user/901");
  assert.equal(await reader.page.locator(".bay-personal").count(), 0);
  record("personal_navigation_only_on_own_profile", true);
  await reader.page.goto(base + "/?tab=articles");
  await reader.page.locator(".home-nav-classify").waitFor();
  record("technical_article_tab_still_available", true);
  const pageErrors = [...admin.errors, ...author.errors, ...reader.errors];
  if (pageErrors.length) console.log("PAGE_ERRORS", pageErrors);
  record("browser_pages_have_no_uncaught_javascript_errors", pageErrors.length === 0);
  await reader.page.setViewportSize({ width: 390, height: 844 });
  const mobileOverflow = {};
  for (const route of ["/", "/article/experience/companies", "/article/experience", "/article/experience/search"]) {
    await reader.page.goto(base + route, { waitUntil: "load" });
    await reader.page.waitForTimeout(900);
    if (!route.endsWith("companies")) {
      const card = reader.page.locator("#experienceList .mj-exp-card").first();
      await card.waitFor();
      const bounds = await card.boundingBox();
      assert(bounds.y >= 0 && bounds.y + bounds.height <= 844, route + " first card outside viewport");
    }
    if (route === "/") await shot(reader.page, "12-mobile-home");
    mobileOverflow[route] = await reader.page.evaluate(() => document.documentElement.scrollWidth > innerWidth + 1);
  }
  record("mobile_width_390_library_and_search_have_no_horizontal_overflow", !Object.values(mobileOverflow).some(Boolean));
  await reader.page.goto(base + "/article/experience", { waitUntil: "load" });
  await reader.page.waitForTimeout(800);
  await shot(reader.page, "08-mobile-experience-library");
  assert.deepEqual([...reader.errors, ...author.errors, ...admin.errors], []);
  console.log("WB_FRAMES", reader.frames.length, "WB_SENT", reader.sent.length);
} catch (error) {
  failure = error;
  console.error("BROWSER_FAILURE", error?.stack || error);
} finally {
  if (failure) for (const ctx of browser.contexts()) {
    for (const p of ctx.pages()) await shot(p, "failure-" + browser.contexts().indexOf(ctx)).catch(() => {});
  }
  await browser.close();
}
fs.writeFileSync(path.join(out, "checks.json"), JSON.stringify({ checks, failure: failure ? String(failure.message || failure) : null }, null, 2));
if (failure || !Object.values(checks).every(Boolean)) process.exit(1);

async function makePage(role) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: "zh-CN" });
  const page = await context.newPage();
  const errors = [];
  const frames = [], sent = [];
  page.on("pageerror", e => errors.push(e.message));
  page.on("websocket", ws => {
    ws.on("framereceived", f => frames.push(String(f.payload)));
    ws.on("framesent", f => sent.push(String(f.payload)));
  });
  return { role, context, page, errors, frames, sent };
}
async function login(page, username) {
  page.on("dialog", d => d.accept());
  await page.goto(base + "/", { waitUntil: "load" });
  await page.locator('.nav-right a[data-target="#loginModal"]').click();
  await page.locator("#username").fill(username);
  await page.locator("#password").fill(password);
  const responsePromise = page.waitForResponse(r => r.url().endsWith("/login/username") && r.request().method() === "POST");
  await page.locator('#login-form button[type="submit"]').click();
  const response = await responsePromise;
  assert(response.ok(), "login HTTP response must be successful");
  await page.waitForTimeout(800);
  assert(!(await page.locator("#loginModal").isVisible()));
  assert((await page.locator(".nav-right").innerText()).includes("知识星球授权"), "login should expose authenticated navigation");
}
async function shot(page, name) {
  const filename = path.join(out, name + ".png");
  await page.screenshot({ path: filename, fullPage: true });
  shots.push(filename);
}
async function clickAndWait(page, selector, urlPart, wantArticleId = false) {
  const wait = page.waitForResponse(r => r.url().includes(urlPart) && r.request().method() === "POST");
  await page.locator(selector).click();
  let response;
  try {
    response = await wait;
  } catch (error) {
    console.log("FORM_NOT_SUBMITTED", urlPart, await page.locator(".toast").allInnerTexts(),
      await page.locator("#experienceForm select, #experienceForm input:not([type=hidden])").evaluateAll(els => els.map(e => [e.id, e.value])));
    throw error;
  }
  assert(response.ok(), "POST should complete with successful HTTP status");
  await page.waitForTimeout(600);
  if (wantArticleId) {
    assert(new URL(page.url()).pathname.endsWith("/experience/edit"), "save draft should redirect to editor");
    return { articleId: Number(new URL(page.url()).searchParams.get("articleId")) };
  }
  return {};
}
async function approve(page, targetTitle) {
  await page.reload({ waitUntil: "load" });
  const row = page.locator("#experienceRows tr", { hasText: targetTitle });
  await row.waitFor();
  const responseWait = page.waitForResponse(r => r.url().includes("/api/admin/experience/review") && r.request().method() === "POST");
  await row.getByRole("button", { name: "通过上线", exact: true }).click();
  const response = await responseWait;
  const json = await response.json();
  assert.equal(json.status.code, 0, JSON.stringify(json));
  await page.waitForTimeout(500);
}
async function toggleSubscription(page, selector, expected) {
  const wait = page.waitForResponse(r => r.url().includes("/subscriptions/") && r.request().method() === "POST");
  await page.locator(selector).click();
  const json = await (await wait).json();
  assert.equal(json.status.code, 0, JSON.stringify(json));
  await page.locator(selector).filter({ hasText: expected }).waitFor();
}
async function createExperience(owner, opts) {
  const page = owner.page;
  await page.goto(base + "/article/experience/edit", { waitUntil: "load" });
  await page.waitForFunction(id => [...document.querySelectorAll("#companyId option")].some(o => o.value === String(id)), opts.companyId);
  await page.waitForFunction(() => Boolean(window.jQuery && window.jQuery._data(document.querySelector("#saveDraft"), "events") && window.jQuery._data(document.querySelector("#saveDraft"), "events").click));
  await page.locator("#title").fill(opts.title);
  await page.locator("#shortTitle").fill(opts.title.slice(0, 25));
  await page.locator("#summary").fill("真实浏览器验收摘要：Redis、MySQL 和技术二面。");
  await page.locator("#categoryId").selectOption({ index: 1 });
  const tagValue = await page.locator("#tagIds option").first().getAttribute("value");
  await page.locator("#tagIds").selectOption(tagValue);
  await page.evaluate(md => { const cm = document.querySelector("#paiEditor .CodeMirror").CodeMirror; cm.setValue(md); cm.save(); }, opts.markdown);
  await page.locator("#companyId").selectOption(String(opts.companyId));
  await page.locator("#jobPositionId").selectOption(String(opts.jobId));
  await page.locator("#recruitType").selectOption("campus");
  await page.locator("#batchYear").fill("2027");
  await page.locator("#season").selectOption("fall");
  await page.locator("#overallResult").selectOption("passed");
  await page.locator("#difficulty").selectOption("4");
  while ((await page.locator(".mj-exp-round-row").count()) < opts.rounds.length) await page.locator("#addRound").click();
  for (let i = 0; i < opts.rounds.length; i++) {
    await page.locator(".round-stage").nth(i).selectOption(opts.rounds[i][0]);
    await page.locator(".round-result").nth(i).selectOption(opts.rounds[i][1]);
  }
  if (opts.saveDraft) {
    const result = await clickAndWait(page, "#saveDraft", "/experience/api/save", true);
    assert(result.articleId);
    owner.articleId = result.articleId;
    await page.waitForFunction(id => location.href.includes("articleId=" + id) || document.querySelector("#experienceForm")?.dataset.articleId === String(id), result.articleId);
  } else {
    await clickAndWait(page, "#submitPost", "/experience/api/save");
  }
}
async function waitFor(fn, timeout) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    const value = await fn();
    if (value) return value;
    await new Promise(r => setTimeout(r, 200));
  }
  throw new Error("browser wait timeout");
}
