const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

function load() {
  const source = fs.readFileSync(path.resolve(__dirname, "../../main/resources/static/app.js"), "utf8")
    .split('document.addEventListener("click", action);')[0];
  const root = { innerHTML: "", hidden: false, replaceChildren() { this.innerHTML = ""; } };
  const nodes = { "#focus-root": root, "#view": {}, "#modal-root": {} };
  const context = { document: { querySelector: key => nodes[key] }, console, Date, setTimeout, clearTimeout };
  vm.runInNewContext(`${source}\nthis.ui = { state, renderFocus, durationLabel, focusDuration, refreshFocus, openReview, setApi: fn => { api = fn; }, setModal: fn => { openModal = fn; }, setRefresh: fn => { refreshAfterFocus = fn; }, setResult: fn => { showFocusResult = fn; }, setNotify: fn => { notify = fn; } };`, context);
  return { ...context.ui, root };
}

test("persistent focus and review surfaces escape names and show independent actions", () => {
  const { state, renderFocus, root } = load();
  state.focus = { id: "current", skillName: "<script>", goalSummary: { title: "Practice" }, startedAt: new Date().toISOString() };
  state.reviews = [{ id: "old", skillName: "Earlier", startedAt: new Date().toISOString(), rawElapsedSeconds: 36001 }];
  renderFocus();
  assert.match(root.innerHTML, /&lt;script&gt;/);
  assert.doesNotMatch(root.innerHTML, /<script>/);
  assert.match(root.innerHTML, /focus-finish/);
  assert.match(root.innerHTML, /focus-review/);
  assert.match(root.innerHTML, /10:00:01/);
  assert.equal(root.hidden, false);
  state.focus = null; state.reviews = [];
  renderFocus();
  assert.equal(root.hidden, true);
});

test("refresh normalizes current session before retrieving review list", async () => {
  const { state, refreshFocus, setApi, root } = load();
  state.me = { id: "user" };
  const calls = [];
  setApi(async endpoint => {
    calls.push(endpoint);
    return endpoint.endsWith("current") ? { status: "REVIEW_REQUIRED" } : [{ id: "old", skillName: "Work", startedAt: new Date().toISOString(), rawElapsedSeconds: 36001 }];
  });
  await refreshFocus();
  assert.deepEqual(calls, ["/focus-sessions/current", "/focus-sessions/review-required"]);
  assert.equal(state.focus, null);
  assert.match(root.innerHTML, /Work/);
});

test("duration formatting and correction validation handle limits", () => {
  const { durationLabel, focusDuration } = load();
  assert.equal(durationLabel(3661), "01:01:01");
  for (const value of ["0", "36000"]) assert.equal(focusDuration({ get: () => value }), Number(value));
  for (const value of ["", "-1", "1.5", "36001"]) assert.throws(() => focusDuration({ get: () => value }));
});

test("successful review closes before a failed refresh and still presents the saved result", async () => {
  const ui = load();
  let submit;
  let presented;
  const notices = [];
  ui.setModal((title, subtitle, content, onSubmit) => { submit = onSubmit; });
  ui.setApi(async () => ({ status: "COMPLETED", creditedMinutes: 1 }));
  ui.setRefresh(async () => { throw new Error("offline"); });
  ui.setResult(async result => { presented = result; });
  ui.setNotify(message => notices.push(message));
  ui.openReview({ id: "old", startedAt: new Date().toISOString(), rawElapsedSeconds: 36001 });
  const afterClose = await submit({ get: key => key === "confirmedSeconds" ? "60" : "" });
  assert.equal(typeof afterClose, "function");
  afterClose();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(presented.creditedMinutes, 1);
  assert.match(notices[0], /Session saved/);
});
