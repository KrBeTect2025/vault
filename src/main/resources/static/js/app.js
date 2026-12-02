// The Vault page. Every piece of text that came from a user (names, notes) is
// put on the page with textContent, never innerHTML, so it can't run as code.
"use strict";

const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
const IST = "Asia/Kolkata";
const dateFmt = new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "short", year: "numeric", timeZone: IST });
const timeFmt = new Intl.DateTimeFormat("en-IN", { timeStyle: "short", timeZone: IST });
const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

const state = { user: null, direction: "all", page: 0, userSearch: "", demo: { enabled: false, accounts: [] } };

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
  const target = $("[data-error]", form);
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
    showError(form, error instanceof Api.ApiError ? error : new Error("Couldn't reach Vault. Check your connection and press the button again; you won't be charged twice."));
  } finally {
    buttons.forEach(b => { b.disabled = false; });
  }
}

function keyFor(form) {
  if (!form.dataset.key) form.dataset.key = crypto.randomUUID();
  return form.dataset.key;
}

function initials(name) {
  return name.split(/\s+/).map(w => w[0] || "").join("").slice(0, 2).toUpperCase();
}

// ---------- the 100 payments on the welcome page ----------

// Which 25 of the 100 got through is fixed, so the picture is the same on every visit.
function racePattern() {
  let seed = 2500;
  const random = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647; };
  const order = [...Array(100).keys()].sort(() => random() - 0.5);
  return { order, paid: new Set(order.slice(0, 25)) };
}

let raceDrawn = false;
function drawRace() {
  if (raceDrawn) return;
  raceDrawn = true;
  const grid = $("#race-grid");
  const { order, paid } = racePattern();
  const cells = [...Array(100)].map(() => grid.appendChild(el("span", { class: "race-cell" })));
  const settle = i => cells[i].classList.add(paid.has(i) ? "is-paid" : "is-refused");
  if (reducedMotion.matches) { order.forEach(settle); return; }

  // One orchestrated moment: the payments land in a burst, the first 25 are paid, the rest refused.
  let landed = 0;
  let paidCount = 0;
  $("#race-paid").textContent = "0";
  $("#race-refused").textContent = "0";
  const step = () => {
    for (let n = 0; n < 4 && landed < 100; n++, landed++) {
      const i = order[landed];
      settle(i);
      if (paid.has(i)) paidCount++;
    }
    $("#race-paid").textContent = paidCount;
    $("#race-refused").textContent = landed - paidCount;
    if (landed < 100) setTimeout(step, 34);
  };
  setTimeout(step, 350);
}

// ---------- views ----------

function showAuth() {
  state.user = null;
  $("#app-view").hidden = true;
  $("#auth-view").hidden = false;
  window.scrollTo(0, 0);
  drawRace();
}

function showApp(user) {
  state.user = user;
  $("#auth-view").hidden = true;
  $("#app-view").hidden = false;
  window.scrollTo(0, 0); // a new view starts at its top, not where the login page was scrolled
  $("#who-name").textContent = user.fullName;
  $("#cheque-name").textContent = user.fullName;
  $("#cheque-contact").textContent = "Pay this wallet at " + user.email + " or " + user.phone;
  renderQuickPay();
  const isAdmin = user.role === "ADMIN";
  $("#admin-link").hidden = !isAdmin;
  $('[data-page="wallet"]').hidden = isAdmin; // admins have no wallet
  openPage(isAdmin ? "admin" : "wallet");
}

function openPage(name) {
  $$("[data-page]").forEach(b => {
    b.classList.toggle("is-active", b.dataset.page === name);
    if (b.dataset.page === name) b.setAttribute("aria-current", "page"); else b.removeAttribute("aria-current");
  });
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
  const status = $("#wallet-status");
  status.textContent = frozen ? "Frozen" : "Active";
  status.classList.toggle("is-frozen", frozen);
  $("#frozen-banner").hidden = !frozen;
  await loadActivity(true);
}

async function loadActivity(reset) {
  if (reset) state.page = 0;
  const query = "?direction=" + state.direction + "&page=" + state.page + "&size=12";
  const result = await Api.get("/api/wallet/transactions" + query);
  const list = $("#activity");
  if (reset) list.replaceChildren();
  for (const tx of result.items) list.append(passbookRow(tx));
  $("#activity-empty").hidden = result.totalItems > 0;
  $("#load-more").hidden = state.page + 1 >= result.totalPages;
}

// One passbook line: date, particulars, withdrawal or deposit, running balance.
function passbookRow(tx) {
  const at = new Date(tx.createdAt);
  const incoming = tx.amountPaise > 0;
  const amount = Money.format(Math.abs(tx.amountPaise));
  return el("tr", {}, [
    el("td", { class: "date" }, [document.createTextNode(dateFmt.format(at)), el("small", { text: timeFmt.format(at) })]),
    el("td", { class: "what" }, [el("b", { text: tx.description }), tx.note ? el("small", { text: tx.note }) : null]),
    el("td", { class: "num amt debit", text: incoming ? "" : amount }),
    el("td", { class: "num amt credit", text: incoming ? amount : "" }),
    el("td", { class: "num bal", text: Money.format(tx.balanceAfterPaise) }),
  ]);
}

// The rubber stamp on the cheque, pressed when money moves.
function stamp(word) {
  const mark = $("#stamp");
  mark.textContent = word;
  mark.hidden = false;
  mark.classList.remove("is-pressed");
  void mark.offsetWidth; // restart the animation
  mark.classList.add("is-pressed");
  clearTimeout(stamp.timer);
  stamp.timer = setTimeout(() => { mark.hidden = true; }, 2400);
}

async function send(form) {
  const paise = Money.toPaise(form.amount.value);
  if (paise === null) throw new Api.ApiError(400, { detail: "Enter an amount like 250 or 99.50" });
  const tx = await Api.post("/api/transfers",
    { to: form.to.value.trim(), amountPaise: paise, note: form.note.value },
    { "Idempotency-Key": keyFor(form) });
  form.reset();
  stamp("Paid");
  toast(tx.description + ", " + Money.format(Math.abs(tx.amountPaise)));
  await refreshWallet();
}

async function topUp(form) {
  const paise = Money.toPaise(form.amount.value);
  if (paise === null) throw new Api.ApiError(400, { detail: "Enter an amount like 500 or 99.50" });
  await Api.post("/api/wallet/top-ups", { amountPaise: paise }, { "Idempotency-Key": keyFor(form) });
  form.reset();
  stamp("Added");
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
      el("b", { text: account.name }),
      el("small", { text: admin ? "Sees everyone, runs the books" : "Wallet with some history" }),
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
    const chip = el("button", { class: "chip", type: "button", text: friend.name.split(" ")[0] });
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
    const body = { to: friend.login, amountPaise: 100, note: "Sent twice with one key" };
    const [first, second] = await Promise.all([
      Api.post("/api/transfers", body, { "Idempotency-Key": key }),
      Api.post("/api/transfers", body, { "Idempotency-Key": key }),
    ]);
    const after = (await Api.get("/api/wallet")).balancePaise;
    const same = first.id === second.id;
    tryResult(same
      ? "Both requests came back with payment " + first.id.slice(0, 8) + ". Your balance went down by "
        + Money.format(before - after) + ", not " + Money.format(200) + "."
      : "Two different payments were made: " + first.id.slice(0, 8) + " and " + second.id.slice(0, 8) + ".", !same);
    if (same) stamp("Paid once");
    await refreshWallet();
  } catch (error) {
    tryResult(error.message, true);
  } finally {
    button.disabled = false;
  }
}

// ---------- admin page ----------

const AUDIT_WORDS = {
  SIGNUP: "Signed up", LOGIN: "Logged in", LOGIN_FAILED: "Wrong password", REFRESH_TOKEN_REUSED: "Stolen token reused",
  TOP_UP: "Added money", TRANSFER: "Sent money", WALLET_FROZEN: "Wallet frozen", WALLET_UNFROZEN: "Wallet unfrozen",
};

async function refreshAdmin() {
  $("#user-search").search.placeholder = state.demo.enabled ? "Search by name" : "Search name, email or phone";
  await Promise.all([loadUsers(), loadAudit()]);
}

async function loadUsers() {
  const result = await Api.get("/api/admin/users?size=50&search=" + encodeURIComponent(state.userSearch));
  const body = $("#users");
  body.replaceChildren();
  for (const user of result.items) {
    if (user.role === "ADMIN") continue;
    const frozen = user.walletStatus === "FROZEN";
    const action = el("button", { class: "btn btn-sm " + (frozen ? "btn-quiet" : "btn-danger"), type: "button",
      text: frozen ? "Unfreeze" : "Freeze" });
    action.addEventListener("click", () => setFrozen(user, !frozen));
    body.append(el("tr", {}, [
      el("td", {}, el("b", { text: user.fullName })),
      el("td", { text: user.email }),
      el("td", { text: user.phone }),
      el("td", { class: "num", text: user.balancePaise == null ? "-" : Money.format(user.balancePaise) }),
      el("td", {}, el("span", { class: "wallet-state" + (frozen ? " is-frozen" : ""), text: frozen ? "Frozen" : "Active" })),
      el("td", { class: "num" }, action),
    ]));
  }
}

async function setFrozen(user, freeze) {
  const reason = window.prompt((freeze ? "Freeze " : "Unfreeze ") + user.fullName + "'s wallet. Reason (goes in the audit log):");
  if (!reason) return;
  try {
    await Api.post("/api/admin/users/" + user.id + (freeze ? "/freeze" : "/unfreeze"), { reason });
    toast(user.fullName + (freeze ? "'s wallet is frozen" : "'s wallet is active again"));
    await refreshAdmin();
  } catch (error) {
    toast(error.message);
  }
}

// "(373544bc-cdb9-4f64-a227-8f0ec3cd5a00)" reads as "(ref 373544bc)", the same short form the wallet shows.
function shortRefs(text) {
  return text && text.replace(/\(([0-9a-f]{8})-[0-9a-f-]{27}\)/g, "(ref $1)");
}

async function loadAudit() {
  const result = await Api.get("/api/admin/audit?size=30");
  const list = $("#audit");
  list.replaceChildren();
  for (const event of result.items) {
    const at = new Date(event.at);
    const who = [event.actorUserId && "by user " + event.actorUserId,
      event.targetUserId && event.targetUserId !== event.actorUserId && "for user " + event.targetUserId]
      .filter(Boolean).join(", ");
    const alert = event.action === "REFRESH_TOKEN_REUSED" || event.action === "WALLET_FROZEN";
    list.append(el("li", {}, [
      el("time", { datetime: event.at, text: dateFmt.format(at) + ", " + timeFmt.format(at) }),
      el("span", { class: "act" + (alert ? " is-alert" : ""), text: AUDIT_WORDS[event.action] || event.action }),
      el("span", { class: "detail", text: [shortRefs(event.details), who].filter(Boolean).join("; ") }),
    ]));
  }
}

async function runLedgerCheck(button) {
  button.disabled = true;
  try {
    const check = await Api.get("/api/admin/ledger-check");
    const out = $("#ledger-result");
    const off = check.mismatches.length;
    out.replaceChildren(
      el("span", { class: check.healthy ? "ok" : "bad", text: check.healthy ? "The books balance. " : "The books don't balance. " }),
      document.createTextNode("All ledger lines add up to " + Money.format(check.sumOfAllEntriesPaise) + ", and "
        + (off ? off + " of " + check.walletsChecked + " wallets disagree with their lines." : "all " + check.walletsChecked + " wallets match their lines.")));
  } finally {
    button.disabled = false;
  }
}

// ---------- wiring ----------

document.addEventListener("DOMContentLoaded", async () => {
  $$("[data-auth-tab]").forEach(tab => tab.addEventListener("click", () => {
    $$("[data-auth-tab]").forEach(t => {
      t.classList.toggle("is-active", t === tab);
      t.setAttribute("aria-selected", String(t === tab));
    });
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
    const format = e.submitter ? e.submitter.dataset.format : "pdf";
    submitting(statementForm, () => downloadStatement(statementForm, format));
  });

  $("#user-search").addEventListener("submit", e => {
    e.preventDefault();
    state.userSearch = e.target.search.value.trim();
    loadUsers();
  });
  $("#ledger-check").addEventListener("click", e => runLedgerCheck(e.currentTarget));

  $("#try-double").addEventListener("click", e => tryDoublePayment(e.currentTarget));
  $("#try-limit").addEventListener("click", () => {
    const form = $("#send-form");
    const friend = demoFriends()[0];
    if (friend) form.to.value = friend.login;
    form.amount.value = "60000";
    form.note.value = "Testing the limit";
    form.scrollIntoView({ behavior: reducedMotion.matches ? "auto" : "smooth", block: "center" });
    tryResult("Filled in. Press Send money and the server refuses it.");
  });

  await loadDemo();

  // Back after a reload? The refresh cookie gets a new access token without a login.
  try {
    showApp((await Api.resume()).user);
  } catch {
    showAuth();
  }
});
