(function (window, $) {
  "use strict";

  function api(method, url, payload) {
    var deferred = $.Deferred();
    var options = { url: url, method: method, dataType: "json" };
    if (method === "GET") {
      options.data = payload || {};
    } else {
      options.contentType = "application/json";
      options.data = JSON.stringify(payload || {});
    }
    $.ajax(options).done(function (response) {
      if (!response || !response.status || response.status.code !== 0) {
        var message = response && response.status && response.status.msg
          ? response.status.msg : "操作失败，请稍后重试";
        if (window.toastr) window.toastr.error(message);
        deferred.reject({ message: message, response: response });
      } else {
        deferred.resolve(response.result);
      }
    }).fail(function (xhr) {
      var message = xhr && xhr.status === 403 ? "请先登录或确认权限" : "请求失败，请稍后重试";
      if (window.toastr) window.toastr.error(message);
      deferred.reject({ message: message, xhr: xhr });
    });
    return deferred.promise();
  }

  function get(url, params) { return api("GET", url, params); }
  function post(url, payload) { return api("POST", url, payload); }

  function two(value) { return value < 10 ? "0" + value : String(value); }
  function dateTime(value) {
    if (value === null || value === undefined || value === "") return "";
    var date = new Date(typeof value === "string" && /^\d+$/.test(value) ? Number(value) : value);
    if (isNaN(date.getTime())) return "";
    return date.getFullYear() + "-" + two(date.getMonth() + 1) + "-" + two(date.getDate())
      + " " + two(date.getHours()) + ":" + two(date.getMinutes());
  }

  function appendText(parent, tag, className, text) {
    var el = document.createElement(tag);
    if (className) el.className = className;
    if (text !== null && text !== undefined) el.textContent = text;
    (parent || document.body).appendChild(el);
    return el;
  }

  function chip(parent, text, extraClass) {
    if (text === null || text === undefined || text === "") return;
    appendText(parent, "span", "mj-exp-chip" + (extraClass ? " " + extraClass : ""), text);
  }

  function fillSelect(select, values, placeholder) {
    var el = typeof select === "string" ? document.getElementById(select) : select;
    if (!el) return;
    el.innerHTML = "";
    if (placeholder !== null && placeholder !== undefined) {
      var empty = document.createElement("option");
      empty.value = "";
      empty.textContent = placeholder;
      el.appendChild(empty);
    }
    (values || []).forEach(function (item) {
      var option = document.createElement("option");
      option.value = item.code !== undefined ? item.code : item.id;
      option.textContent = item.label !== undefined ? item.label : item.name;
      el.appendChild(option);
    });
  }

  function optionList(values) {
    return (values || []).map(function (value) { return { code: value, label: value }; });
  }

  window.ExperienceUI = {
    get: get,
    post: post,
    dateTime: dateTime,
    appendText: appendText,
    chip: chip,
    fillSelect: fillSelect,
    optionList: optionList
  };
})(window, jQuery);
