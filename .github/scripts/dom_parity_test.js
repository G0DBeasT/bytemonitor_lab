/* Renders preview/index.html in jsdom and asserts the round-26 parity changes
   really appear in the DOM — not just that the source contains the right text.
   Run: node .github/scripts/dom_parity_test.js   (needs jsdom) */
const fs = require("fs");
const path = require("path");
const { JSDOM } = require("jsdom");

// Repo-relative so this runs both locally and in CI.
const REPO = path.resolve(__dirname, "..", "..");
const P = (f) => path.join(REPO, "preview", f);

let pass = 0;
const fails = [];
function ok(name, cond, extra) {
  if (cond) pass++;
  else fails.push(name + (extra ? " :: " + extra : ""));
}
function eq(name, actual, expected) {
  ok(name, JSON.stringify(actual) === JSON.stringify(expected),
     `got ${JSON.stringify(actual)} want ${JSON.stringify(expected)}`);
}

const html = fs.readFileSync(P("index.html"), "utf8");
const dom = new JSDOM(html, {
  runScripts: "outside-only",
  pretendToBeVisual: true,
  url: "https://preview.local/",
});
const { window } = dom;
const doc = window.document;

// The app reads these; jsdom lacks them.
window.matchMedia = window.matchMedia || function () {
  return { matches: false, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} };
};
window.requestAnimationFrame = (cb) => setTimeout(() => cb(Date.now()), 0);
window.cancelAnimationFrame = (id) => clearTimeout(id);
window.scrollTo = () => {};
window.open = () => null;

// One combined evaluation: each separate window.eval gets its own lexical
// scope, so `const CHART_RANGES` in data.js would be invisible to app.js.
// Concatenating mirrors how the browser shares one global scope across tags.
const bundle = ["icons.js", "data.js", "app.js"]
  .map((f) => fs.readFileSync(P(f), "utf8"))
  .join("\n;\n");
// app.js ends in an IIFE that boots immediately; expose the internals we assert
// against by appending an export line inside the same scope.
window.eval(bundle + "\n;window.__x = { state, render, statValueClass };");

const X = window.__x;
const S = X.state;
const render = X.render;

// Skip onboarding so the dashboard renders.
S.onboardingDone = true;
S.permissions.usage = true;
S.tab = "home";
render();

/* ---------------- Home summary row ---------------- */
const stats = doc.querySelectorAll(".stats-row .stat-item");
eq("home: four stat cells plus the gauge", stats.length, 4);
ok("home: gauge present", !!doc.querySelector(".stats-row .gauge"));
eq("home: cell order",
   [...stats].map((n) => n.getAttribute("data-stat")),
   ["download", "upload", "mobile", "wifi"]);
ok("home: every cell has icon then label then value",
   [...stats].every((n) => n.querySelector(".stat-ico") && n.querySelector(".stat-label") && n.querySelector(".stat-value")));

// The length step-down classes must be applied, and agree with the text length.
const vals = [...doc.querySelectorAll(".stats-row .stat-value")];
ok("home: stat values rendered", vals.length === 4 && vals.every((v) => v.textContent.trim().length > 0));
ok("home: length classes agree with text length", vals.every((v) => {
  const n = v.textContent.trim().length;
  if (n >= 10) return v.classList.contains("len-long");
  if (n >= 8) return v.classList.contains("len-mid");
  return !v.classList.contains("len-long") && !v.classList.contains("len-mid");
}), vals.map((v) => `${v.textContent}=${v.className}`).join(", "));

// Exercise the classifier directly across the boundaries.
const cls = X.statValueClass;
eq("classifier: 7 chars", cls("1.23 GB"), "stat-value");
eq("classifier: 8 chars", cls("12.34 GB"), "stat-value len-mid");
eq("classifier: 10 chars", cls("1023.99 MB"), "stat-value len-long");

/* ---------------- fitted chips, no arrow ---------------- */
function chipState(where) {
  const chips = [...doc.querySelectorAll(".filter-chip")];
  return {
    count: chips.length,
    allFitted: chips.every((c) => c.classList.contains("fitted")),
    // an arrow would be an svg with the chevron/drop-down path inside the button
    arrows: chips.filter((c) => /arrow-?drop|chevron-down/i.test(c.innerHTML)).length,
    ghosts: chips.every((c) => c.querySelectorAll(".chip-ghost").length > 0),
    where,
  };
}
let st = chipState("home");
eq("home: two chips", st.count, 2);
ok("home: chips are fitted", st.allFitted);
eq("home: no dropdown arrows in chips", st.arrows, 0);
ok("home: chips carry ghost labels for stable width", st.ghosts);

/* ---------------- App Usage card ---------------- */
S.tab = "usage";
render();
const card = doc.querySelector(".usage-summary");
ok("usage: Total Usage card exists", !!card);
ok("usage: label reads TOTAL USAGE",
   card && card.querySelector(".usage-summary-label").textContent.trim() === "TOTAL USAGE");
ok("usage: total + unit are separate spans",
   card && !!card.querySelector(".usage-total .big") && !!card.querySelector(".usage-total .unit"));
ok("usage: chips live INSIDE the card", card && card.querySelectorAll(".filter-chip").length === 2);
ok("usage: no filter toggle button", !doc.querySelector('[data-action="toggle-usage-filters"]'));
st = chipState("usage");
ok("usage: chips fitted", st.allFitted);
eq("usage: no dropdown arrows", st.arrows, 0);
ok("usage: split bar + two sub items",
   card && !!card.querySelector(".split-bar") && card.querySelectorAll(".sub-item").length === 2);

// Opening a menu must mark the selection with a tonal block, not a check mark.
const usageChip = card.querySelector(".filter-chip");
usageChip.dispatchEvent(new window.MouseEvent("click", { bubbles: true }));
const menu = doc.querySelector(".range-menu");
ok("usage: chip opens a menu", !!menu);
if (menu) {
  const sel = menu.querySelector("button.selected");
  ok("usage: menu has a selected row", !!sel);
  ok("usage: selected row has no check icon", sel && !sel.querySelector("svg"));
}
// close it again
doc.body.dispatchEvent(new window.MouseEvent("click", { bubbles: true }));

/* ---------------- Settings: four groups incl. Refresh ---------------- */
S.tab = "settings";
render();
const groups = [...doc.querySelectorAll(".settings-group")];
eq("settings: four groups", groups.length, 4);
eq("settings: group order",
   groups.map((g) => g.querySelector(".section-label").textContent.trim()),
   ["Appearance", "Refresh", "Home Widget", "About"]);

const refreshGroup = groups[1];
const refreshRow = refreshGroup.querySelector(".settings-row");
ok("settings: Live refresh row present",
   refreshRow && refreshRow.querySelector(".row-title").textContent.trim() === "Live refresh");
ok("settings: default cadence is Every 3 seconds",
   refreshRow && refreshRow.querySelector(".row-sub").textContent.trim() === "Every 3 seconds");

// The row must open a dialog offering exactly the app's cadences.
refreshRow.dispatchEvent(new window.MouseEvent("click", { bubbles: true }));
const opts = [...doc.querySelectorAll(".dialog-option")].map((b) => b.querySelector("span").textContent.trim());
eq("settings: refresh dialog options", opts,
   ["Off (refresh on open)", "Every 2 seconds", "Every 3 seconds", "Every 5 seconds",
    "Every 10 seconds", "Every 15 seconds"]);

// Pick "Every 5 seconds" (index 3) and confirm state + row subtitle update.
const five = [...doc.querySelectorAll(".dialog-option")][3];
five.dispatchEvent(new window.MouseEvent("click", { bubbles: true }));
eq("settings: picking a cadence updates state", S.settings.liveRefreshSeconds, 5);
const subAfter = doc.querySelectorAll(".settings-group")[1]
  .querySelector(".settings-row .row-sub").textContent.trim();
eq("settings: row subtitle reflects the pick", subAfter, "Every 5 seconds");

// "Off" must be selectable too.
doc.querySelectorAll(".settings-group")[1].querySelector(".settings-row")
  .dispatchEvent(new window.MouseEvent("click", { bubbles: true }));
doc.querySelectorAll(".dialog-option")[0]
  .dispatchEvent(new window.MouseEvent("click", { bubbles: true }));
eq("settings: Off sets cadence to 0", S.settings.liveRefreshSeconds, 0);
eq("settings: Off subtitle",
   doc.querySelectorAll(".settings-group")[1].querySelector(".settings-row .row-sub").textContent.trim(),
   "Off (refresh on open)");

/* ---------------- Settings cleanup must still hold ---------------- */
const settingsText = doc.querySelector(".screen").textContent;
for (const gone of ["Language", "Privacy Policy", "Terms & Conditions", "Open Source Licenses", "Private by design"]) {
  ok(`settings: no trace of ${gone}`, !settingsText.includes(gone));
}
const repo = doc.querySelector('a.settings-row[href="https://github.com/G0DBeasT/bytemonitor"]');
ok("settings: repo row is a real anchor", !!repo);
ok("settings: repo anchor opens safely",
   repo && repo.getAttribute("target") === "_blank" && /noopener/.test(repo.getAttribute("rel") || ""));
ok("settings: version shows the code", settingsText.includes("2.4.0 (42)"));

/* ---------------- report ---------------- */
console.log(`\n${pass} passed, ${fails.length} failed`);
if (fails.length) {
  for (const f of fails) console.log("  FAIL " + f);
  process.exit(1);
}
