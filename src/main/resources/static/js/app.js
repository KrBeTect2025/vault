// The Vault page. Every piece of text that came from a user (names, notes) is
// put on the page with textContent, never innerHTML, so it can't run as code.
"use strict";

const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
const time = new Intl.DateTimeFormat("en-IN", { timeStyle: "short", timeZone: "Asia/Kolkata" });
const when = new Intl.DateTimeFormat("en-IN", { dateStyle: "medium", timeStyle: "short", timeZone: "Asia/Kolkata" });

const dayKey = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }); // yyyy-mm-dd in IST
const dayName = new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "long", year: "numeric", timeZone: "Asia/Kolkata" });

const state = { user: null, direction: "all", page: 0, userSearch: "", lastDay: null, demo: { enabled: false, accounts: [] } };

// ---------- small helpers ----------

function el(tag, props = {}, children = []) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (key === "text") node.textContent = value;
    else if (key === "class") node.className = value;
    else node.setAttribute(key, value);
  }
  for (const child of [].concat(children)) if (child) node.append(child);
  return node;
}

let toastTimer;
function toast(message) {
  const box = $("#toast");
  box.textContent = message;
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.hidden = true; }, 3200);
}

function showError(form, error) {
  const target = $("[data-error]", form) || form.nextElementSibling;
  if (!target) return;
  if (!error) { target.textContent = ""; return; }
  const fields = error.fields ? Object.entries(error.fields).map(([f, m]) => f + ": " + m).join(", ") : "";
  const text = fields || error.message;
  target.textContent = text.charAt(0).toUpperCase() + text.slice(1);
}

// Disables the form while a request runs. A network failure keeps the
// Idempotency-Key, so pressing the button again is a safe retry; any answer
// from the server (success or a clear error) ends that attempt and the key.
async function submitting(form, work) {
  const buttons = $$("button", form);
  buttons.forEach(b => { b.disabled = true; });
  showError(form, null);
  try {
    await work();
    delete form.dataset.key;
  } catch (error) {
    if (error instanceof Api.ApiError) delete form.dataset.key;
    showError(form, error instanceof Api.ApiError ? error : new Error("Network problem: check your connection and try again."));
  } finally {
    buttons.forEach(b => { b.disabled = false; });
  }
}

function keyFor(form) {
  if (!form.dataset.key) form.dataset.key = crypto.randomUUID();
  return form.dataset.key;
}

function initials(text) {
  const name = text.replace(/^(Sent to|Received from)\s+/, "");
  return name.split(/\s+/).map(w => w[0] || "").join("").slice(0, 2).toUpperCase();
}

// ---------- views ----------

function showAuth() {
  state.user = null;
  $("#app-view").hidden = true;
  $("#auth-view").hidden = false;
}

function showApp(user) {
  state.user = user;
  $("#auth-view").hidden = true;
  $("#app-view").hidden = false;
  $("#who-name").textContent = user.fullName;
  renderQuickPay();
  const isAdmin = user.role === "ADMIN";
  $("#admin-link").hidden = !isAdmin;
  $('[data-page="wallet"]').hidden = isAdmin; // admins have no wallet
  openPage(isAdmin ? "admin" : "wallet");
}

function openPage(name) {
  $$("[data-page]").forEach(b => b.classList.toggle("is-active", b.dataset.page === name));
  $("#wallet-page").hidden = name !== "wallet";
  $("#admin-page").hidden = name !== "admin";
  if (name === "wallet") refreshWallet();
  if (name === "admin") refreshAdmin();
}

// ---------- wallet page ----------

async function refreshWallet() {
  const wallet = await Api.get("/api/wallet");
  $("#balance").textContent = Money.format(wallet.balancePaise);
  const frozen = wallet.status === "FROZEN";
  const pill = $("#wallet-status");
  pill.textContent = frozen ? "Frozen" : "Active";
  pill.classList.toggle("is-frozen", frozen);
  $("#frozen-banner").hidden = !frozen;
  await loadActivity(true);
}

async function loadActivity(reset) {
  if (reset) state.page = 0;
  const query = "?direction=" + state.direction + "&page=" + state.page + "&size=10";
  const result = await Api.get("/api/wallet/transactions" + query);
  const list = $("#activity");
  if (reset) { list.replaceChildren(); state.lastDay = null; }
  for (const tx of result.items) {
    const day = dayKey.format(new Date(tx.createdAt));
    if (day !== state.lastDay) {
      state.lastDay = day;
      list.append(el("li", { class: "day", text: dayLabel(day, tx.createdAt) }));
    }
    list.append(activityRow(tx));
  }
  $("#activity-empty").hidden = result.totalItems > 0;
  $("#load-more").hidden = state.page + 1 >= result.totalPages;
}

function dayLabel(day, at) {
  const today = dayKey.format(new Date());
  const yesterday = dayKey.format(new Date(Date.now() - 86_400_000));
  return day === today ? "Today" : day === yesterday ? "Yesterday" : dayName.format(new Date(at));
}

function activityRow(tx) {
  const incoming = tx.amountPaise > 0;
  const avatar = el("span", { class: "avatar" + (incoming ? " is-in" : ""),
    text: tx.type === "TOP_UP" ? "+" : initials(tx.description) });
  const what = el("div", { class: "what" }, [
    el("strong", { text: tx.description }),
    el("span", { text: [time.format(new Date(tx.createdAt)), tx.note].filter(Boolean).join("  ·  ") }),
  ]);
  const amount = el("div", { class: "amount" }, [
    el("strong", { class: incoming ? "is-in" : "", text: (incoming ? "+" : "-") + Money.format(Math.abs(tx.amountPaise)) }),
    el("span", { text: "Balance " + Money.format(tx.balanceAfterPaise) }),
  ]);
  return el("li", {}, [avatar, what, amount]);
}

async function send(form) {
  const paise = Money.toPaise(form.amount.value);
  if (paise === null) throw new Api.ApiError(400, { detail: "Enter an amount like 250 or 99.50" });
  const tx = await Api.post("/api/transfers",
    { to: form.to.value.trim(), amountPaise: paise, note: form.note.value },
    { "Idempotency-Key": keyFor(form) });
  form.reset();
  toast(tx.description + ": " + Money.format(Math.abs(tx.amountPaise)));
  await refreshWallet();
}

async function topUp(form) {
  const paise = Money.toPaise(form.amount.value);
  if (paise === null) throw new Api.ApiError(400, { detail: "Enter an amount like 500 or 99.50" });
  await Api.post("/api/wallet/top-ups", { amountPaise: paise }, { "Idempotency-Key": keyFor(form) });
  form.reset();
  toast("Added " + Money.format(paise));
  await refreshWallet();
}

async function downloadStatement(form, format) {
  if (!form.month.value) throw new Api.ApiError(400, { detail: "Pick a month" });
  const response = await Api.download("/api/wallet/statement?month=" + form.month.value + "&format=" + format);
  const url = URL.createObjectURL(await response.blob());
  const link = el("a", { href: url, download: "vault-statement-" + form.month.value + "." + format });
  document.body.append(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

// ---------- public demo ----------

async function loadDemo() {
  try {
    const response = await fetch("/api/demo");
    if (response.ok) state.demo = await response.json();
  } catch { /* no demo info: the page works as a normal login */ }
  if (!state.demo.enabled) return;
  $$(".demo-only").forEach(node => { node.hidden = false; });
  const box = $("#demo-accounts");
  for (const account of state.demo.accounts) {
    const admin = account.role === "ADMIN";
    const button = el("button", { class: "demo-account", type: "button" }, [
      el("span", { class: "avatar" + (admin ? "" : " is-in"), text: admin ? "A" : initials(account.name) }),
      el("div", {}, [el("span", { text: account.name }), el("small", { text: admin ? "Admin view" : "Wallet" })]),
    ]);
    button.addEventListener("click", async () => {
      $$(".demo-account").forEach(b => { b.disabled = true; });
      try {
        showApp((await Api.login(account.login, state.demo.password)).user);
      } catch (error) {
        toast(error.message);
      } finally {
        $$(".demo-account").forEach(b => { b.disabled = false; });
      }
    });
    box.append(button);
  }
  $("#demo-box").hidden = false;
}

/** Demo people the signed-in user can pay with one tap. */
function demoFriends() {
  if (!state.demo.enabled || !state.user) return [];
  return state.demo.accounts.filter(a => a.role === "USER" && a.login !== state.user.email);
}

function renderQuickPay() {
  const box = $("#quick-pay");
  box.replaceChildren();
  for (const friend of demoFriends()) {
    const chip = el("button", { class: "chip", type: "button", text: "Pay " + friend.name.split(" ")[0] });
    chip.addEventListener("click", () => { $("#send-form").to.value = friend.login; $("#send-form").amount.focus(); });
    box.append(chip);
  }
  box.hidden = box.childElementCount === 0;
}

function tryResult(text, bad) {
  const out = $("#try-result");
  out.textContent = text;
  out.classList.toggle("is-bad", Boolean(bad));
  out.hidden = false;
}

// The same payment, sent twice at the same moment with one idempotency key.
async function tryDoublePayment(button) {
  const friend = demoFriends()[0];
  if (!friend) return;
  button.disabled = true;
  try {
    const before = (await Api.get("/api/wallet")).balancePaise;
    const key = crypto.randomUUID();
    const body = { to: friend.login, amountPaise: 100, note: "Idempotency test" };
    const [first, second] = await Promise.all([
      Api.post("/api/transfers", body, { "Idempotency-Key": key }),
      Api.post("/api/transfers", body, { "Idempotency-Key": key }),
    ]);
    const after = (await Api.get("/api/wallet")).balancePaise;
    const same = first.id === second.id;
    tryResult("2 requests sent, " + (same ? "1 payment made" : "2 payments made") + ": both got transaction "
      + first.id.slice(0, 8) + (same ? "" : " / " + second.id.slice(0, 8)) + ", and your balance moved by "
      + Money.format(before - after) + ", not " + Money.format(200) + ".", !same);
    await refreshWallet();
  } catch (error) {
    tryResult(error.message, true);
  } finally {
    button.disabled = false;
  }
}

// ---------- admin page ----------

async function refreshAdmin() {
  await Promise.all([loadUsers(), loadAudit()]);
}

async function loadUsers() {
  const result = await Api.get("/api/admin/users?size=50&search=" + encodeURIComponent(state.userSearch));
  const body = $("#users");
  body.replaceChildren();
  for (const user of result.items) {
    if (user.role === "ADMIN") continue;
    const frozen = user.walletStatus === "FROZEN";
    const action = el("button", { class: "btn btn-sm " + (frozen ? "btn-ghost" : "btn-danger"), type: "button",
      text: frozen ? "Unfreeze" : "Freeze" });
    action.addEventListener("click", () => setFrozen(user, !frozen));
    body.append(el("tr", {}, [
      el("td", { text: user.fullName }),
      el("td", { text: user.email }),
      el("td", { text: user.phone }),
      el("td", { class: "num", text: user.balancePaise == null ? "-" : Money.format(user.balancePaise) }),
      el("td", {}, el("span", { class: "status " + (frozen ? "is-frozen" : "is-active"), text: frozen ? "Frozen" : "Active" })),
      el("td", {}, action),
    ]));
  }
}

async function setFrozen(user, freeze) {
  const reason = window.prompt((freeze ? "Freeze " : "Unfreeze ") + user.fullName + "'s wallet. Reason (goes in the audit log):");
  if (!reason) return;
  try {
    await Api.post("/api/admin/users/" + user.id + (freeze ? "/freeze" : "/unfreeze"), { reason });
    toast(user.fullName + (freeze ? " is frozen" : " is active again"));
    await refreshAdmin();
  } catch (error) {
    toast(error.message);
  }
}

async function loadAudit() {
  const result = await Api.get("/api/admin/audit?size=30");
  const list = $("#audit");
  list.replaceChildren();
  for (const event of result.items) {
    const who = [event.actorUserId && "by #" + event.actorUserId, event.targetUserId && "user #" + event.targetUserId]
      .filter(Boolean).join(", ");
    list.append(el("li", {}, [
      el("span", { class: "muted", text: when.format(new Date(event.at)) }),
      el("code", { text: event.action }),
      el("span", { text: [who, event.details].filter(Boolean).join("  ·  ") }),
    ]));
  }
}

async function runLedgerCheck() {
  const check = await Api.get("/api/admin/ledger-check");
  const out = $("#ledger-result");
  out.replaceChildren(
    el("span", { class: check.healthy ? "ok" : "bad", text: check.healthy ? "Healthy. " : "Problem found. " }),
    document.createTextNode(check.walletsChecked + " wallets checked, ledger total " + Money.format(check.sumOfAllEntriesPaise)
      + (check.mismatches.length ? ", " + check.mismatches.length + " wallets disagree with their ledger lines" : ", every balance matches")));
}

// ---------- wiring ----------

document.addEventListener("DOMContentLoaded", async () => {
  $$("[data-auth-tab]").forEach(tab => tab.addEventListener("click", () => {
    $$("[data-auth-tab]").forEach(t => t.classList.toggle("is-active", t === tab));
    $("#login-form").hidden = tab.dataset.authTab !== "login";
    $("#signup-form").hidden = tab.dataset.authTab !== "signup";
  }));

  $("#login-form").addEventListener("submit", event => {
    event.preventDefault();
    const form = event.target;
    submitting(form, async () => showApp((await Api.login(form.login.value, form.password.value)).user));
  });

  $("#signup-form").addEventListener("submit", event => {
    event.preventDefault();
    const form = event.target;
    submitting(form, async () => showApp((await Api.signup({
      fullName: form.fullName.value, email: form.email.value, phone: form.phone.value, password: form.password.value,
    })).user));
  });

  $("#logout").addEventListener("click", async () => { await Api.logout(); showAuth(); });
  $$("[data-page]").forEach(b => b.addEventListener("click", () => openPage(b.dataset.page)));

  $("#send-form").addEventListener("submit", e => { e.preventDefault(); submitting(e.target, () => send(e.target)); });
  $("#topup-form").addEventListener("submit", e => { e.preventDefault(); submitting(e.target, () => topUp(e.target)); });
  $$("[data-amount]").forEach(chip => chip.addEventListener("click", () => { $("#topup-form").amount.value = chip.dataset.amount; }));

  $$("[data-direction]").forEach(tab => tab.addEventListener("click", () => {
    $$("[data-direction]").forEach(t => t.classList.toggle("is-active", t === tab));
    state.direction = tab.dataset.direction;
    loadActivity(true);
  }));
  $("#load-more").addEventListener("click", () => { state.page += 1; loadActivity(false); });

  const statementForm = $("#statement-form");
  statementForm.month.value = new Date().toISOString().slice(0, 7);
  statementForm.addEventListener("submit", e => {
    e.preventDefault();
    const format = e.submitter ? e.submitter.dataset.format : "csv";
    submitting(statementForm, () => downloadStatement(statementForm, format));
  });

  $("#user-search").addEventListener("submit", e => {
    e.preventDefault();
    state.userSearch = e.target.search.value.trim();
    loadUsers();
  });
  $("#ledger-check").addEventListener("click", runLedgerCheck);

  $("#try-double").addEventListener("click", e => tryDoublePayment(e.currentTarget));
  $("#try-limit").addEventListener("click", () => {
    const form = $("#send-form");
    const friend = demoFriends()[0];
    if (friend) form.to.value = friend.login;
    form.amount.value = "60000";
    form.note.value = "Testing the limit";
    form.scrollIntoView({ behavior: "smooth", block: "center" });
    tryResult("Filled in. Press Send and watch the server refuse it.");
  });

  await loadDemo();

  // Back after a reload? The refresh cookie gets a new access token without a login.
  try {
    showApp((await Api.resume()).user);
  } catch {
    showAuth();
  }
});
