const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

function load() {
  const source = fs.readFileSync(path.resolve(__dirname, "../../main/resources/static/app.js"), "utf8")
    .split('document.addEventListener("click", action);')[0];
  const context = { document: { querySelector: () => ({}) }, console, Date, setTimeout, clearTimeout };
  vm.runInNewContext(`${source}\nthis.ui = { state, parseEuroCents, money, rewardPanel, openRewardSpend, setModal: fn => { openModal = fn; }, setApi: fn => { api = fn; }, setNotify: fn => { notify = fn; }, setRoute: fn => { route = fn; } };`, context);
  return context.ui;
}

test("euro amounts are parsed exactly and bounded", () => {
  const { parseEuroCents } = load();
  for (const [value, cents] of [["0.01", 1], ["2,50", 250], ["20", 2000], ["21474836.47", 2147483647]]) {
    assert.equal(parseEuroCents(value), cents);
  }
  for (const value of ["", "0", "-1", "1.001", "2e2", "21474836.48", ".50"]) {
    assert.throws(() => parseEuroCents(value));
  }
});

test("reward panel escapes history and displays deficit and daily earnings independently", () => {
  const { rewardPanel } = load();
  const html = rewardPanel({ balanceCents: -200, earnedCentsToday: 300, dailyCapCents: 500, eligibleMinutesToday: 60, minutesToNextReward: 20 },
    [{ type: "SPEND", description: "<script>", amountCents: -500, createdAt: "2026-12-05T00:00:00Z" }]);
  assert.match(html, /−€2\.00/);
  assert.match(html, /€3\.00 \/ €5\.00/);
  assert.match(html, /&lt;script&gt;/);
  assert.doesNotMatch(html, /<script>/);
  assert.match(html, /data-action="reward-spend" disabled/);
});

test("ambiguous spend does not retry and warns before another attempt", async () => {
  const ui = load();
  ui.state.rewards = { balanceCents: 500 };
  let submit, calls = 0, notification;
  ui.setModal((title, subtitle, content, callback) => { submit = callback; });
  ui.setApi(async () => { calls++; throw Object.assign(new Error("offline"), { status: 0 }); });
  ui.setNotify(message => { notification = message; });
  ui.setRoute(() => {});
  ui.openRewardSpend();
  const afterClose = await submit({ get: key => key === "amount" ? "2.50" : "Book" });
  afterClose();
  assert.equal(calls, 1);
  assert.match(notification, /Check reward history/);
});

test("modal submit remains disabled while a spend is pending", async () => {
  const source = fs.readFileSync(path.resolve(__dirname, "../../main/resources/static/app.js"), "utf8")
    .split('document.addEventListener("click", action);')[0];
  let handler, finish;
  const button = { disabled: false, isConnected: true };
  const form = {
    querySelector: selector => selector === '[type="submit"]' ? button : null,
    addEventListener: (event, callback) => { handler = callback; }
  };
  const error = { hidden: true };
  const root = { innerHTML: "", replaceChildren() {} };
  const document = { body: { style: {} }, querySelector: selector => ({ "#view": {}, "#modal-root": root, "#modal-form": form, "#form-error": error })[selector] };
  const context = { document, FormData: class {}, setTimeout, clearTimeout, console };
  vm.runInNewContext(`${source}\nthis.showModal = openModal;`, context);
  context.showModal("Spend", "", "", () => new Promise(resolve => { finish = resolve; }));
  const submission = handler({ preventDefault() {} });
  assert.equal(button.disabled, true);
  finish();
  await submission;
  assert.equal(button.disabled, false);
});
