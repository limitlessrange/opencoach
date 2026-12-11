// OpenCoach service worker (ADR 0031 sections 6 and 7; D79). A classic script served from the root, so its scope is the
// whole origin; next.config.ts serves it with `Cache-Control: no-cache`. It is registered only from Instellingen >
// Meldingen, after a tap (L8).
//
//  - push: shows the notification the backend built (title, body, tag, actions are already in the user's language).
//  - notificationclick: focuses an open OpenCoach window and navigates it to the url, or opens a window.
//  - notificationclick on the action GOOD or HARD (T1): PUTs the feel same-origin as JSON, with the login cookie, and
//    closes the notification without opening a window. When the save fails the page /workouts/{id}?feel=1 opens
//    instead, so a tap is never lost (D79 section 3).
//
// The handlers are plain functions of a fake-able `self`, so tests/sw.test.ts runs this very file.
(function (scope) {
  var FEEL_ACTIONS = { GOOD: true, HARD: true };

  /** The payload is JSON {type, title, body, url, tag, actions?, activityId?} (ADR 0031 section 6); anything else is empty. */
  function readPayload(event) {
    try {
      var payload = event.data ? event.data.json() : {};
      return payload && typeof payload === "object" ? payload : {};
    } catch {
      return {};
    }
  }

  function onPush(event) {
    var p = readPayload(event);
    var options = {
      body: typeof p.body === "string" ? p.body : "",
      tag: typeof p.tag === "string" ? p.tag : undefined,
      icon: "/apple-icon",
      data: { url: typeof p.url === "string" ? p.url : "/", activityId: p.activityId == null ? null : p.activityId },
      actions: Array.isArray(p.actions)
        ? p.actions.map(function (a) {
            return { action: a.action, title: a.title };
          })
        : [],
    };
    // userVisibleOnly: every push must show something, even an empty payload.
    event.waitUntil(scope.registration.showNotification(typeof p.title === "string" && p.title ? p.title : "OpenCoach", options));
  }

  /**
   * ADR 0031 A3.7: only same-origin paths. The url is resolved against the origin; any other origin ("https://evil.example",
   * "//evil.example", "javascript:...") or an unparsable url becomes "/", and only pathname + search are kept.
   */
  function safeTarget(url) {
    var origin = scope.location.origin;
    try {
      var u = new URL(url, origin);
      return u.origin === origin ? origin + u.pathname + u.search : origin + "/";
    } catch {
      return origin + "/";
    }
  }

  /** Focuses a window of this origin and navigates it to `url` (same origin only), else opens a new window. */
  function openUrl(url) {
    var target = safeTarget(url);
    return scope.clients.matchAll({ type: "window", includeUncontrolled: true }).then(function (windows) {
      var own = windows.filter(function (w) {
        return new URL(w.url).origin === scope.location.origin;
      });
      if (own.length === 0) return scope.clients.openWindow(target);
      var client = own[0];
      return Promise.resolve(client.focus()).then(function () {
        return typeof client.navigate === "function" ? client.navigate(target) : undefined;
      });
    });
  }

  /** PUT /api/workouts/{id}/feel {feel}: same-origin JSON through the unchanged /api filter. Resolves true when saved. */
  function saveFeel(activityId, feel) {
    return scope
      .fetch("/api/workouts/" + encodeURIComponent(String(activityId)) + "/feel", {
        method: "PUT",
        headers: { "content-type": "application/json" },
        credentials: "include",
        body: JSON.stringify({ feel: feel }),
      })
      .then(
        function (res) {
          return res.ok;
        },
        function () {
          return false;
        },
      );
  }

  function onNotificationClick(event) {
    var notification = event.notification;
    var data = notification.data || {};
    var url = typeof data.url === "string" ? data.url : "/";
    if (FEEL_ACTIONS[event.action] === true && data.activityId != null) {
      var fallback = "/workouts/" + encodeURIComponent(String(data.activityId)) + "?feel=1";
      event.waitUntil(
        saveFeel(data.activityId, event.action).then(function (saved) {
          notification.close();
          return saved ? undefined : openUrl(fallback);
        }),
      );
      return;
    }
    notification.close();
    event.waitUntil(openUrl(url));
  }

  scope.addEventListener("push", onPush);
  scope.addEventListener("notificationclick", onNotificationClick);
  scope.addEventListener("install", function () {
    // a new worker takes over at once: the push handler is all it does
    if (typeof scope.skipWaiting === "function") scope.skipWaiting();
  });
  scope.addEventListener("activate", function (event) {
    if (scope.clients && typeof scope.clients.claim === "function") event.waitUntil(scope.clients.claim());
  });
})(self);
