/* ============================================================
   ByteMonitor — interactive UI preview (vanilla JS)
   Mirrors MainScreen / HomeScreen / AppUsageScreen / SettingsScreen /
   WidgetsScreen / OnboardingScreen.
   ============================================================ */

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

const TABS = [
  { id: "home", label: "Home", icon: "home", title: "ByteMonitor" },
  { id: "usage", label: "Usage", icon: "assessment", title: "App Usage" },
  { id: "settings", label: "Settings", icon: "settings", title: "Settings" },
];

/* The app is English-only and its About section links straight to the repo. */
const REPO_URL = "https://github.com/G0DBeasT/bytemonitor";
const REPO_LABEL = "github.com/G0DBeasT/bytemonitor";

/* Reuse the document's own fingerprinted icon URL instead of hardcoding a
   version here: images are the one asset class the preview server lets the
   browser cache, so a stale query string would pin an old icon forever. */
const iconLink = document.querySelector('link[rel="icon"]');
const ICON_URL = (iconLink && iconLink.getAttribute("href")) || "assets/icon.png";

const clone = (o) => JSON.parse(JSON.stringify(o));

const state = {
  tab: "home",
  route: null, // 'widgets' | 'system'
  themeMode: "dark",
  materialYou: true,
  amoled: false,
  accent: "#0056D2",
  onboardingDone: false,
  permissions: { usage: false, notifications: false, battery: false },
  chartMetric: "combined",
  chart: {
    range: "MONTH",
    offset: 0,
    selected: -1,
    customStart: null,
    customEnd: null,
    customScrollX: null, /* horizontal scroll of a long custom plot */
    menuOpen: false,
    networkMenu: false,
  },
  usage: {
    timeFilter: "day",
    networkFilter: "all",
    offset: 0,
    expanded: null,
    timeMenu: false,
    networkMenu: false,
  },
  // Permanent product defaults (not user-configurable): live monitoring is
  // always on, the tracking day rolls over at 12:00 AM, and the monthly cycle
  // always starts on the 1st.
  settings: {
    autoUpdate: true,
    // Mirrors Saved.kt `liveRefreshSeconds` (default 3, 0 = off).
    liveRefreshSeconds: 3,
  },
  dialogPick: null,
  dialogData: 0,
  scrollPos: {},
  lastKey: null,
  toastTimer: null,
  homeWidgets: [], // [{id, w, h}] placed on the simulated home screen
  // Foreground live-refresh demo (mirrors the app's LiveRefreshEffect). `extra`
  // is the traffic accumulated this session; the ticker grows it every few seconds.
  live: { extra: 0 },
};

/* ---------------- color helpers ---------------- */

function hexToRgb(hex) {
  const h = hex.replace("#", "");
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
}
function rgbToHex(r, g, b) {
  const f = (n) => Math.round(Math.max(0, Math.min(255, n))).toString(16).padStart(2, "0");
  return "#" + f(r) + f(g) + f(b);
}
function rgbToHsv(r, g, b) {
  r /= 255; g /= 255; b /= 255;
  const max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min;
  let h = 0;
  if (d !== 0) {
    if (max === r) h = ((g - b) / d) % 6;
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  return [h, max === 0 ? 0 : d / max, max];
}
function hsvToRgb(h, s, v) {
  const c = v * s;
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = v - c;
  let r = 0, g = 0, b = 0;
  if (h < 60) [r, g, b] = [c, x, 0];
  else if (h < 120) [r, g, b] = [x, c, 0];
  else if (h < 180) [r, g, b] = [0, c, x];
  else if (h < 240) [r, g, b] = [0, x, c];
  else if (h < 300) [r, g, b] = [x, 0, c];
  else [r, g, b] = [c, 0, x];
  return [(r + m) * 255, (g + m) * 255, (b + m) * 255];
}
function hsvHex(h, s, v) {
  const [r, g, b] = hsvToRgb(((h % 360) + 360) % 360, Math.min(1, Math.max(0, s)), Math.min(1, Math.max(0, v)));
  return rgbToHex(r, g, b);
}

/* ---------------- theming ---------------- */

const THEME_MEDIA = typeof window.matchMedia === "function"
  ? window.matchMedia("(prefers-color-scheme: dark)")
  : { matches: false, addEventListener: () => {} };

function resolvedTheme() {
  if (state.themeMode === "light") return "light";
  if (state.themeMode === "dark") return "dark";
  return THEME_MEDIA.matches ? "dark" : "light";
}

function applyTheme() {
  const theme = resolvedTheme();
  const root = document.documentElement;
  root.dataset.theme = theme;
  root.dataset.amoled = state.amoled && theme === "dark" ? "true" : "false";

  const overrides = ["--primary", "--on-primary", "--primary-container", "--on-primary-container",
    "--secondary", "--on-secondary", "--secondary-container", "--on-secondary-container",
    "--tertiary", "--on-tertiary", "--tertiary-container", "--on-tertiary-container"];

  if (state.materialYou) {
    overrides.forEach((v) => root.style.removeProperty(v));
  } else {
    const [r, g, b] = hexToRgb(state.accent);
    const [hue, sat] = rgbToHsv(r, g, b);
    const isDark = theme === "dark";
    const s = sat || 0.7;
    const accent = state.accent;
    if (isDark) {
      root.style.setProperty("--primary", accent);
      root.style.setProperty("--on-primary", "#000000");
      root.style.setProperty("--primary-container", hsvHex(hue, s * 0.8, 0.3));
      root.style.setProperty("--on-primary-container", "#ffffff");
      root.style.setProperty("--secondary", hsvHex(hue, s * 0.4, 0.8));
      root.style.setProperty("--on-secondary", "#000000");
      root.style.setProperty("--secondary-container", hsvHex(hue, s * 0.3, 0.2));
      root.style.setProperty("--on-secondary-container", "#ffffff");
      root.style.setProperty("--tertiary", hsvHex(hue + 340, s * 0.6, 0.8));
      root.style.setProperty("--on-tertiary", "#000000");
      root.style.setProperty("--tertiary-container", hsvHex(hue + 340, s * 0.4, 0.2));
      root.style.setProperty("--on-tertiary-container", "#ffffff");
    } else {
      root.style.setProperty("--primary", accent);
      root.style.setProperty("--on-primary", "#ffffff");
      root.style.setProperty("--primary-container", hsvHex(hue, s * 0.2, 0.95));
      root.style.setProperty("--on-primary-container", hsvHex(hue, s, 0.3));
      root.style.setProperty("--secondary", hsvHex(hue, s * 0.4, 0.4));
      root.style.setProperty("--on-secondary", "#ffffff");
      root.style.setProperty("--secondary-container", hsvHex(hue, s * 0.1, 0.97));
      root.style.setProperty("--on-secondary-container", hsvHex(hue, s * 0.6, 0.2));
      root.style.setProperty("--tertiary", hsvHex(hue + 340, s * 0.6, 0.5));
      root.style.setProperty("--on-tertiary", "#ffffff");
      root.style.setProperty("--tertiary-container", hsvHex(hue + 340, s * 0.15, 0.95));
      root.style.setProperty("--on-tertiary-container", hsvHex(hue + 340, s, 0.3));
    }
  }

  const chromeLabel = $("#chromeThemeLabel");
  const chromeIco = $("#chromeThemeIco");
  if (chromeLabel) chromeLabel.textContent = theme === "dark" ? "Light" : "Dark";
  if (chromeIco) chromeIco.innerHTML = ico(theme === "dark" ? "sun" : "moon");
}

/* ---------------- small builders ---------------- */

function iconBtn(icon, action, opts = {}) {
  return `<button class="icon-btn ${opts.cls || ""}" data-action="${action}" ${opts.attrs || ""} title="${opts.title || ""}">${ico(icon)}</button>`;
}

function subItem(label, value, icon, color) {
  return `<div class="sub-item">
    <div class="sub-ico" style="color:${color}">${ico(icon)}</div>
    <div>
      <div class="sub-label">${label}</div>
      <div class="sub-value">${value}</div>
    </div>
  </div>`;
}

function summaryCard({ title, icon, total, items, dataAttr }) {
  return `<section class="card summary-card pressable" ${dataAttr || ""}>
    <div class="summary-head">
      <div class="summary-head-left">
        <div class="avatar-ico">${ico(icon)}</div>
        <div class="summary-title">${title}</div>
      </div>
      <div class="summary-total">${total}</div>
    </div>
    <div class="summary-divider"></div>
    <div class="summary-grid">${items.join("")}</div>
  </section>`;
}

function switchEl(on, action, cls = "") {
  return `<button class="switch ${on ? "on" : ""} ${cls}" data-action="${action}" role="switch" aria-checked="${on}" aria-label="toggle"></button>`;
}

/* ---------------- top bar + nav ---------------- */

function renderTopbar() {
  const tab = TABS.find((t) => t.id === state.tab);
  // No top-bar filter toggle: the period + network chips live permanently on
  // the Total Usage card, exactly like the Home graph card.
  const actions = "";
  $("#topbar").innerHTML = `<div class="topbar-title">${tab.title}</div><div class="topbar-actions">${actions}</div>`;
}

function renderBottomNav() {
  $("#bottomnav").innerHTML = TABS.map(
    (t) => `<button class="nav-item ${state.tab === t.id ? "active" : ""}" data-action="nav" data-tab="${t.id}" aria-label="${t.label}">
      <span class="nav-pill">${ico(t.icon)}</span>
      <span class="nav-label">${t.label}</span>
    </button>`
  ).join("");
}

/* ---------------- home ---------------- */

function chartRangeLabel() {
  const found = CHART_RANGES.find((r) => r.id === state.chart.range);
  return found ? found.label : "Week";
}

function networkFilterLabel() {
  const found = NETWORK_FILTERS.find((f) => f.id === state.chartMetric);
  return found ? found.label : "Both";
}

/* Chip label sized to the widest menu option: every option is stacked in the
   same grid cell (invisible ghosts), so the button fits the longest word
   exactly and never resizes when the selection changes. No trailing arrow. */
function fittedChipLabel(options, current) {
  return `<span class="chip-fit">${options
    .map((o) => `<span class="chip-ghost" aria-hidden="true">${o.label}</span>`)
    .join("")}<span class="chip-value">${current}</span></span>`;
}

/* Menu options: no check mark — the chosen row gets a Material 3 tonal block. */
function chartMenuOption(item, isSelected, action, dataAttr) {
  return `<button role="menuitemradio" aria-checked="${isSelected}" class="${isSelected ? "selected" : ""}" data-action="${action}" ${dataAttr}="${item.id}">
    <span>${item.label}</span>
  </button>`;
}

function chartRangeSelector() {
  const menu = state.chart.menuOpen
    ? `<div class="dropdown range-menu" role="menu">${CHART_RANGES.map(
        (r) => chartMenuOption(r, state.chart.range === r.id, "set-chart-range", "data-range")
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip fitted ${state.chart.menuOpen ? "open" : ""}" data-action="toggle-chart-menu" aria-haspopup="menu" aria-expanded="${state.chart.menuOpen}" aria-label="Change chart period">
      ${fittedChipLabel(CHART_RANGES, chartRangeLabel())}
    </button>
    ${menu}
  </div>`;
}

function networkFilterSelector() {
  const menu = state.chart.networkMenu
    ? `<div class="dropdown range-menu right" role="menu">${NETWORK_FILTERS.map(
        (f) => chartMenuOption(f, state.chartMetric === f.id, "set-chart-metric", "data-metric")
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip fitted ${state.chart.networkMenu ? "open" : ""}" data-action="toggle-chart-network" aria-haspopup="menu" aria-expanded="${state.chart.networkMenu}" aria-label="Change network filter">
      ${fittedChipLabel(NETWORK_FILTERS, networkFilterLabel())}
    </button>
    ${menu}
  </div>`;
}

function metricColor() {
  return state.chartMetric === "wifi" ? "var(--secondary)" : state.chartMetric === "mobile" ? "var(--tertiary)" : "var(--primary)";
}

/* Thin pill bars, dotted baseline — GlassWire-like. Fixed periods draw their
   full calendar frame; Custom sizes bars/gaps so 4 months fit one screen and
   scrolls freely beyond that. */
function buildChart() {
  const series = chartSeries(state.chart.range, state.chart.customStart, state.chart.customEnd, state.chart.offset);
  const ceiling = chartCeiling(state.chart.range, series.values);
  const metric = state.chartMetric;
  const color = metricColor();

  const raws = series.values.map((v) =>
    metric === "combined" ? v.mobile + v.wifi : metric === "wifi" ? v.wifi : v.mobile
  );
  const isEmpty = raws.every((v) => v < 1);
  const count = series.labels.length;
  const isCustom = series.range === "CUSTOM";
  const scrollable = series.scrollable;
  const colPct = 100 / count;
  const barSize = isCustom ? "custom" : count <= 7 ? "wide" : count <= 12 ? "mid" : count <= 16 ? "slim" : "thin";
  const selected = state.chart.selected;

  const bars = series.labels.map((label, i) => {
    const raw = raws[i] || 0;
    const ratio = ceiling > 0 ? Math.min(1, raw / ceiling) : 0;
    // A visible stub for tiny buckets, like the reference screenshot.
    const visual = raw > 0 ? Math.max(0.045, Math.pow(ratio, 0.7)) : 0;
    const isSelected = i === selected;
    const isCurrent = i === series.highlightIndex;
    const dim = selected >= 0 && !isSelected;
    return `<div class="chart-col ${isSelected ? "selected" : ""} ${isCurrent ? "current" : ""} ${dim ? "dim" : ""}"
        data-action="select-bar" data-index="${i}" title="${series.labels[i]} · ${formatBytes(raw)}">
      <div class="bar-area">
        <div class="bar" style="height:${Math.round(visual * 100)}%;--bar-color:${isSelected ? "var(--secondary)" : color}"></div>
      </div>
    </div>`;
  }).join("");

  const axis = series.axis.map(
    (label, i) => `<div class="axis-slot">${label ? `<span>${label}</span>` : ""}</div>`
  ).join("");

  const colVar = isCustom ? ` style="--col-w:${colPct}%"` : "";
  const plotBody = `
      ${isEmpty ? `<div class="chart-empty">${ico("chart")}<span>No data usage recorded</span></div>` : ""}
      <div class="chart-bars ${barSize}"${colVar}>${bars}</div>
      <div class="chart-baseline"></div>
      <div class="chart-axis ${isCustom ? "custom" : ""}"${colVar}>${axis}</div>`;

  // > 4 months: keep the 4-month bar density and let the plot scroll freely.
  const plot = scrollable
    ? `<div class="chart-hscroll"><div class="chart-plot" style="width:${(count / CUSTOM_FIT_DAYS) * 100}%">${plotBody}
    </div></div>`
    : `<div class="chart-plot">${plotBody}
    </div>`;

  const arrows = isCustom
    ? "" /* custom scrolls instead of stepping through periods */
    : `<button class="period-arrow" data-action="chart-prev" ${series.canBack ? "" : "disabled"} aria-label="Previous period">${ico("chevronLeft")}</button>`;
  const arrowNext = isCustom
    ? ""
    : `<button class="period-arrow" data-action="chart-next" ${series.canForward ? "" : "disabled"} aria-label="Next period">${ico("chevronRight")}</button>`;

  return `<section class="card chart-card">
    <div class="home-filters">
      ${chartRangeSelector()}
      ${networkFilterSelector()}
    </div>
    <div class="period-nav">
      ${arrows}
      <div class="period-title">
        <span class="period-name">${series.title}</span>
        <span class="period-sub">${series.subtitle}</span>
      </div>
      ${arrowNext}
    </div>
    <div class="chart-swipe ${isCustom ? "free-x" : ""}">
      <div class="chart-max">${formatBytes(ceiling)}</div>
      ${plot}
    </div>
  </section>`;
}

/* Compact semicircular gauge: light arc = download, dark arc = upload.
   Geometry mirrors UsageSemiGauge: a 68x38 box, circle centre (34, 34), radius
   31, stroke 6 -> inner radius 28 spanning y = 6..34. The value is centred in
   that inner half-disc with the unit on the line below (no "Total" caption). */
const GAUGE_RADIUS = 31;
const GAUGE_ARC_LENGTH = Math.PI * GAUGE_RADIUS;
const GAUGE_PATH = `M3 34 A${GAUGE_RADIUS} ${GAUGE_RADIUS} 0 0 1 65 34`;

/* Keep long values inside the arc: shrink the number until it fits the width
   reserved by .gauge-value. Skipped when the node is not laid out (jsdom). */
/* Shrink the value until it fits the arc. `.gauge-center` is exactly the inner
   half-disc of the semicircle, so its height IS the inner radius and its bottom
   edge is the circle's centre line. The number + gap + unit block hangs off that
   bottom edge (minus the CSS bottom pad); the widest the number may be is the
   circle's chord at the top of its line box. Mirrors the chord fit in Android's
   UsageSemiGauge, so neither line can ever cross the arc. */
let gaugeMeasureCtx = null;
function measureGaugeText(text, font, letterSpacing) {
  try {
    if (!gaugeMeasureCtx) gaugeMeasureCtx = document.createElement("canvas").getContext("2d");
    if (!gaugeMeasureCtx) return null;
    gaugeMeasureCtx.font = font;
    if ("letterSpacing" in gaugeMeasureCtx) gaugeMeasureCtx.letterSpacing = letterSpacing || "0px";
    return gaugeMeasureCtx.measureText(text).width;
  } catch (e) { return null; }
}

function fitGaugeValue(el) {
  if (!el) return;
  el.style.fontSize = "";
  const box = el.parentElement; // .gauge-center == inner half-disc
  if (!box) return;
  const innerRadius = box.clientHeight;
  if (!innerRadius || !el.clientWidth) return; // not laid out yet (or jsdom)
  const cs = window.getComputedStyle(el);
  const boxCs = window.getComputedStyle(box);
  const unit = box.querySelector(".gauge-unit");
  const unitH = unit ? (unit.getBoundingClientRect().height || parseFloat(window.getComputedStyle(unit).fontSize) || 0) : 0;
  const gap = parseFloat(boxCs.rowGap || boxCs.gap) || 0;
  // The block is bottom-anchored: the circle's centre line is the overlay's
  // bottom edge, minus the small bottom pad that keeps the unit off the line.
  const padBottom = parseFloat(boxCs.paddingBottom) || 0;
  const cap = parseFloat(cs.maxWidth) || innerRadius * 2;
  const spacing = cs.letterSpacing;
  const family = cs.fontFamily;
  const weight = cs.fontWeight;
  let size = parseFloat(cs.fontSize) || 12;
  const floor = Math.max(6, size - 5);
  for (let i = 0; i < 12; i++) {
    const blockHeight = size + gap + unitH;
    const dy = padBottom + blockHeight;
    const chord = dy < innerRadius ? 2 * Math.sqrt(innerRadius * innerRadius - dy * dy) - 1.5 : 0;
    const allowed = Math.max(6, Math.min(cap, chord));
    const measured = measureGaugeText(el.textContent || "", `${weight} ${size}px ${family}`, spacing);
    const width = measured == null ? el.scrollWidth : measured;
    if (width <= allowed + 0.25 || size <= floor) break;
    size -= 0.5;
    el.style.fontSize = size + "px";
  }
}

function usageGauge(totals) {
  const total = totals.total || 1;
  const downLen = (totals.down / total) * GAUGE_ARC_LENGTH;
  const upLen = (totals.up / total) * GAUGE_ARC_LENGTH;
  const parts = formatBytesParts(totals.total);

  return `<div class="gauge" aria-label="${formatBytes(totals.total)}">
    <svg class="gauge-svg" viewBox="0 0 68 38" aria-hidden="true">
      <path class="gauge-track" d="${GAUGE_PATH}" />
      <path class="gauge-arc gauge-down" d="${GAUGE_PATH}"
        stroke-dasharray="${downLen.toFixed(2)} ${GAUGE_ARC_LENGTH.toFixed(2)}" />
      <path class="gauge-arc gauge-up" d="${GAUGE_PATH}"
        stroke-dasharray="${upLen.toFixed(2)} ${GAUGE_ARC_LENGTH.toFixed(2)}"
        stroke-dashoffset="${(-downLen).toFixed(2)}" />
    </svg>
    <div class="gauge-center">
      <span class="gauge-value">${parts.value}</span>
      <span class="gauge-unit">${parts.unit}</span>
    </div>
  </div>`;
}

/* Long values step down before they ellipsize, exactly like HomeStatCell:
   >= 10 chars -> long, >= 8 -> mid. Keeps the five cells on one line. */
function statValueClass(text) {
  if (text.length >= 10) return "stat-value len-long";
  if (text.length >= 8) return "stat-value len-mid";
  return "stat-value";
}

function statCell(name, label, iconName, value, extraClass = "", attrs = "") {
  return `<div class="stat-item" data-stat="${name}"${attrs}>
      <span class="stat-ico${extraClass}">${ico(iconName)}</span>
      <div>
        <span class="stat-label">${label}</span>
        <span class="${statValueClass(value)}">${value}</span>
      </div>
    </div>`;
}

function homeStatsRow(totals) {
  // Five cells, one line, exact order: Download · Upload · gauge · Mobile · Wi-Fi.
  return `<div class="stats-row">
    ${statCell("download", "Download", "download", formatBytes(totals.down), " down", ' data-action="open-upload-usage"')}
    ${statCell("upload", "Upload", "upload", formatBytes(totals.up), " up")}
    ${usageGauge(totals)}
    ${statCell("mobile", "Mobile", "mobile", formatBytes(totals.mobile))}
    ${statCell("wifi", "Wi-Fi", "wifi", formatBytes(totals.wifi))}
  </div>`;
}

/* App breakdown that follows the chart: whole period, or the selected bar. */
function homeApps(series, totals) {
  const selected = state.chart.selected;
  const seedKey = selected >= 0
    ? `${isoDay(series.dates[selected])}#${state.chart.range}#${selected}`
    : `${state.chart.range}:${series.offset}:${series.title}`;
  const apps = appsForWindow(seedKey, totals);
  const scopeTitle = selected >= 0 ? fmtSelectLabel(series.dates[selected]) : series.title;
  const max = apps.length ? apps[0].total : 1;

  const rows = apps.map((app) => {
    const width = Math.max(3, (app.total / max) * 100);
    const mobileShare = app.total > 0 ? (app.mobile / app.total) * 100 : 0;
    return `<div class="home-app-row" data-action="open-app-usage">
      <span class="app-badge" style="background:${app.color}1f;color:${app.color}">${app.initial}</span>
      <div class="home-app-main">
        <div class="home-app-text">
          <span class="home-app-name">${app.name}</span>
          <span class="home-app-value">${formatBytes(app.total)}</span>
        </div>
        <div class="home-app-track" style="width:${width.toFixed(1)}%">
          <i style="flex:${Math.max(0.5, 100 - mobileShare)};background:var(--secondary)"></i>
          <i style="flex:${Math.max(0.5, mobileShare)};background:var(--primary)"></i>
        </div>
      </div>
    </div>`;
  }).join("");

  return `<section class="card home-apps-card">
    <div class="home-apps-head">
      <span class="home-apps-title">Apps</span>
      <span class="home-apps-scope">${scopeTitle}</span>
    </div>
    ${rows}
  </section>`;
}

function fmtSelectLabel(date) {
  if (state.chart.range === "TODAY") return fmtHour(date.getHours());
  if (state.chart.range === "WEEK") return date.toLocaleDateString("en-US", { weekday: "short", day: "numeric", month: "short" });
  if (state.chart.range === "YEAR") return fmtMonthName(date) + " " + date.getFullYear();
  return fmtFull(date);
}

function renderHome() {
  const p = state.permissions;
  let warnings = "";
  if (!state.onboardingDone && !p.usage) {
    warnings = `<div class="warn-banner" data-action="grant-perm" data-perm="usage">${ico("warning")}<span>Usage stats permission disabled. Tap to grant.</span></div>`;
  }

  const series = chartSeries(state.chart.range, state.chart.customStart, state.chart.customEnd, state.chart.offset);
  const selected = state.chart.selected;
  const totals = chartTotals(series, selected, state.chartMetric);

  return `<div class="stack home-stack">
    ${warnings}
    ${buildChart()}
    ${homeStatsRow(totals)}
    ${homeApps(series, totals)}
  </div>`;
}

function shiftChartPeriod(delta) {
  const maxBack = CHART_MAX_BACK[state.chart.range] ?? 0;
  const next = Math.min(0, Math.max(-maxBack, state.chart.offset + delta));
  if (next === state.chart.offset) return;
  state.chart.offset = next;
  state.chart.selected = -1;
  render();
}

/* ---------------- usage ---------------- */

const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

function usageDate(offset) {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return d;
}

function usageDateLabel() {
  const o = state.usage.offset;
  if (o === 0) return "Today";
  if (o === -1) return "Yesterday";
  const d = usageDate(o);
  if (state.usage.timeFilter === "month") {
    return `${MONTHS[d.getMonth()]} ${d.getFullYear()}`;
  }
  return d.toLocaleDateString("en-US", { weekday: "short", month: "short", day: "numeric" });
}

function currentNetworkFilter() {
  return state.usage.networkFilter;
}

function appValue(app) {
  const f = currentNetworkFilter();
  if (f === "mobile") return app.mobile;
  if (f === "wifi") return app.wifi;
  return app.total;
}

function usageTotals(apps) {
  let down = 0, up = 0;
  apps.forEach((a) => { down += a.down; up += a.up; });
  const f = currentNetworkFilter();
  let total = 0;
  apps.forEach((a) => { total += appValue(a); });
  if (f !== "all") {
    down = apps.reduce((s, a) => s + (f === "mobile" ? a.mobile * 0.84 : a.wifi * 0.84), 0);
    up = apps.reduce((s, a) => s + (f === "mobile" ? a.mobile * 0.16 : a.wifi * 0.16), 0);
  }
  return { total, down, up };
}

function appRow(app, index, max) {
  const value = appValue(app);
  const progress = max > 0 ? Math.max(0.02, Math.min(1, value / max)) : 0;
  const expanded = state.usage.expanded === index;
  return `<div class="card r16 app-row ${expanded ? "expanded" : ""}" data-action="${app.isSystemGroup ? "open-system" : "toggle-app"}" data-index="${index}">
    <div class="app-row-main">
      <div class="app-icon" style="background:${app.color}">${app.initial}</div>
      <div class="app-row-body">
        <div class="app-row-name">${app.name}</div>
        <div class="app-row-track"><i style="width:${progress * 100}%"></i></div>
      </div>
      <div class="app-row-value">${formatBytes(value)}</div>
    </div>
    <div class="app-detail">
      <div class="app-detail-inner">
        <div class="app-detail-col">
          ${subItem("Download", formatBytes(app.down), "download", "var(--primary)")}
          ${subItem("Wi-Fi", formatBytes(app.wifi), "wifi", "var(--secondary)")}
        </div>
        <div class="app-detail-divider"></div>
        <div class="app-detail-col">
          ${subItem("Upload", formatBytes(app.up), "upload", "var(--tertiary)")}
          ${subItem("Mobile", formatBytes(app.mobile), "mobile", "var(--tertiary)")}
        </div>
      </div>
    </div>
  </div>`;
}

/* App Usage chips: identical markup/classes to the Home graph chips, so the
   two blocks share one set of sizes, colours and menu behaviour. */
function usageTimeSelector() {
  const u = state.usage;
  const current = USAGE_TIME_FILTERS.find((f) => f.id === u.timeFilter) || USAGE_TIME_FILTERS[0];
  const menu = u.timeMenu
    ? `<div class="dropdown range-menu" role="menu">${USAGE_TIME_FILTERS.map(
        (f) => chartMenuOption(f, u.timeFilter === f.id, "set-time-filter", "data-value")
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip fitted ${u.timeMenu ? "open" : ""}" data-action="toggle-time-menu" aria-haspopup="menu" aria-expanded="${u.timeMenu}" aria-label="Change usage period">
      ${fittedChipLabel(USAGE_TIME_FILTERS, current.label)}
    </button>
    ${menu}
  </div>`;
}

function usageNetworkSelector() {
  const u = state.usage;
  const current = USAGE_NETWORK_FILTERS.find((f) => f.id === u.networkFilter) || USAGE_NETWORK_FILTERS[0];
  const menu = u.networkMenu
    ? `<div class="dropdown range-menu right" role="menu">${USAGE_NETWORK_FILTERS.map(
        (f) => chartMenuOption(f, u.networkFilter === f.id, "set-network-filter", "data-value")
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip fitted ${u.networkMenu ? "open" : ""}" data-action="toggle-network-menu" aria-haspopup="menu" aria-expanded="${u.networkMenu}" aria-label="Change usage network filter">
      ${fittedChipLabel(USAGE_NETWORK_FILTERS, current.label)}
    </button>
    ${menu}
  </div>`;
}

function renderUsage() {
  const u = state.usage;
  const apps = APPS;
  const totals = usageTotals(apps);
  const max = Math.max(...apps.map(appValue), 1);
  const downRatio = totals.total > 0 ? Math.max(0.02, totals.down / totals.total) : 0.5;
  const parts = formatBytesParts(totals.total);

  return `<div class="stack">
    <section class="card usage-summary">
      <div class="usage-summary-head">
        <div class="home-filters">
          ${usageTimeSelector()}
          ${usageNetworkSelector()}
        </div>
        <div class="date-nav">
          ${iconBtn("chevronLeft", "date-prev", { title: "Previous Date" })}
          <div class="date-label" data-action="open-date-picker">${usageDateLabel()}</div>
          ${iconBtn("chevronRight", "date-next", { title: "Next Date", attrs: u.offset >= 0 ? "disabled" : "" })}
        </div>
      </div>
      <div class="usage-summary-body">
        <div class="usage-summary-label">TOTAL USAGE</div>
        <div class="usage-total"><span class="big">${parts.value}</span><span class="unit">${parts.unit}</span></div>
        <div class="split-bar">
          <div class="down" style="width:${downRatio * 100}%"></div>
          <div class="up" style="width:${(1 - downRatio) * 100}%"></div>
        </div>
        <div class="summary-sub-row">
          ${subItem("Download", formatBytes(totals.down), "download", "var(--primary)")}
          <div class="divider"></div>
          ${subItem("Upload", formatBytes(totals.up), "upload", "var(--tertiary)")}
        </div>
      </div>
    </section>
    ${apps.map((a, i) => appRow(a, i, max)).join("")}
  </div>`;
}

/* ---------------- settings ---------------- */

/* Same options and wording as the app's LiveRefreshDialog / strings.xml. */
const LIVE_REFRESH_OPTIONS = [0, 2, 3, 5, 10, 15];

function liveRefreshLabel(seconds) {
  return seconds <= 0 ? "Off (refresh on open)" : `Every ${seconds} seconds`;
}

function settingsRow({ icon, title, sub, action, sw, danger, href, attrs = "" }) {
  const tag = href ? "a" : "div";
  const link = href ? ` href="${href}" target="_blank" rel="noopener noreferrer"` : "";
  return `<${tag} class="settings-row"${link} ${action ? `data-action="${action}"` : ""} ${attrs}>
    <div class="row-ico" style="${danger ? "background:color-mix(in srgb, var(--error) 12%, transparent);color:var(--error)" : ""}">${ico(icon)}</div>
    <div class="row-text">
      <div class="row-title">${title}</div>
      ${sub ? `<div class="row-sub">${sub}</div>` : ""}
    </div>
    ${sw || (action || href ? `<span class="row-chev">${ico(href ? "external" : "chevronRight")}</span>` : "")}
  </${tag}>`;
}

function settingsGroup(label, rows, index) {
  return `<div class="settings-group">
    <div class="section-label">${label}</div>
    <div class="card settings-card">${rows.join("")}</div>
  </div>`;
}

function renderSettings() {
  const s = state.settings;
  const themeLabel = state.themeMode === "light" ? "Light" : state.themeMode === "dark" ? "Dark" : "System";

  const appearanceRows = [
    settingsRow({ icon: "palette", title: "App Theme", sub: themeLabel, action: "dlg-theme" }),
    settingsRow({
      icon: "bolt", title: "Material You", sub: "Use system accent colors",
      action: "toggle-setting", sw: switchEl(state.materialYou, "toggle-setting", "sm"),
    }),
  ];
  if (!state.materialYou) {
    appearanceRows.push(settingsRow({
      icon: "palette", title: "Accent Color", sub: "Choose a custom primary color", action: "dlg-accent",
    }));
  }
  appearanceRows.push(
    settingsRow({
      icon: "moon", title: "Amoled Mode", sub: "Pitch black background",
      action: "toggle-setting", sw: switchEl(state.amoled, "toggle-setting", "sm"),
    })
  );
  const appearance = settingsGroup("Appearance", appearanceRows, 0);

  const refresh = settingsGroup("Refresh", [
    settingsRow({
      icon: "refresh", title: "Live refresh",
      sub: liveRefreshLabel(s.liveRefreshSeconds), action: "dlg-live-refresh",
    }),
  ], 1);

  const widgets = settingsGroup("Home Widget", [
    settingsRow({
      icon: "widgets", title: "Homescreen widgets",
      sub: "Add usage widgets to your launcher", action: "open-widgets",
    }),
  ], 2);

  const about = settingsGroup("About", [
    settingsRow({ icon: "github", title: REPO_LABEL, href: REPO_URL }),
    settingsRow({
      icon: "update", title: "Auto Update Check", sub: "Look for new versions on startup",
      action: "toggle-setting", sw: switchEl(s.autoUpdate, "toggle-setting", "sm"),
    }),
    settingsRow({ icon: "sync", title: "Check for Updates", sub: "Ensure your app is running the latest version", action: "act-check-updates" }),
    settingsRow({ icon: "info", title: "Version", sub: "2.4.0 (42)", action: "dlg-version" }),
  ], 3);

  return `<div class="stack" style="gap:6px;padding-bottom:8px">
    ${appearance}${refresh}${widgets}${about}
  </div>`;
}

/* ---------------- widgets route ---------------- */

/* Daily widget: a proper hour-by-hour graph of today's usage (same data as
   the Home "Today" chart) — 24 slots, future hours empty. */
/* Daily widget: hour-by-hour graph of today. Theme-aware and fluid so it
   reflows when the widget is resized. */
/* Outer frame for a widget. In the gallery it is fixed at the default size;
   on the home screen it is drag-resizable and carries a remove button. */
function widgetFrame(kindClass, opts, inner) {
  const resizable = !!opts.resizable;
  const cls = resizable ? "widget-resizable" : "widget-fixed";
  const hw = opts.hw != null ? ` data-hw="${opts.hw}"` : "";
  const size = resizable && opts.w ? ` style="width:${opts.w}px;height:${opts.h}px"` : "";
  const remove = opts.removeIdx != null
    ? `<button class="hs-remove" data-action="remove-homewidget" data-idx="${opts.removeIdx}" title="Remove widget" aria-label="Remove widget">×</button>`
    : "";
  return `<div class="widget-preview ${kindClass} ${cls}"${hw}${size}>${inner}${remove}</div>`;
}

/* Daily widget: hour-by-hour graph of today. Theme-aware and fluid. */
function dayGraphWidget(opts = {}) {
  const s = chartSeries("TODAY");
  const total = s.values.reduce((a, v) => a + v.total, 0);
  const max = Math.max(...s.values.map((v) => v.total), 1);
  const bars = s.values.map((v, i) => {
    const h = v.total > 0 ? Math.max(7, Math.round((v.total / max) * 100)) : 0;
    const current = i === s.highlightIndex;
    return `<div class="wg-col ${current ? "current" : ""}" title="Hour ${i + 1} · ${formatBytes(v.total)}"><i style="height:${h}%"></i></div>`;
  }).join("");
  const axis = s.values.map((_, i) => `<span>${i % 4 === 0 ? i + 1 : ""}</span>`).join("");
  const inner = `
    <div class="wg-head"><span class="wp-label">TODAY'S USAGE</span><span class="wg-total">${formatBytes(total)}</span></div>
    <div class="wg-plot">${bars}</div>
    <div class="wg-axis">${axis}</div>`;
  return widgetFrame("wg-preview", opts, inner);
}

/* Monthly widget: a GitHub-style grid of rounded squares with EXACTLY one block
   per day of the month (28/29/30/31 — the count changes with the month). Flows
   column-major in 7 rows like GitHub, no padding cells. Blue intensity encodes
   usage; theme-aware; reflows on resize. */
function heatmapWidget(opts = {}) {
  const s = chartSeries("MONTH");
  const now = new Date();
  const days = s.values.length;
  const levels = heatmapLevels(s.values.map((v) => v.total), now.getDate());
  const cols = Math.ceil(days / 7);
  let cells = "";
  for (let d = 1; d <= days; d++) {
    const v = s.values[d - 1];
    cells += `<span class="hm-cell hm-l${levels[d - 1]}" title="${fmtDayMonth(s.dates[d - 1])} · ${formatBytes(v.total)}"></span>`;
  }
  const inner = `<div class="hm-grid" data-cols="${cols}" data-days="${days}" style="--hm-cols:${cols}">${cells}</div>`;
  return widgetFrame("hm-preview", opts, inner);
}

function widgetPreview(w, opts = {}) {
  if (w.kind === "daygraph") return dayGraphWidget(opts);
  if (w.kind === "heatmap") return heatmapWidget(opts);
  return "";
}

/* Keep the heatmap squares square and centered inside whatever size the widget
   currently has (fixed default in the gallery, dragged size on the home screen). */
function fitHeatmap(box) {
  const grid = box.querySelector(".hm-grid");
  if (!grid) return;
  const cols = Number(grid.dataset.cols) || 5;
  const rows = 7;
  const gap = 4;
  const pad = 24;
  const w = box.clientWidth - pad;
  const h = box.clientHeight - pad;
  if (w <= 0 || h <= 0) return;
  const cell = Math.max(6, Math.floor(Math.min((w - gap * (cols - 1)) / cols, (h - gap * (rows - 1)) / rows)));
  grid.style.setProperty("--hm-cell", cell + "px");
  grid.style.setProperty("--hm-gap", gap + "px");
}

let widgetResizeObserver = null;
let hwPersistTimer = null;
function initWidgetResize() {
  if (widgetResizeObserver) { widgetResizeObserver.disconnect(); widgetResizeObserver = null; }
  // Fit every heatmap (fixed gallery previews included) once.
  $$(".hm-preview").forEach((box) => fitHeatmap(box));
  // Only home-screen widgets are resizable; observe them to reflow + remember size.
  const resizable = $$(".widget-resizable");
  if (typeof ResizeObserver !== "undefined" && resizable.length) {
    widgetResizeObserver = new ResizeObserver((entries) => {
      entries.forEach((en) => {
        fitHeatmap(en.target);
        const hw = en.target.dataset.hw;
        if (hw != null && state.homeWidgets[+hw]) {
          state.homeWidgets[+hw].w = en.target.clientWidth;
          state.homeWidgets[+hw].h = en.target.clientHeight;
          clearTimeout(hwPersistTimer);
          hwPersistTimer = setTimeout(persist, 400);
        }
      });
    });
    resizable.forEach((box) => widgetResizeObserver.observe(box));
  }
}

/* Simulated launcher: widgets placed here are resizable (unlike the fixed
   gallery previews). Sizes persist across re-renders and reloads. */
function renderHomeScreenRoute() {
  const items = state.homeWidgets.map((hw, idx) => {
    const w = WIDGETS.find((x) => x.id === hw.id);
    if (!w) return "";
    return `<div class="hs-item">
      ${widgetPreview(w, { resizable: true, hw: idx, w: hw.w, h: hw.h, removeIdx: idx })}
      <div class="hs-name">${w.title}</div>
    </div>`;
  }).join("");
  const empty = state.homeWidgets.length
    ? ""
    : `<div class="hs-empty">No widgets on the home screen yet.<br>Add them from the widget gallery, then resize them here.</div>`;
  return `<div class="route-topbar">
      ${iconBtn("arrowBack", "close-homescreen", { title: "Back to widgets" })}
      <div class="title">Home screen</div>
    </div>
    <main class="screen hs-screen">
      <div class="hs-hint">Drag a widget's bottom-right corner to resize it — it reflows live. Tap × to remove.</div>
      <div class="hs-list">${items}${empty}</div>
    </main>`;
}

function renderWidgetsRoute() {
  const cards = WIDGETS.map((w) => {
    const placed = state.homeWidgets.some((x) => x.id === w.id);
    const btn = placed
      ? `<button class="add-widget-btn added" data-action="open-homescreen" title="View on home screen">On home ✓</button>`
      : `<button class="add-widget-btn" data-action="add-widget" data-id="${w.id}">Add</button>`;
    return `<div class="widget-card">
    <div class="widget-card-head">
      <div>
        <div class="wname">${w.title}</div>
        <div class="wsize">${w.size}</div>
      </div>
      ${btn}
    </div>
    ${widgetPreview(w)}
  </div>`;
  }).join("");

  return `<div class="route-topbar">
      ${iconBtn("arrowBack", "close-route", { title: "Navigate back" })}
      <div class="title">Homescreen widgets</div>
      ${iconBtn("home", "open-homescreen", { title: "Preview home screen" })}
    </div>
    <main class="screen">
      <div class="stack">
        <div class="section-label" style="padding-left:2px">WIDGET SETTINGS</div>
        <div class="card r24" style="overflow:hidden">
          ${settingsRow({
            icon: "update", title: "Update Interval",
            sub: "Frequency of background updates: 30 Minutes",
            action: "dlg-widget-interval",
          })}
        </div>
        <div class="section-label" style="padding-left:2px;color:var(--on-surface-variant)">AVAILABLE WIDGETS</div>
        <div class="resize-note">Previews are shown at their default size. Tap <b>Add</b>, then open the <b>home screen</b> (⌂ top-right) to resize a widget — it reflows live and follows the light / dark theme.</div>
        ${cards}
      </div>
    </main>`;
}

function renderSystemRoute() {
  const max = Math.max(...SYSTEM_APPS.map(appValue), 1);
  return `<div class="route-topbar">
      ${iconBtn("arrowBack", "close-route", { title: "Navigate back" })}
      <div class="title">System data usage</div>
    </div>
    <main class="screen">
      <div class="stack">
        ${SYSTEM_APPS.map((a) => `<div class="card r16 app-row">
          <div class="app-row-main">
            <div class="app-icon" style="background:${a.color}">${a.initial}</div>
            <div class="app-row-body">
              <div class="app-row-name">${a.name}</div>
              <div class="app-row-track"><i style="width:${Math.max(2, (appValue(a) / max) * 100)}%"></i></div>
            </div>
            <div class="app-row-value">${formatBytes(appValue(a))}</div>
          </div>
        </div>`).join("")}
      </div>
    </main>`;
}

/* ---------------- onboarding ---------------- */

const PERMISSIONS = [
  { key: "usage", title: "Usage Access", desc: "Required to track data usage per application.", icon: "chart" },
  { key: "notifications", title: "Notifications (optional)", desc: "Only for occasional alerts — never a permanent notification.", icon: "bell" },
  { key: "battery", title: "Battery Optimization", desc: "Required to keep usage monitoring running in the background.", icon: "battery" },
];

function renderOnboarding() {
  // Notifications are optional; only usage access + battery gate Get Started.
  const all = PERMISSIONS.filter((p) => p.key !== "notifications").every((p) => state.permissions[p.key]);
  const items = PERMISSIONS.map((p) => {
    const granted = state.permissions[p.key];
    return `<div class="perm-card ${granted ? "granted" : ""}">
      ${ico(p.icon)}
      <div class="perm-text">
        <div class="perm-title">${p.title}</div>
        <div class="perm-desc">${p.desc}</div>
      </div>
      ${granted
        ? `<span class="perm-granted">Granted</span>`
        : `<button class="perm-btn" data-action="grant-perm" data-perm="${p.key}">Grant</button>`}
    </div>`;
  }).join("");

  return `<div class="onboarding">
    <div class="onboarding-scroll">
      <div class="ob-logo"><img src="${ICON_URL}" alt="ByteMonitor icon" /></div>
      <div class="ob-title">Welcome to ByteMonitor</div>
      <div class="ob-desc">To provide accurate data tracking, we need a few permissions.</div>
      <div class="perm-list">${items}</div>
    </div>
    <div class="onboarding-actions">
      <button class="primary-btn" data-action="finish-onboarding" ${all ? "" : "disabled"}>Get Started</button>
      ${all ? "" : `<button class="ghost-btn" data-action="finish-onboarding">Skip for now</button>`}
    </div>
  </div>`;
}

/* ---------------- dialogs ---------------- */

function isoDay(date) {
  const d = new Date(date);
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${d.getFullYear()}-${m}-${day}`;
}

function offsetDaysFor(date) {
  const now = new Date();
  const a = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const b = new Date(date.getFullYear(), date.getMonth(), date.getDate());
  return Math.round((b - a) / 86400000);
}

function customRangeDialog() {
  const today = new Date();
  const startDate = state.chart.customStart ? new Date(state.chart.customStart) : addDays(today, -29);
  const endDate = state.chart.customEnd ? new Date(state.chart.customEnd) : today;

  openDialog(`<div class="dialog-title">Custom Date Range</div>
    <div class="dialog-body">Pick the period to plot. Every day gets its own bar — up to four months fit the graph at once, and longer ranges scroll sideways with the month named on its 1st.</div>
    <div class="date-inputs">
      <label>From<input type="date" id="rangeStart" value="${isoDay(startDate)}" max="${isoDay(today)}"></label>
      <label>To<input type="date" id="rangeEnd" value="${isoDay(endDate)}" max="${isoDay(today)}"></label>
    </div>
    <div class="dialog-actions">
      <button data-action="close-dialog">Cancel</button>
      <button data-action="apply-custom-range">Apply</button>
    </div>`);
}

function openDialog(html) {
  $("#scrim").hidden = false;
  $("#dialogHost").hidden = false;
  $("#dialogHost").innerHTML = `<div class="dialog">${html}</div>`;
}

function closeDialog() {
  $("#scrim").hidden = true;
  $("#dialogHost").hidden = true;
  $("#dialogHost").innerHTML = "";
  state.dialogPick = null;
}

function optionsDialog({ title, body, options, selected, action, actions }) {
  const opts = options.map((o, i) => `<button class="dialog-option" data-action="${action}" data-index="${i}">
    ${o.icon ? ico(o.icon) : ""}
    <span>${o.label}</span>
    ${selected === i ? `<span class="tick">${ico("check")}</span>` : ""}
  </button>`).join("");
  openDialog(`<div class="dialog-title">${title}</div>
    ${body ? `<div class="dialog-body">${body}</div>` : ""}
    <div class="dialog-options">${opts}</div>
    <div class="dialog-actions">${actions || `<button data-action="close-dialog">Cancel</button>`}</div>`);
}

function confirmDialog({ title, body, confirm, danger, action }) {
  openDialog(`<div class="dialog-title">${title}</div>
    <div class="dialog-body">${body}</div>
    <div class="dialog-actions">
      <button data-action="close-dialog">Cancel</button>
      <button class="${danger ? "danger" : ""}" data-action="${action}">${confirm}</button>
    </div>`);
}

function infoDialog(title, body) {
  openDialog(`<div class="dialog-title">${title}</div>
    <div class="dialog-body" style="max-height:340px;overflow-y:auto;white-space:pre-line">${body}</div>
    <div class="dialog-actions"><button data-action="close-dialog">Close</button></div>`);
}

function toast(message, actionLabel, onAction) {
  const host = $("#toastHost");
  host.innerHTML = `<div class="toast"><span>${message}</span>${actionLabel ? `<span class="t-action" data-action="toast-action">${actionLabel}</span>` : ""}</div>`;
  state.toastAction = onAction || null;
  clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(() => { host.innerHTML = ""; state.toastAction = null; }, 3200);
}

/* ---------------- dialog content ---------------- */

const DIALOGS = {
  "dlg-theme": () => {
    const opts = [
      { id: "system", label: "System", icon: "settings" },
      { id: "light", label: "Light", icon: "sun" },
      { id: "dark", label: "Dark", icon: "moon" },
    ];
    optionsDialog({
      title: "Select Theme",
      options: opts.map((o) => ({ label: o.label, icon: o.icon })),
      selected: opts.findIndex((o) => o.id === state.themeMode),
      action: "pick-theme",
    });
  },
  "dlg-accent": () => {
    const grid = ACCENTS.map((a) => `<button class="swatch ${state.accent.toLowerCase() === a.hex.toLowerCase() ? "selected" : ""}"
      style="background:${a.hex}" data-action="pick-accent" data-hex="${a.hex}" title="${a.name}" aria-label="${a.name}">
      ${state.accent.toLowerCase() === a.hex.toLowerCase() ? ico("check") : ""}
    </button>`).join("");
    openDialog(`<div class="dialog-title">Customize Color</div>
      <div class="dialog-body">Pick an accent color for the app.</div>
      <div class="swatch-grid">${grid}</div>
      <div class="dialog-actions"><button data-action="close-dialog">Close</button></div>`);
  },
  "dlg-version": () => infoDialog("ByteMonitor",
    "Version 2.4.0 (42)\nAndroid 10+ · Kotlin · Jetpack Compose · Material 3\n\nPackage: com.godbeast.datamonitor\nLicensed under GPLv3."),
  "dlg-live-refresh": () => optionsDialog({
    title: "Select Live Refresh Interval",
    options: LIVE_REFRESH_OPTIONS.map((s) => ({ label: liveRefreshLabel(s) })),
    selected: LIVE_REFRESH_OPTIONS.indexOf(state.settings.liveRefreshSeconds),
    action: "pick-live-refresh",
  }),
  "dlg-widget-interval": () => optionsDialog({
    title: "Select Update Interval",
    options: [{ label: "Manual Only / Disabled" }, { label: "15 Minutes" }, { label: "30 Minutes" }, { label: "1 Hour" }, { label: "3 Hours" }, { label: "6 Hours" }],
    selected: 2,
    action: "pick-widget-interval",
  }),
  "dlg-date": () => optionsDialog({
    title: "Select Date",
    options: [
      { label: "Today", icon: "today" },
      { label: "Yesterday", icon: "clock" },
      { label: "2 days ago", icon: "calendar" },
      { label: "3 days ago", icon: "calendar" },
      { label: "4 days ago", icon: "calendar" },
    ],
    selected: [-0, -1, -2, -3, -4].indexOf(state.usage.offset),
    action: "pick-date",
  }),
};

/* ---------------- render ---------------- */

function screenHTML() {
  switch (state.tab) {
    case "home": return renderHome();
    case "usage": return renderUsage();
    case "settings": return renderSettings();
    default: return renderHome();
  }
}

function render() {
  applyTheme();

  const scroller = $("#screen");
  const key = state.route || (state.onboardingDone ? state.tab : "onboarding");
  if (state.lastKey) state.scrollPos[state.lastKey] = scroller ? scroller.scrollTop : 0;

  renderBottomNav();
  renderTopbar();

  $("#screen").innerHTML = screenHTML();
  $("#fabHost").innerHTML = "";

  if (!state.lastKey || state.lastKey !== key) {
    $("#screen").classList.remove("screen-enter");
    void $("#screen").offsetWidth;
    $("#screen").classList.add("screen-enter");
  }

  const saved = state.scrollPos[key] || 0;
  requestAnimationFrame(() => { if (scroller) scroller.scrollTop = saved; });

  // Long custom ranges scroll horizontally: keep the position across
  // re-renders, and land at the most recent days on first show.
  const hscroll = $("#screen .chart-hscroll");
  if (hscroll) {
    const x = state.chart.customScrollX;
    hscroll.scrollLeft = x == null ? hscroll.scrollWidth : x;
    hscroll.addEventListener("scroll", () => { state.chart.customScrollX = hscroll.scrollLeft; }, { passive: true });
  }

  // Centre the gauge number inside the arc (and refit after a re-render).
  fitGaugeValue($("#screen .gauge-value"));

  // Play the bar/gauge entrance only when the chart view actually changed.
  maybePlayChartEntrance();

  renderOverlay();
  state.lastKey = key;
}

function renderOverlay() {
  const host = $("#overlayRoute");
  if (!state.onboardingDone) {
    host.hidden = false;
    host.innerHTML = renderOnboarding();
    $("#topbar").style.visibility = "hidden";
    $("#bottomnav").style.visibility = "hidden";
    $("#screen").style.visibility = "hidden";
    return;
  }

  $("#topbar").style.visibility = "visible";
  $("#bottomnav").style.visibility = "visible";
  $("#screen").style.visibility = "visible";

  if (!state.route) {
    host.hidden = true;
    host.innerHTML = "";
    return;
  }

  host.hidden = false;
  host.innerHTML = state.route === "widgets" ? renderWidgetsRoute()
    : state.route === "homescreen" ? renderHomeScreenRoute()
    : state.route === "system" ? renderSystemRoute() : "";

  if (state.route === "widgets" || state.route === "homescreen") initWidgetResize();

  if (state.route === "system") {
    $("#topbar").style.visibility = "hidden";
    $("#bottomnav").style.visibility = "hidden";
  }
}

/* ---------------- actions ---------------- */

function persist() {
  try {
    localStorage.setItem("bytemonitor.preview.onboarding", state.onboardingDone ? "1" : "0");
    localStorage.setItem("bytemonitor.preview.homeWidgets", JSON.stringify(state.homeWidgets));
  } catch (e) { /* ignore */ }
}

function handleAction(action, el) {
  const idx = Number(el.dataset.index);
  switch (action) {
    case "nav":
      state.tab = el.dataset.tab;
      state.usage.timeMenu = false;
      state.usage.networkMenu = false;
      render();
      break;

    /* onboarding */
    case "grant-perm":
      state.permissions[el.dataset.perm] = true;
      render();
      break;
    case "finish-onboarding":
      state.onboardingDone = true;
      persist();
      render();
      break;

    /* home */
    case "toggle-chart-menu":
      state.chart.menuOpen = !state.chart.menuOpen;
      state.chart.networkMenu = false;
      render();
      break;
    case "toggle-chart-network":
      state.chart.networkMenu = !state.chart.networkMenu;
      state.chart.menuOpen = false;
      render();
      break;
    case "set-chart-metric":
      state.chartMetric = el.dataset.metric;
      state.chart.networkMenu = false;
      render();
      break;
    case "chart-prev":
      shiftChartPeriod(-1);
      break;
    case "chart-next":
      shiftChartPeriod(1);
      break;
    case "select-bar": {
      const index = Number(el.dataset.index);
      if (Number.isNaN(index)) break;
      state.chart.selected = state.chart.selected === index ? -1 : index;
      render();
      break;
    }
    case "open-apps-usage":
      state.tab = "usage";
      state.usage.offset = 0;
      state.usage.expanded = null;
      state.usage.timeFilter =
        state.chart.range === "MONTH" ? "month" : state.chart.range === "YEAR" ? "month" : "day";
      render();
      break;
    case "open-app-usage":
    case "open-upload-usage":
      state.tab = "usage";
      state.usage.offset = 0;
      render();
      break;
    case "set-chart-range": {
      const range = el.dataset.range;
      state.chart.menuOpen = false;
      state.chart.customScrollX = null;
      if (range === "CUSTOM") {
        customRangeDialog();
        render();
      } else {
        state.chart.range = range;
        state.chart.offset = 0;
        state.chart.selected = -1;
        render();
      }
      break;
    }
    case "apply-custom-range": {
      const startEl = $("#rangeStart");
      const endEl = $("#rangeEnd");
      if (startEl && endEl && startEl.value && endEl.value) {
        const start = new Date(startEl.value + "T00:00:00");
        const end = new Date(endEl.value + "T00:00:00");
        state.chart.customStart = Math.min(start.getTime(), end.getTime());
        state.chart.customEnd = Math.max(start.getTime(), end.getTime());
        state.chart.customScrollX = null;
        state.chart.range = "CUSTOM";
        state.chart.offset = 0;
        state.chart.selected = -1;
        closeDialog();
        render();
        toast("Custom range applied");
      }
      break;
    }
    case "open-bar-day": {
      const iso = el.dataset.date;
      if (!iso) break;
      state.tab = "usage";
      state.usage.offset = offsetDaysFor(new Date(iso + "T00:00:00"));
      render();
      break;
    }
    case "open-today-usage":
      state.tab = "usage";
      state.usage.offset = 0;
      render();
      break;
    case "open-month-usage":
      state.tab = "usage";
      state.usage.offset = 0;
      state.usage.timeFilter = "month";
      render();
      break;

    /* usage */
    case "toggle-time-menu":
      state.usage.timeMenu = !state.usage.timeMenu;
      state.usage.networkMenu = false;
      render();
      break;
    case "toggle-network-menu":
      state.usage.networkMenu = !state.usage.networkMenu;
      state.usage.timeMenu = false;
      render();
      break;
    case "set-time-filter":
      state.usage.timeFilter = el.dataset.value;
      state.usage.timeMenu = false;
      if (el.dataset.value === "custom") DIALOGS["dlg-date"]();
      render();
      break;
    case "set-network-filter":
      state.usage.networkFilter = el.dataset.value;
      state.usage.networkMenu = false;
      state.usage.expanded = null;
      render();
      break;
    case "date-prev":
      state.usage.offset -= 1;
      state.usage.expanded = null;
      render();
      break;
    case "date-next":
      if (state.usage.offset < 0) {
        state.usage.offset += 1;
        state.usage.expanded = null;
        render();
      }
      break;
    case "open-date-picker":
      DIALOGS["dlg-date"]();
      break;
    case "pick-date":
      state.usage.offset = Number(el.dataset.index) * -1;
      closeDialog();
      render();
      break;
    case "toggle-app":
      state.usage.expanded = state.usage.expanded === idx ? null : idx;
      render();
      break;
    case "open-system":
      state.route = "system";
      render();
      break;

    /* settings */
    case "toggle-setting": {
      const row = el.closest(".settings-row");
      const title = row ? row.querySelector(".row-title").textContent : "";
      if (title.includes("Material You")) state.materialYou = !state.materialYou;
      else if (title.includes("Amoled")) state.amoled = !state.amoled;
      else if (title.includes("Auto Update")) state.settings.autoUpdate = !state.settings.autoUpdate;
      render();
      break;
    }

    /* settings dialogs */
    case "dlg-theme": case "dlg-accent":
    case "dlg-traffic":
    case "dlg-version": case "dlg-widget-interval": case "dlg-live-refresh":
      DIALOGS[action]();
      break;

    case "pick-theme": {
      const ids = ["system", "light", "dark"];
      state.themeMode = ids[Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    }
    case "pick-accent":
      state.accent = el.dataset.hex;
      closeDialog();
      render();
      break;
    case "pick-live-refresh":
      state.settings.liveRefreshSeconds = LIVE_REFRESH_OPTIONS[Number(el.dataset.index)];
      restartLiveTicker();
      closeDialog();
      render();
      break;
    case "pick-widget-interval":
      closeDialog();
      toast("Widget update interval updated");
      break;
    case "close-dialog":
      closeDialog();
      break;

    /* misc actions */
    case "act-check-updates":
      toast("Checking for updates…");
      setTimeout(() => toast("ByteMonitor is up to date!"), 1200);
      break;

    /* routes */
    case "open-widgets":
      state.route = "widgets";
      render();
      break;
    case "close-route":
      state.route = null;
      render();
      break;
    case "add-widget": {
      const id = el.dataset.id;
      const w = WIDGETS.find((x) => x.id === id);
      if (!w) break;
      if (!state.homeWidgets.some((x) => x.id === id)) {
        state.homeWidgets.push({ id, w: w.defW, h: w.defH });
        persist();
      }
      toast("Added to home screen", "View", () => { state.route = "homescreen"; render(); });
      render();
      break;
    }
    case "open-homescreen":
      state.route = "homescreen";
      render();
      break;
    case "close-homescreen":
      state.route = "widgets";
      render();
      break;
    case "remove-homewidget": {
      const idx = Number(el.dataset.idx);
      if (!Number.isNaN(idx)) {
        state.homeWidgets.splice(idx, 1);
        persist();
        render();
      }
      break;
    }

    case "toast-action":
      if (state.toastAction) state.toastAction();
      $("#toastHost").innerHTML = "";
      break;
  }
}

/* ---------------- wiring ---------------- */

/* Any click outside a chip + its menu dismisses the open dropdown, whether
   or not that click does anything else. Escape works too. */
function anyMenuOpen() {
  return state.chart.menuOpen || state.chart.networkMenu || state.usage.timeMenu || state.usage.networkMenu;
}
function closeMenus() {
  state.chart.menuOpen = false;
  state.chart.networkMenu = false;
  state.usage.timeMenu = false;
  state.usage.networkMenu = false;
}

document.addEventListener("click", (e) => {
  const el = e.target.closest("[data-action]");
  const action = el ? el.dataset.action : null;

  const insideChip = e.target.closest(".filter-chip-wrap");
  if (!insideChip && anyMenuOpen()) {
    closeMenus();
    render();
    // Fall through: the clicked action (if any) still runs afterwards.
  }

  if (!el || !action) return;

  // Switches / icon buttons nested inside clickable rows must not double-fire.
  if (el.matches(".switch, .icon-btn, .perm-btn, .dialog-option, .swatch")) {
    e.stopPropagation();
  }

  if (action === "toast-action") {
    handleAction(action, el);
    return;
  }

  handleAction(action, el);
});

document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && anyMenuOpen()) {
    closeMenus();
    render();
  }
});

$("#scrim").addEventListener("click", closeDialog);

/* Horizontal swipe on the chart walks to the previous / next period. */
(function chartSwipe() {
  let start = null;
  const scroller = $("#screen");
  if (!scroller) return;

  const down = (e) => {
    // Custom ranges scroll freely instead of stepping between periods.
    if (state.chart.range === "CUSTOM") { start = null; return; }
    const zone = e.target.closest && e.target.closest(".chart-swipe");
    if (!zone) { start = null; return; }
    const point = e.touches ? e.touches[0] : e;
    start = { x: point.clientX, y: point.clientY };
  };
  const up = (e) => {
    if (!start) return;
    const point = e.changedTouches ? e.changedTouches[0] : e;
    const dx = point.clientX - start.x;
    const dy = point.clientY - start.y;
    start = null;
    if (Math.abs(dx) < 40 || Math.abs(dx) < Math.abs(dy) * 1.4) return;
    shiftChartPeriod(dx > 0 ? -1 : 1);
  };

  scroller.addEventListener("pointerdown", down);
  scroller.addEventListener("pointerup", up);
  scroller.addEventListener("touchstart", down, { passive: true });
  scroller.addEventListener("touchend", up);
})();

$("#chromeTheme").addEventListener("click", () => {
  state.themeMode = resolvedTheme() === "dark" ? "light" : "dark";
  render();
});

$("#chromeRestart").addEventListener("click", () => {
  state.onboardingDone = false;
  state.permissions = { usage: false, notifications: false, battery: false };
  persist();
  state.tab = "home";
  render();
});

/* ---------------- live refresh demo ---------------- */
/* Mirrors the app's foreground LiveRefreshEffect: every few seconds a little
   traffic lands in the current bucket and the dashboard updates IN PLACE — the
   bar glides via its CSS height transition, with no full re-render and no flicker.
   There is deliberately NO visible live indicator: the header keeps only the
   period + network (Both / Mobile / Wi-Fi) chips, exactly as before.
   Disabled under jsdom so the structural smoke tests stay deterministic. */
const IS_JSDOM = typeof navigator !== "undefined" && /jsdom/i.test(navigator.userAgent || "");

/* The ticker honours the Settings ▸ Refresh ▸ Live refresh cadence, exactly like
   the app's LiveRefreshEffect. 0 means off; the timer is torn down and nothing
   ticks until a cadence is picked again. */
let liveTimer = null;

function restartLiveTicker() {
  if (liveTimer !== null) {
    clearInterval(liveTimer);
    liveTimer = null;
  }
  const seconds = state.settings.liveRefreshSeconds;
  if (IS_JSDOM || !(seconds > 0)) return;
  liveTimer = setInterval(liveTick, seconds * 1000);
}

function liveTick() {
  state.live.extra += (0.15 + Math.random() * 1.8) * MB;
  // Only touch the DOM when the Home dashboard is actually on screen.
  if (state.tab !== "home" || state.route || !state.onboardingDone) return;

  const series = chartSeries(state.chart.range, state.chart.customStart, state.chart.customEnd, state.chart.offset);
  const totals = chartTotals(series, state.chart.selected, state.chartMetric);
  const ceiling = chartCeiling(state.chart.range, series.values);

  // Glide every bar to its recomputed height. Historical bars are unchanged, so
  // only the live bucket visibly grows — and all bars rescale together if the
  // ceiling steps up. Existing nodes are reused so the CSS transition animates.
  $$(".chart-bars .chart-col").forEach((col, i) => {
    const v = series.values[i];
    const bar = col.querySelector(".bar");
    if (!v || !bar) return;
    const raw = state.chartMetric === "combined" ? v.mobile + v.wifi : state.chartMetric === "wifi" ? v.wifi : v.mobile;
    const ratio = ceiling > 0 ? Math.min(1, raw / ceiling) : 0;
    const visual = raw > 0 ? Math.max(0.045, Math.pow(ratio, 0.7)) : 0;
    bar.style.height = Math.round(visual * 100) + "%";
  });

  // Update the summary numbers + gauge IN PLACE — no DOM replacement, so nothing
  // pops or re-animates; the gauge arc glides via its CSS stroke transition.
  const statVals = $$(".stats-row .stat-value");
  if (statVals.length === 4) {
    const next = [
      formatBytes(totals.down), formatBytes(totals.up),
      formatBytes(totals.mobile), formatBytes(totals.wifi),
    ];
    statVals.forEach((node, i) => {
      node.textContent = next[i];
      node.className = statValueClass(next[i]);
    });
  }
  setGauge(totals);

  // App breakdown: update values + tracks in place while the row set is unchanged.
  const appsCard = $(".home-apps-card");
  if (appsCard) {
    const seedKey = state.chart.selected >= 0
      ? `${isoDay(series.dates[state.chart.selected])}#${state.chart.range}#${state.chart.selected}`
      : `${state.chart.range}:${series.offset}:${series.title}`;
    const apps = appsForWindow(seedKey, totals);
    const rows = $$(".home-app-row", appsCard);
    if (rows.length === apps.length) {
      const max = apps.length ? apps[0].total : 1;
      rows.forEach((row, i) => {
        const app = apps[i];
        const valEl = $(".home-app-value", row);
        if (valEl) valEl.textContent = formatBytes(app.total);
        const track = $(".home-app-track", row);
        if (track) {
          track.style.width = Math.max(3, (app.total / max) * 100).toFixed(1) + "%";
          const mobileShare = app.total > 0 ? (app.mobile / app.total) * 100 : 0;
          const segs = track.querySelectorAll("i");
          if (segs.length === 2) {
            segs[0].style.flex = String(Math.max(0.5, 100 - mobileShare));
            segs[1].style.flex = String(Math.max(0.5, mobileShare));
          }
        }
      });
    } else {
      appsCard.outerHTML = homeApps(series, totals);
    }
  }
}

/* Set the gauge arcs + center text in place. Used by live ticks so the arc glides
   (CSS stroke transition) instead of being recreated / re-filled. */
function setGauge(totals) {
  const gauge = $(".gauge");
  if (!gauge) return;
  const total = totals.total || 1;
  const downLen = (totals.down / total) * GAUGE_ARC_LENGTH;
  const upLen = (totals.up / total) * GAUGE_ARC_LENGTH;
  const down = $(".gauge-down", gauge), up = $(".gauge-up", gauge);
  if (down) down.style.strokeDasharray = `${downLen.toFixed(2)} ${GAUGE_ARC_LENGTH.toFixed(2)}`;
  if (up) {
    up.style.strokeDasharray = `${upLen.toFixed(2)} ${GAUGE_ARC_LENGTH.toFixed(2)}`;
    up.style.strokeDashoffset = `${(-downLen).toFixed(2)}`;
  }
  const parts = formatBytesParts(totals.total);
  const gv = $(".gauge-value", gauge); if (gv) gv.textContent = parts.value;
  const gu = $(".gauge-unit", gauge); if (gu) gu.textContent = parts.unit;
  fitGaugeValue(gv);
  gauge.setAttribute("aria-label", formatBytes(totals.total));
}

/* Entrance animation rule (matches the app): the grow-from-zero bars + gauge
   fill-up play ONLY when the displayed chart view changes — first open, period /
   offset / custom-range change, or network-source change. Live ticks never call
   render(), so they never replay this. */
let lastChartViewKey = null;
function maybePlayChartEntrance() {
  if (state.tab !== "home" || state.route || !state.onboardingDone) { lastChartViewKey = null; return; }
  const key = `${state.chart.range}|${state.chart.offset}|${state.chartMetric}|${state.chart.customStart}|${state.chart.customEnd}`;
  if (key === lastChartViewKey) return;
  lastChartViewKey = key;

  // Bars grow up from the baseline (small stagger), once per view change.
  $$(".chart-bars .bar").forEach((b, i) => {
    b.style.animation = "none";
    void b.offsetWidth;
    b.style.animation = "barEnter .55s var(--ease-spring) backwards";
    b.style.animationDelay = `${Math.min(i * 10, 200)}ms`;
  });

  // Gauge fills up from empty to its current share, once per view change.
  const gauge = $(".gauge");
  if (gauge) {
    const arcLength = GAUGE_ARC_LENGTH;
    const down = $(".gauge-down", gauge), up = $(".gauge-up", gauge);
    const downTarget = down ? down.getAttribute("stroke-dasharray") : null;
    const upTarget = up ? up.getAttribute("stroke-dasharray") : null;
    const upOffset = up ? up.getAttribute("stroke-dashoffset") : null;
    if (down) { down.style.transition = "none"; down.style.strokeDasharray = `0 ${arcLength}`; }
    if (up) { up.style.transition = "none"; up.style.strokeDasharray = `0 ${arcLength}`; up.style.strokeDashoffset = "0"; }
    void gauge.offsetWidth;
    if (down) down.style.transition = "";
    if (up) up.style.transition = "";
    requestAnimationFrame(() => {
      if (down && downTarget) down.style.strokeDasharray = downTarget;
      if (up && upTarget) up.style.strokeDasharray = upTarget;
      if (up && upOffset != null) up.style.strokeDashoffset = upOffset;
    });
  }
}

/* boot */
(function boot() {
  try {
    if (localStorage.getItem("bytemonitor.preview.onboarding") === "1") state.onboardingDone = true;
    const hw = JSON.parse(localStorage.getItem("bytemonitor.preview.homeWidgets") || "[]");
    if (Array.isArray(hw)) state.homeWidgets = hw.filter((x) => WIDGETS.some((w) => w.id === x.id));
  } catch (e) { /* ignore */ }

  $("#chromeThemeIco").innerHTML = ico("sun");
  $("#chromeRestartIco").innerHTML = ico("refresh");
  $("#chromeGitIco").innerHTML = ico("github");

  THEME_MEDIA.addEventListener?.("change", () => {
    if (state.themeMode === "system") render();
  });

  render();

  // Start the foreground live-refresh demo (skipped under the jsdom test harness).
  restartLiveTicker();
})();
