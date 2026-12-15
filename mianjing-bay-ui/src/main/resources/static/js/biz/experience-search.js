(function ($, UI) {
  "use strict";
  var page = 1;
  var loading = false;
  var totalPages = 1;
  var filterIds = ["keyword", "companyId", "jobPositionId", "recruitType", "batchYear", "season",
    "overallResult", "difficulty", "roundStage", "roundOrder", "roundResult"];

  function params(nextPage) {
    var data = { page: nextPage, size: 10 };
    filterIds.forEach(function (id) {
      var value = $.trim($("#" + id).val() || "");
      if (value !== "") data[id] = value;
    });
    return data;
  }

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
    UI.chip(chips, item.overallResultLabel ? "结果：" + item.overallResultLabel : "");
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
    $("#searchList").append(card);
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
        load(1);
      };
    });
  }

  function render(result) {
    var source = result.source === "elasticsearch" ? "Elasticsearch 全文检索" : "MySQL 结构化查询";
    $("#searchSummary").text(source + " · 共 " + result.total + " 条" + (result.partial ? "（候选超过复核窗口，仅展示已核验结果）" : ""));
    var notice = $("#searchNotice").empty();
    if (result.message) UI.appendText(notice[0], "div", "mj-exp-warning", result.message);
    if (result.degraded && result.keyword && result.keywordApplied === false) {
      UI.appendText(notice[0], "div", "mj-exp-warning", "当前结果未应用关键词“" + result.keyword + "”，仅按结构化条件返回。");
    }
    var aggs = $("#searchAggregations").empty();
    if (result.aggregations) {
      renderAggregation("公司", "companies", result.aggregations.companies);
      renderAggregation("岗位", "jobPositions", result.aggregations.jobPositions);
      renderAggregation("难度", "difficulties", result.aggregations.difficulties);
      renderAggregation("结果", "results", result.aggregations.results);
    }
    $("#searchList").empty();
    (result.list || []).forEach(renderCard);
    if (!result.list || result.list.length === 0) {
      UI.appendText($("#searchList")[0], "div", "mj-exp-empty", "没有找到匹配且当前仍公开的面经。");
    }
    page = result.page || 1;
    totalPages = Math.max(1, Math.ceil((result.total || 0) / (result.pageSize || 10)));
    $("#prevSearchPage").toggle(page > 1);
    $("#nextSearchPage").toggle(Boolean(result.hasMore));
  }

  function load(targetPage) {
    if (loading) return;
    loading = true;
    $("#searchSummary").text("正在检索…");
    UI.get("/article/experience/api/search", params(targetPage)).done(render).fail(function (failure) {
      $("#searchSummary").text("搜索失败：" + failure.message);
    }).always(function () { loading = false; });
  }

  $(function () {
    UI.get("/article/experience/api/options").done(function (options) {
      UI.fillSelect("companyId", options.companies || [], "全部公司");
      UI.fillSelect("jobPositionId", options.positions || [], "全部岗位");
      UI.fillSelect("recruitType", options.recruitTypes || [], "不限");
      UI.fillSelect("season", options.seasons || [], "不限");
      UI.fillSelect("overallResult", options.results || [], "不限");
      UI.fillSelect("roundStage", options.stages || [], "不限轮次");
      UI.fillSelect("roundResult", options.results || [], "不限");
    }).always(function () { load(1); });
    $("#fullTextForm").on("submit", function (event) { event.preventDefault(); load(1); });
    $("#resetSearch").on("click", function () {
      filterIds.forEach(function (id) { $("#" + id).val(""); });
      load(1);
    });
    $("#prevSearchPage").on("click", function () { if (page > 1) load(page - 1); });
    $("#nextSearchPage").on("click", function () { if (page < totalPages) load(page + 1); });
  });
})(jQuery, window.ExperienceUI);
