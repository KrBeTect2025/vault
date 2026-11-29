// Talks to the Vault API.
//
// The access token lives only in this variable (memory), never in localStorage,
// so a script injected into the page has nothing stored to steal. The refresh
// token is an HttpOnly cookie the browser sends to /api/auth by itself; after a
// page reload, or when the access token expires, refresh() gets a new one.
"use strict";

const Api = (() => {
  let accessToken = null;
  let refreshing = null; // one refresh at a time, shared by every request waiting on it

  class ApiError extends Error {
    constructor(status, body) {
      super((body && body.detail) || "Something went wrong (" + status + ")");
      this.status = status;
      this.code = body && body.code;
      this.fields = body && body.fields;
    }
  }

  async function parse(response) {
    const type = response.headers.get("Content-Type") || "";
    const body = type.includes("json") ? await response.json() : null;
    if (!response.ok) throw new ApiError(response.status, body);
    return body;
  }

  async function refresh() {
    if (!refreshing) {
      refreshing = fetch("/api/auth/refresh", { method: "POST", credentials: "same-origin" })
        .then(parse)
        .then(session => { accessToken = session.accessToken; return session; })
        .finally(() => { refreshing = null; });
    }
    return refreshing;
  }

  // An authenticated call. On a 401 it refreshes once and retries.
  async function call(method, path, { body, headers = {}, raw = false } = {}, retried = false) {
    const response = await fetch(path, {
      method,
      credentials: "same-origin",
      headers: {
        ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
        ...(accessToken ? { Authorization: "Bearer " + accessToken } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    if (response.status === 401 && !retried) {
      await refresh();
      return call(method, path, { body, headers, raw }, true);
    }
    if (raw) {
      if (!response.ok) await parse(response);
      return response;
    }
    return parse(response);
  }

  async function startSession(path, body) {
    const session = await fetch(path, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    }).then(parse);
    accessToken = session.accessToken;
    return session;
  }

  return {
    ApiError,
    login: (login, password) => startSession("/api/auth/login", { login, password }),
    signup: fields => startSession("/api/auth/signup", fields),
    resume: () => refresh(),
    logout: async () => {
      await fetch("/api/auth/logout", { method: "POST", credentials: "same-origin" });
      accessToken = null;
    },
    get: path => call("GET", path),
    post: (path, body, headers) => call("POST", path, { body, headers }),
    download: path => call("GET", path, { raw: true }),
  };
})();

// Money helpers. Amounts are typed in rupees and sent as whole paise, converted
// from the text itself (never through floating point, where 0.1 + 0.2 != 0.3).
const Money = {
  toPaise(text) {
    const clean = String(text).trim().replace(/,/g, "");
    const match = /^(\d+)(?:\.(\d{1,2}))?$/.exec(clean);
    if (!match) return null;
    return Number(match[1]) * 100 + Number((match[2] || "").padEnd(2, "0"));
  },
  format(paise) {
    return new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" }).format(paise / 100);
  },
};
