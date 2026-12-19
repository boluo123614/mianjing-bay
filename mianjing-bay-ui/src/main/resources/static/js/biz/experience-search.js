(function ($, UI) {
  "use strict";
  var root = "/article/experience";
  var api = root + "/api/";
  var list = document.getElementById("experienceList");
  var add = UI.appendText;
  function link(parent, name, href) {
    var a = add(parent, "a", "", name);
    a.href = href;
    return a;
  }
  function error(parent) {
    return function (failure) { parent.textContent = failure.message; };
  }
  var filterIds = ["keyword", "companyId", "jobPositionId", "recruitType", "batchYear", "season",
    "overallResult", "difficulty", "roundStage", "roundOrder", "roundResult"];

  function appendMarked(parent, fragment) {
    var parts = String(fragment || "").split(/(<em>|<\/em>)/i);
    var strong = null;
    parts.forEach(function (part) {
      if (/^<em>$/i.test(part)) {
        strong = document.createElement("em");
        parent.appendChild(strong);
      } else if (/^<\/em>$/i.test(part)) {
        strong = null;
      } else if (part) {
        (strong || parent).appendChild(document.createTextNode(part));
      }
    });
  }

  function renderHighlights(card, highlights) {
    if (!highlights || highlights.length === 0) return;
    var box = UI.appendText(card, "div", "mj-exp-highlights", "");
    highlights.forEach(function (snippet, index) {
      var line = UI.appendText(box, "div", "", "");
      UI.appendText(line, "span", "label", snippet.fieldName || "命中");
      appendMarked(line, snippet.fragment || "");
      if (index < highlights.length - 1) UI.appendText(box, "div", "mj-exp-help", "·");
    });
  }

  function renderCard(hit) {
    var item = hit.article;
    var card = document.createElement("article");
    card.className = "mj-exp-card";
    var heading = UI.appendText(card, "h3", "", "");
    var link = document.createElement("a");
    link.href = item.urlSlug ? "/" + encodeURIComponent(item.urlSlug) : "/article/detail/" + item.articleId;
    link.textContent = item.title || "未命名面经";
    heading.appendChild(link);
    var chips = UI.appendText(card, "div", "mj-exp-chips", "");
    UI.chip(chips, item.companyName || "公司未填写");
    UI.chip(chips, item.jobPositionName || "岗位未填写");
    UI.chip(chips, item.recruitTypeLabel || "");
    UI.chip(chips, item.batchYear ? item.batchYear + " " + (item.seasonLabel || "") : "");
    UI.chip(chips, item.overallResultLabel ? "结果：" + item.overallResultLabel : "", "bay-result");
    UI.chip(chips, item.difficulty ? "难度 " + item.difficulty : "");
    var rounds = UI.appendText(card, "div", "mj-exp-chips", "");
    (item.rounds || []).forEach(function (round) {
      var text = round.roundLabel || round.stageLabel || round.stageCode;
      if (round.roundResultLabel) text += " · " + round.roundResultLabel;
      UI.chip(rounds, text);
    });
    (item.tags || []).forEach(function (tag) { UI.chip(rounds, "#" + tag.tag); });
    var meta = "作者：" + (item.authorName || "面经湾用户");
    if (item.firstPublishedAt) meta += " · 首次上线：" + UI.dateTime(item.firstPublishedAt);
    UI.appendText(card, "div", "mj-exp-card-meta", meta);
    if (item.summary) UI.appendText(card, "p", "mj-exp-summary-text", item.summary);
    renderHighlights(card, hit.highlights || []);
    list.appendChild(card);
  }

  function renderAggregation(title, key, buckets) {
    if (!buckets || buckets.length === 0) return;
    var row = UI.appendText($("#searchAggregations")[0], "div", "mj-exp-agg", "");
    UI.appendText(row, "span", "mj-exp-summary", title + "：");
    buckets.slice(0, 12).forEach(function (bucket) {
      var button = UI.appendText(row, "button", "mj-exp-chip", bucket.label + " (" + bucket.count + ")");
      button.type = "button";
      button.onclick = function () {
        if (key === "companies") $("#companyId").val(bucket.key);
        else if (key === "jobPositions") $("#jobPositionId").val(bucket.key);
        else if (key === "results") $("#overallResult").val(bucket.key);
        else if (key === "difficulties") $("#difficulty").val(bucket.key);
        applyFilters();
      };
    });
  }

  function home() {
    UI.get(api + "list", { size: 8 }).done(function (data) {
      list.textContent = data.list.length ? "" : "还没有公开面经，欢迎分享你的第一篇面经。";
      data.list.forEach(function (article) { renderCard({ article: article }); });
    }).fail(error(list));
    var jobs = document.getElementById("bayJobs");
    UI.get(api + "options").done(function (data) {
      data.positions.slice(0, 4).forEach(function (job) {
        link(jobs, job.name, root + "?jobPositionId=" + job.id);
      });
    }).fail(error(jobs));
    var top = document.getElementById("bayTop");
    UI.get(api + "companies").done(function (rows) {
      rows.filter(function (c) { return c.experienceCount > 0; }).slice(0, 6).forEach(function (c, i) {
        var row = link(top, "", root + "?companyId=" + c.id);
        add(row, "b", "", i + 1);
        add(row, "span", "", c.name);
        add(row, "small", "", c.experienceCount + " 篇");
      });
      if (!top.children.length) top.textContent = "暂无公开面经";
    }).fail(error(top));
  }

  function directory() {
    var loggedIn = $("#bayCompanies").attr("data-login") === "true";
    var companies = document.getElementById("companies");
    var following = new Set(), busy = new Set();
    var rows = [], ready = !loggedIn;
    function render() {
      var query = $("#findCompany").val().trim().toLowerCase();
      companies.textContent = "";
      rows.filter(function (c) { return c.name.toLowerCase().includes(query); }).forEach(function (c) {
        var card = add(companies, "article", "bay-box", "");
        var title = link(card, c.name, root + "?companyId=" + c.id);
        add(title, "small", "", c.experienceCount + " 篇面经");
        var on = following.has(String(c.id));
        var btn = add(card, "button", on ? "mj-exp-btn" : "bay-action", on ? "取消订阅" : "订阅");
        btn.disabled = !ready || busy.has(c.id);
        btn.onclick = function () {
          if (!loggedIn) return $("#loginModal").modal("show");
          busy.add(c.id);
          btn.disabled = true;
          UI.post(api + "subscriptions/" + (on ? "unsubscribe" : "subscribe"),
            { targetType: "company", targetId: c.id }).done(function () {
              if (on) following.delete(String(c.id));
              else following.add(String(c.id));
              $("#companyStatus").text((on ? "已取消订阅 " : "已订阅 ") + c.name);
            }).always(function () { busy.delete(c.id); render(); });
        };
      });
      if (!companies.children.length) companies.textContent = "未找到公司";
    }
    UI.get(api + "companies").done(function (data) {
      rows = data;
      $("#findCompany").on("input", render);
      render();
    }).fail(error(companies));
    if (loggedIn) UI.get(api + "subscriptions").done(function (data) {
      data.forEach(function (s) { if (s.targetType === "company") following.add(String(s.targetId)); });
      ready = true;
      if (rows.length) render();
    }).fail(error(document.getElementById("companyStatus")));
  }

  // 翻页只使用已提交的筛选，丢弃过期响应。
  var filters = {}, requestId = 0, page = 0, cursor = null;
  function applyFilters() {
    var data = {};
    filterIds.forEach(function (id) {
      var field = document.getElementById(id);
      if (field.value.trim()) data[id] = field.value.trim();
    });
    if (Boolean(data.roundStage) !== Boolean(data.roundOrder) || (data.roundResult && !data.roundStage)) {
      $("#advanced").prop("open", true);
      $("#searchNotice").text("请同时选择面试轮次并填写阶段内第几轮。");
      return;
    }
    filters = data;
    var url = new URL(location.href);
    url.search = new URLSearchParams(filters).toString();
    history.replaceState(null, "", url);
    var chosen = $("#chosen").empty()[0];
    Object.keys(filters).forEach(function (key) {
      var field = document.getElementById(key);
      var label = field.options ? field.selectedOptions[0].textContent : filters[key];
      var title = field.labels.length ? field.labels[0].textContent : "关键词";
      var button = add(chosen, "button", "mj-exp-chip", title + " · " + label + " ×");
      button.type = "button";
      button.onclick = function () {
        field.value = "";
        if (["roundStage", "roundOrder"].includes(key)) $("#roundStage,#roundOrder,#roundResult").val("");
        applyFilters();
      };
    });
    page = 0;
    cursor = null;
    list.textContent = "";
    $("#facets").prop({ hidden: true, open: false });
    load();
  }

  function load() {
    var current = ++requestId;
    var data = Object.assign({ size: 10 }, filters);
    var search = Boolean(data.keyword);
    if (search) data.page = page + 1;
    else if (cursor) data.cursor = cursor;
    $("#loadMore").hide();
    $("#resultSummary").text("正在加载面经…");
    $("#searchNotice").empty();
    UI.get(api + (search ? "search" : "list"), data).done(function (result) {
      if (current !== requestId) return;
      var degraded = search && result.keywordApplied === false;
      if (page && search && degraded !== filtersDegraded) {
        $("#searchNotice").text("检索服务状态发生变化，请重新搜索。");
        $("#resultSummary").text("已暂停加载");
        return;
      }
      filtersDegraded = degraded;
      if (degraded) add($("#searchNotice")[0], "div", "mj-exp-warning",
        "全文搜索暂不可用，关键词「" + data.keyword + "」未生效。以下仅按其他条件筛选。");
      if (search && !page && result.aggregations) {
        $("#searchAggregations").empty();
        var groups = result.aggregations;
        renderAggregation("公司", "companies", groups.companies);
        renderAggregation("岗位", "jobPositions", groups.jobPositions);
        renderAggregation("难度", "difficulties", groups.difficulties);
        renderAggregation("结果", "results", groups.results);
        $("#facets").prop("hidden", !$("#searchAggregations").children().length);
      }
      (result.list || []).forEach(function (row) { renderCard(search ? row : { article: row }); });
      var count = list.children.length;
      $("#resultSummary").text((search && !degraded ? "全文检索" : "最新面经") +
        " · 已显示 " + count + " 篇" + (result.partial ? "（仅展示已核验结果）" : ""));
      if (!count) add(list, "div", "mj-exp-empty", "暂无匹配的公开面经，试试减少筛选条件。");
      page++;
      cursor = result.nextCursor;
      $("#loadMore").text("加载更多").toggle(Boolean(result.hasMore && (search || cursor)));
    }).fail(function (failure) {
      if (current !== requestId) return;
      $("#resultSummary").text(failure.message);
      $("#loadMore").text("重试").show();
    });
  }
  var filtersDegraded = false;

  function library() {
    $("#filterForm").on("submit", function (e) { e.preventDefault(); });
    UI.get(api + "options").done(function (options) {
      UI.fillSelect("companyId", options.companies, "全部公司");
      UI.fillSelect("jobPositionId", options.positions, "全部岗位");
      UI.fillSelect("recruitType", options.recruitTypes, "不限");
      UI.fillSelect("season", options.seasons, "不限");
      UI.fillSelect("overallResult", options.results, "不限");
      UI.fillSelect("roundStage", options.stages, "不限轮次");
      UI.fillSelect("roundResult", options.results, "不限");
      var query = new URLSearchParams(location.search);
      filterIds.forEach(function (key) {
        if (!query.get(key)) return;
        var field = document.getElementById(key);
        if (field.options && !Array.from(field.options).some(function (o) { return o.value === query.get(key); })) {
          field.add(new Option("未启用", query.get(key)));
        }
        field.value = query.get(key);
        if (field.closest("details")) $("#advanced").prop("open", true);
      });
      $("#filterForm").on("submit", applyFilters);
      $("#loadMore").on("click", load);
      $("#resetFilter").on("click", function () {
        filterIds.forEach(function (key) { $("#" + key).val(""); });
        $("#advanced").prop("open", false);
        applyFilters();
      });
      applyFilters();
    }).fail(error(document.getElementById("resultSummary")));
  }
  $(function () {
    if ($("#bayHome").length) home();
    if ($("#bayCompanies").length) directory();
    if ($("#bayLibrary").length) library();
  });
})(jQuery, window.ExperienceUI);
