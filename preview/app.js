/* ============================================================
   ByteMonitor — interactive UI preview (vanilla JS)
   Mirrors MainScreen / HomeScreen / AppUsageScreen / AppLimitsScreen /
   AlertsScreen / SettingsScreen / WidgetsScreen / OnboardingScreen.
   ============================================================ */

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

const TABS = [
  { id: "home", label: "Home", icon: "home", title: "ByteMonitor" },
  { id: "usage", label: "Usage", icon: "assessment", title: "App Usage" },
  { id: "limits", label: "Plans", icon: "timer", title: "Plan Limits" },
  { id: "alerts", label: "Alerts", icon: "bell", title: "Alerts History" },
  { id: "settings", label: "Settings", icon: "settings", title: "Settings" },
];

const LANGUAGES = [
  "System Default", "Arabic (العربية)", "French (Français)", "Spanish (Español)",
  "German (Deutsch)", "Portuguese (Português)", "Italian (Italiano)", "Chinese (中文)",
  "Hindi (हिन्दी)", "Japanese (日本語)", "Korean (한국어)", "Russian (Русский)",
  "Turkish (Türkçe)", "Indonesian (Bahasa Indonesia)", "Vietnamese (Tiếng Việt)",
  "Polish (Polski)", "Ukrainian (Українська)",
];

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
    menuOpen: false,
    networkMenu: false,
  },
  plans: clone(PLANS),
  appLimits: clone(APP_LIMITS),
  firewall: true,
  alerts: clone(ALERTS),
  alertCategory: "ALL",
  usage: {
    timeFilter: "day",
    networkFilter: "all",
    offset: 0,
    expanded: null,
    timeMenu: false,
    networkMenu: false,
    filtersOpen: true,
  },
  alertsFiltersOpen: true,
  settings: {
    monitoring: true,
    resetTime: "12:00 AM",
    resetDay: 1,
    speedUnit: "Bytes per second (B/s)",
    notificationContent: "Speed & Daily Stats",
    iconSize: "Medium",
    language: "System Default",
    showNotification: true,
    highPriority: true,
    hideOffline: false,
    highDataAlerts: true,
    autoUpdate: true,
  },
  dialogPick: null,
  dialogData: 0,
  scrollPos: {},
  lastKey: null,
  toastTimer: null,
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
  let actions = "";
  if (state.tab === "home") {
    actions = iconBtn("widgets", "open-widgets", { title: "Manage Widgets" });
  } else if (state.tab === "usage") {
    actions = iconBtn("filter", "toggle-usage-filters", {
      cls: state.usage.filtersOpen ? "is-on" : "",
      title: "Toggle Filters",
    });
  } else if (state.tab === "alerts") {
    actions = iconBtn("filter", "toggle-alert-filters", {
      cls: state.alertsFiltersOpen ? "is-on" : "",
      title: "Toggle Filters",
    });
  } else if (state.tab === "limits") {
    actions = iconBtn("shield", "toggle-firewall", {
      cls: state.firewall ? "is-on" : "",
      title: "Firewall",
    });
  }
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
  return found ? found.label : "Mobile and Wi-Fi";
}

function chartRangeSelector() {
  const menu = state.chart.menuOpen
    ? `<div class="dropdown range-menu">${CHART_RANGES.map(
        (r) => `<button class="${state.chart.range === r.id ? "selected" : ""}" data-action="set-chart-range" data-range="${r.id}">
          ${state.chart.range === r.id ? ico("check") : ""}<span>${r.label}</span>
        </button>`
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip ${state.chart.menuOpen ? "open" : ""}" data-action="toggle-chart-menu" aria-haspopup="menu" aria-label="Change chart period">
      <span>${chartRangeLabel()}</span>${ico("chevronDown")}
    </button>
    ${menu}
  </div>`;
}

function networkFilterSelector() {
  const menu = state.chart.networkMenu
    ? `<div class="dropdown range-menu right">${NETWORK_FILTERS.map(
        (f) => `<button class="${state.chartMetric === f.id ? "selected" : ""}" data-action="set-chart-metric" data-metric="${f.id}">
          ${state.chartMetric === f.id ? ico("check") : ""}<span>${f.label}</span>
        </button>`
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip ${state.chart.networkMenu ? "open" : ""}" data-action="toggle-chart-network" aria-haspopup="menu" aria-label="Change network filter">
      <span>${networkFilterLabel()}</span>${ico("chevronDown")}
    </button>
    ${menu}
  </div>`;
}

function metricColor() {
  return state.chartMetric === "wifi" ? "var(--secondary)" : state.chartMetric === "mobile" ? "var(--tertiary)" : "var(--primary)";
}

/* Thin pill bars, dotted baseline, sparse axis — GlassWire-like. */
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
  const barSize = count <= 7 ? "wide" : count <= 12 ? "mid" : count <= 16 ? "slim" : "thin";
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

  return `<section class="card chart-card">
    <div class="home-filters">
      ${chartRangeSelector()}
      ${networkFilterSelector()}
    </div>
    <div class="period-nav">
      <button class="period-arrow" data-action="chart-prev" ${series.canBack ? "" : "disabled"} aria-label="Previous period">${ico("chevronLeft")}</button>
      <div class="period-title">
        <span class="period-name">${series.title}</span>
        <span class="period-sub">${series.subtitle}</span>
      </div>
      <button class="period-arrow" data-action="chart-next" ${series.canForward ? "" : "disabled"} aria-label="Next period">${ico("chevronRight")}</button>
    </div>
    <div class="chart-swipe">
      <div class="chart-max">${formatBytes(ceiling)}</div>
      <div class="chart-plot">
        ${isEmpty ? `<div class="chart-empty">${ico("chart")}<span>No data usage recorded</span></div>` : ""}
        <div class="chart-bars ${barSize}">${bars}</div>
        <div class="chart-baseline"></div>
        <div class="chart-axis">${axis}</div>
      </div>
    </div>
  </section>`;
}

/* Semi circular gauge: light arc = download, dark arc = upload. */
function usageGauge(totals) {
  const arcLength = Math.PI * 50;
  const total = totals.total || 1;
  const downLen = (totals.down / total) * arcLength;
  const upLen = (totals.up / total) * arcLength;
  const parts = formatBytesParts(totals.total);
  const radius = 50;
  const path = `M10 58 A${radius} ${radius} 0 0 1 110 58`;

  return `<div class="gauge" aria-label="Total ${formatBytes(totals.total)}">
    <svg class="gauge-svg" viewBox="0 0 120 66" role="img">
      <path class="gauge-track" d="${path}" />
      <path class="gauge-arc gauge-down" d="${path}"
        stroke-dasharray="${downLen.toFixed(2)} ${arcLength.toFixed(2)}" />
      <path class="gauge-arc gauge-up" d="${path}"
        stroke-dasharray="${upLen.toFixed(2)} ${arcLength.toFixed(2)}"
        stroke-dashoffset="${(-downLen).toFixed(2)}" />
    </svg>
    <div class="gauge-center">
      <span class="gauge-value">${parts.value}</span>
      <span class="gauge-unit">${parts.unit}</span>
      <span class="gauge-label">Total</span>
    </div>
  </div>`;
}

function homeStatsRow(totals) {
  return `<div class="stats-row">
    <div class="stats-side left">
      <div class="stat-item" data-action="open-upload-usage">
        <span class="stat-ico down">${ico("download")}</span>
        <div>
          <span class="stat-label">Download</span>
          <span class="stat-value">${formatBytes(totals.down)}</span>
        </div>
      </div>
      <div class="stat-item">
        <span class="stat-ico up">${ico("upload")}</span>
        <div>
          <span class="stat-label">Upload</span>
          <span class="stat-value">${formatBytes(totals.up)}</span>
        </div>
      </div>
    </div>
    ${usageGauge(totals)}
    <div class="stats-side right">
      <div class="stat-item">
        <span class="stat-ico">${ico("mobile")}</span>
        <div>
          <span class="stat-label">Mobile</span>
          <span class="stat-value">${formatBytes(totals.mobile)}</span>
        </div>
      </div>
      <div class="stat-item">
        <span class="stat-ico">${ico("wifi")}</span>
        <div>
          <span class="stat-label">Wi-Fi</span>
          <span class="stat-value">${formatBytes(totals.wifi)}</span>
        </div>
      </div>
    </div>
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
      <div class="home-apps-title">
        <span>Apps</span>
        <span class="home-apps-scope">${scopeTitle}</span>
      </div>
      <button class="text-btn" data-action="open-apps-usage">See all${ico("chevronRight")}</button>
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
  if (!state.onboardingDone && (!p.usage || !p.notifications)) {
    const banner = !p.usage
      ? `<div class="warn-banner" data-action="grant-perm" data-perm="usage">${ico("warning")}<span>Usage stats permission disabled. Tap to grant.</span></div>`
      : `<div class="warn-banner" data-action="grant-perm" data-perm="notifications">${ico("bell")}<span>Notification permission disabled. Tap to grant.</span></div>`;
    warnings = banner;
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

function renderUsage() {
  const u = state.usage;
  const timeLabels = { day: "Daily", month: "Monthly", custom: "Custom" };
  const netLabels = { all: "Mobile & Wi-Fi", mobile: "Mobile Only", wifi: "Wi-Fi Only" };

  const timeMenu = u.timeMenu
    ? `<div class="dropdown">
        ${["day", "month", "custom"].map((k) => `<button class="${u.timeFilter === k ? "selected" : ""}" data-action="set-time-filter" data-value="${k}">${timeLabels[k]}</button>`).join("")}
      </div>`
    : "";
  const netMenu = u.networkMenu
    ? `<div class="dropdown">
        ${["all", "mobile", "wifi"].map((k) => `<button class="${u.networkFilter === k ? "selected" : ""}" data-action="set-network-filter" data-value="${k}">${netLabels[k]}</button>`).join("")}
      </div>`
    : "";

  const filters = u.filtersOpen
    ? `<div class="filter-bar">
        <div class="chip-wrap">
          <button class="filter-chip" data-action="toggle-time-menu">
            <span>${timeLabels[u.timeFilter]}</span><span class="chev">${ico("chevronDown")}</span>
          </button>
          ${timeMenu}
        </div>
        <div class="chip-wrap">
          <button class="filter-chip" data-action="toggle-network-menu">
            <span>${netLabels[u.networkFilter]}</span><span class="chev">${ico("chevronDown")}</span>
          </button>
          ${netMenu}
        </div>
      </div>`
    : "";

  const apps = APPS;
  const totals = usageTotals(apps);
  const max = Math.max(...apps.map(appValue), 1);
  const downRatio = totals.total > 0 ? Math.max(0.02, totals.down / totals.total) : 0.5;
  const parts = formatBytesParts(totals.total);

  return `<div>
    ${filters}
    <div class="date-nav">
      ${iconBtn("chevronLeft", "date-prev", { title: "Previous Date" })}
      <div class="date-label" data-action="open-date-picker">${usageDateLabel()}</div>
      ${iconBtn("chevronRight", "date-next", { title: "Next Date", attrs: u.offset >= 0 ? "disabled" : "" })}
    </div>
    <div class="stack" style="margin-top:10px">
      <section class="card usage-summary">
        <div class="usage-summary-label">USAGE SUMMARY</div>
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
      </section>
      ${apps.map((a, i) => appRow(a, i, max)).join("")}
    </div>
  </div>`;
}

/* ---------------- plans ---------------- */

function planCard(plan, index) {
  const progress = plan.limit > 0 ? Math.min(1, plan.usage / plan.limit) : 0;
  const pct = plan.limit > 0 ? Math.round((plan.usage / plan.limit) * 100) : 0;
  const over = plan.usage >= plan.limit;

  if (!plan.enabled) {
    return `<div class="card plan-card" data-action="edit-plan" data-index="${index}">
      <div class="plan-inner">
        <div class="plan-top">
          <div class="plan-id">
            <div class="plan-badge">${ico(plan.icon)}</div>
            <div>
              <div class="plan-name">${plan.title}</div>
              ${plan.range ? `<div class="plan-sub">${plan.range}</div>` : ""}
            </div>
          </div>
          <button class="switch sm" data-action="toggle-plan" data-index="${index}" role="switch" aria-checked="false" aria-label="toggle"></button>
        </div>
        <div class="plan-inactive">
          <span class="lbl">Inactive</span>
          <span class="icon-btn" data-action="delete-plan" data-index="${index}" style="display:grid">${ico("trash")}</span>
        </div>
      </div>
    </div>`;
  }

  return `<div class="card plan-card enabled" data-action="edit-plan" data-index="${index}">
    <div class="blob" style="width:100px;height:100px;right:-18px;top:-38px"></div>
    <div class="blob" style="width:60px;height:60px;right:26px;bottom:14px"></div>
    <div class="plan-inner">
      <div class="plan-top">
        <div class="plan-id">
          <div class="plan-badge">${ico(plan.icon)}</div>
          <div>
            <div class="plan-name">${plan.title}</div>
            ${plan.range ? `<div class="plan-sub">${plan.range}</div>` : ""}
          </div>
        </div>
        <button class="switch on sm" data-action="toggle-plan" data-index="${index}" role="switch" aria-checked="true" aria-label="toggle"></button>
      </div>
      <div class="plan-metrics">
        <div class="plan-usage-line">
          <div class="plan-usage"><strong>${formatBytes(plan.usage)}</strong><span>/ ${formatBytes(plan.limit)}</span></div>
          <div class="plan-pct ${over ? "over" : ""}">${pct}%</div>
        </div>
        <div class="plan-track"><i class="${over ? "over" : ""}" style="width:${progress * 100}%"></i></div>
      </div>
    </div>
  </div>`;
}

function appLimitCard(limit, index) {
  const off = !limit.enabled;
  const hasWifi = limit.wifiLimit > 0;
  const hasMobile = limit.mobileLimit > 0;
  const wifiPct = hasWifi ? Math.min(1, limit.wifiUsed / limit.wifiLimit) : 0;
  const mobilePct = hasMobile ? Math.min(1, limit.mobileUsed / limit.mobileLimit) : 0;
  const over = limit.over && limit.enabled && state.firewall;

  return `<div class="card r24 app-limit-card ${off ? "off" : ""}" data-action="edit-app-limit" data-index="${index}">
    <div class="app-limit-head">
      <div class="app-icon" style="background:${limit.color};opacity:${off ? 0.5 : 1}">${limit.initial}</div>
      <div class="app-limit-id">
        <div class="app-limit-name">${limit.name}</div>
        ${over ? `<span class="badge-reached ${state.firewall ? "badge-blocked" : ""}">${state.firewall ? "Blocked" : "Limit Reached"}</span>` : ""}
      </div>
      <button class="switch sm ${limit.enabled ? "on" : ""}" data-action="toggle-app-limit" data-index="${index}" role="switch" aria-checked="${limit.enabled}" aria-label="toggle"></button>
    </div>
    ${limit.enabled ? `
      ${hasWifi ? `<div class="limit-metric">
        <div class="limit-metric-head" style="color:var(--secondary)">${ico("wifi")}<span>Wi-Fi</span><span class="val">${formatBytes(limit.wifiUsed)} / ${formatBytes(limit.wifiLimit)}</span></div>
        <div class="limit-track"><i style="width:${wifiPct * 100}%;background:var(--secondary)"></i></div>
      </div>` : ""}
      ${hasMobile ? `<div class="limit-metric">
        <div class="limit-metric-head" style="color:var(--tertiary)">${ico("mobile")}<span>Mobile</span><span class="val">${formatBytes(limit.mobileUsed)} / ${formatBytes(limit.mobileLimit)}</span></div>
        <div class="limit-track"><i style="width:${mobilePct * 100}%;background:${mobilePct >= 1 ? "var(--error)" : "var(--tertiary)"}"></i></div>
      </div>` : ""}
    ` : ""}
  </div>`;
}

function renderLimits() {
  const plans = state.plans;
  return `<div class="stack" style="padding-top:6px">
    <div class="plan-head">
      <div class="title">System Plans</div>
      <button class="text-btn" data-action="add-plan">${ico("plus")}Add Plan</button>
    </div>
    ${plans.length ? plans.map((p, i) => planCard(p, i)).join("") : `<div class="placeholder-plan" data-action="add-plan">
      <div class="ph-ico">${ico("plus")}</div>
      <div class="ph-title">No system plans configured.</div>
      <div class="ph-sub">Set a device-wide data plan to stay in control.</div>
    </div>`}

    <div class="plan-head" style="margin-top:6px">
      <div class="title">App Limits</div>
      <button class="text-btn" data-action="add-app-limit">${ico("plus")}Add App Limit</button>
    </div>

    <div class="card r24 firewall-card ${state.firewall ? "on" : ""}">
      <div class="fw-ico">${ico("security")}</div>
      <div class="fw-text">
        <div class="fw-title">Firewall</div>
        <div class="fw-sub">Blocks internet access when limits are exceeded</div>
      </div>
      ${switchEl(state.firewall, "toggle-firewall", "sm")}
    </div>

    ${state.appLimits.length
      ? state.appLimits.map((l, i) => appLimitCard(l, i)).join("")
      : `<div class="placeholder-plan" data-action="add-app-limit">
          <div class="ph-ico">${ico("apps")}</div>
          <div class="ph-title">No Restricted Apps</div>
          <div class="ph-sub">Restrict specific applications from utilizing data in the background.</div>
        </div>`}
  </div>`;
}

/* ---------------- alerts ---------------- */

function alertIcon(a) {
  if (a.type === "APP_LIMIT") return a.initial;
  if (a.type === "DAILY_LIMIT" || a.type === "MONTHLY_LIMIT") return a.initial;
  return a.initial;
}

function alertCard(a) {
  const color =
    a.type === "HIGH_TRAFFIC" ? "var(--primary)" :
    a.type === "APP_LIMIT" || a.type === "DAILY_LIMIT" || a.type === "MONTHLY_LIMIT" ? "var(--error)" : "var(--secondary)";
  const icon = a.type === "HIGH_TRAFFIC" ? "bolt" : a.type === "MONTHLY_LIMIT" ? "calendar" : a.type === "DAILY_LIMIT" ? "history" : "block";
  return `<div class="card r16 alert-card" style="opacity:${a.muted ? 0.62 : 1}">
    <div class="alert-ico" style="background:color-mix(in srgb, ${color} 10%, transparent);color:${color}">
      ${ico(icon)}
    </div>
    <div class="alert-body">
      <div class="alert-name">${a.name}</div>
      <div class="alert-sub">${a.subtitle}</div>
    </div>
    <div class="alert-right">
      <div class="alert-value">${formatBytes(a.value)}</div>
      <div class="alert-time">${a.time}</div>
    </div>
  </div>`;
}

function renderAlerts() {
  const cat = state.alertCategory;
  const list = state.alerts.filter((a) => cat === "ALL" || a.type === cat);

  const pills = state.alertsFiltersOpen
    ? `<div class="pill-row">${ALERT_CATEGORIES.map(
        (c) => `<button class="pill ${cat === c.id ? "selected" : ""}" data-action="set-alert-category" data-value="${c.id}">${c.label}</button>`
      ).join("")}</div>`
    : `<div style="height:8px"></div>`;

  const emptyTitle =
    cat === "ALL" ? "No alerts recorded." :
    cat === "APP_LIMIT" ? "No app limit alerts recorded." :
    cat === "DAILY_LIMIT" ? "No daily limit alerts recorded." :
    cat === "MONTHLY_LIMIT" ? "No monthly limit alerts recorded." : "No high traffic alerts recorded.";

  const emptyIcon = cat === "APP_LIMIT" ? "block" : cat === "DAILY_LIMIT" ? "history" : cat === "MONTHLY_LIMIT" ? "calendar" : "bell";

  const body = list.length
    ? `<div class="stack" style="padding:0 0 110px">${list.map(alertCard).join("")}</div>`
    : `<div class="empty-state" style="padding-top:56px">
        <div class="avatar-ico" style="width:120px;height:120px;background:color-mix(in srgb, var(--surface-variant) 55%, transparent);color:color-mix(in srgb, var(--outline) 70%, transparent)">
          <div style="transform:scale(2.4)">${ico(emptyIcon)}</div>
        </div>
        <div style="font-size:22px;font-weight:900;margin-top:20px">${emptyTitle}</div>
        <div class="muted" style="font-size:13.5px;margin-top:6px">No alert history found.</div>
      </div>`;

  return `<div>${pills}${body}</div>`;
}

/* ---------------- settings ---------------- */

function settingsRow({ icon, title, sub, action, sw, danger, attrs = "" }) {
  return `<div class="settings-row" ${action ? `data-action="${action}"` : ""} ${attrs}>
    <div class="row-ico" style="${danger ? "background:color-mix(in srgb, var(--error) 12%, transparent);color:var(--error)" : ""}">${ico(icon)}</div>
    <div class="row-text">
      <div class="row-title">${title}</div>
      ${sub ? `<div class="row-sub">${sub}</div>` : ""}
    </div>
    ${sw || (action ? `<span class="row-chev">${ico("chevronRight")}</span>` : "")}
  </div>`;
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
  const notifContent = s.notificationContent === "Speed Only" ? "Speed Only" :
    s.notificationContent === "Daily Stats Only" ? "Daily Stats Only" : "Speed & Daily Stats";

  const general = settingsGroup("General", [
    settingsRow({
      icon: "data", title: "Enable Monitoring", sub: "Track network speed and data usage in real-time",
      action: "toggle-setting", sw: switchEl(s.monitoring, "toggle-setting", "sm"),
    }),
    settingsRow({
      icon: "clock", title: "Reset Time", sub: `Time of day to start a new tracking cycle (${s.resetTime})`,
      action: "dlg-reset-time",
    }),
    settingsRow({
      icon: "calendar", title: "Monthly Reset Day", sub: `Billing cycle resets on day ${s.resetDay} of the month`,
      action: "dlg-reset-day",
    }),
    settingsRow({
      icon: "speed", title: "Speed Unit", sub: s.speedUnit, action: "dlg-speed-unit",
    }),
  ], 0);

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
    }),
    settingsRow({ icon: "widgets", title: "Icon Size", sub: s.iconSize, action: "dlg-icon-size" }),
    settingsRow({ icon: "globe", title: "Language", sub: s.language, action: "dlg-language" })
  );
  const appearance = settingsGroup("Appearance", appearanceRows, 1);

  const notifications = settingsGroup("Notifications & Status Bar", [
    settingsRow({
      icon: "bell", title: "Show Notification", sub: "Display real-time speeds and usage in the notification area",
      action: "toggle-setting", sw: switchEl(s.showNotification, "toggle-setting", "sm"),
    }),
    settingsRow({ icon: "tune", title: "Notification Content", sub: notifContent, action: "dlg-notif-content" }),
    settingsRow({
      icon: "star", title: "High Priority", sub: "Keep the speed indicator visible at the top of your notifications",
      action: "toggle-setting", sw: switchEl(s.highPriority, "toggle-setting", "sm"),
    }),
    settingsRow({
      icon: "wifi", title: "Hide When Offline", sub: "Automatically hide the speed indicator when disconnected",
      action: "toggle-setting", sw: switchEl(s.hideOffline, "toggle-setting", "sm"),
    }),
  ], 2);

  const alertsGroup = settingsGroup("Alerts & Limits", [
    settingsRow({
      icon: "warning", title: "High Data Alerts", sub: "Get notified when apps consume excessive background data",
      action: "toggle-setting", sw: switchEl(s.highDataAlerts, "toggle-setting", "sm"),
    }),
    settingsRow({ icon: "speed", title: "Advanced Settings", sub: "Configure speed and duration limits for alerts", action: "dlg-traffic" }),
    settingsRow({
      icon: "security", title: "Firewall", sub: "Blocks internet access when limits are exceeded",
      action: "toggle-firewall", sw: switchEl(state.firewall, "toggle-firewall", "sm"),
    }),
  ], 3);

  const support = settingsGroup("Support & Feedback", [
    settingsRow({ icon: "star", title: "Rate ByteMonitor", sub: "Share your experience and help us improve", action: "dlg-rate" }),
    settingsRow({ icon: "share", title: "Share with Friends", sub: "Recommend ByteMonitor to others", action: "act-share" }),
    settingsRow({ icon: "help", title: "Help & Feedback", sub: "Get updates on Telegram or reach out via Email", action: "dlg-help" }),
    settingsRow({ icon: "apps", title: "More Apps", sub: "Explore other apps by the developer", action: "dlg-more-apps" }),
    settingsRow({ icon: "heart", title: "Donate", sub: "Contribute to keeping ByteMonitor ad-free and open source", action: "dlg-donate" }),
  ], 4);

  const about = settingsGroup("About", [
    settingsRow({ icon: "description", title: "Privacy Policy", action: "dlg-privacy" }),
    settingsRow({ icon: "description", title: "Terms & Conditions", action: "dlg-terms" }),
    settingsRow({ icon: "description", title: "Open Source Licenses", action: "dlg-licenses" }),
    settingsRow({ icon: "code", title: "Source Code", sub: "ByteMonitor is proudly open source", action: "act-source" }),
    settingsRow({
      icon: "update", title: "Auto Update Check", sub: "Look for new versions on startup",
      action: "toggle-setting", sw: switchEl(s.autoUpdate, "toggle-setting", "sm"),
    }),
    settingsRow({ icon: "sync", title: "Check for Updates", sub: "Ensure your app is running the latest version", action: "act-check-updates" }),
    settingsRow({ icon: "info", title: "Version", sub: "2.4.0 (42)", action: "dlg-version" }),
  ], 5);

  return `<div class="stack" style="gap:6px;padding-bottom:8px">
    ${general}${appearance}${notifications}${alertsGroup}${support}${about}
    <div class="version-block">
      <div class="logo"><img src="assets/icon.png" alt="ByteMonitor icon" /></div>
      <div class="v">ByteMonitor 2.4.0</div>
      <div class="c">Private by design · 100% offline</div>
    </div>
  </div>`;
}

/* ---------------- widgets route ---------------- */

function widgetPreview(w) {
  if (w.kind === "simple") {
    return `<div class="widget-preview"><div>
      <div class="wp-label">${w.label}</div>
      <div class="wp-value">${w.value}</div>
    </div></div>`;
  }
  if (w.kind === "ring") {
    return `<div class="widget-preview">
      <div class="ring" style="background:conic-gradient(#8ce0a8 0 ${w.ringPct}%, rgba(255,255,255,.18) ${w.ringPct}% 100%)"><div>${w.ringPct}%</div></div>
      <div>
        <div class="wp-label">${w.label}</div>
        <div class="wp-value">${w.value}</div>
      </div>
    </div>`;
  }
  if (w.kind === "speed") {
    return `<div class="widget-preview" style="flex-direction:column;align-items:stretch;gap:8px">
      <div style="display:flex;justify-content:space-between;align-items:center">
        <div class="wp-line">${ico("download")} 12.4 MB/s</div>
        <div class="wp-line">${ico("upload")} 3.8 MB/s</div>
      </div>
      <svg class="sparkline" viewBox="0 0 200 34" preserveAspectRatio="none">
        <polyline points="0,26 14,20 28,23 42,12 56,16 70,8 84,14 98,10 112,18 126,7 140,12 154,9 168,15 182,6 200,11"
          fill="none" stroke="#7ef0b0" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
        <polyline points="0,30 14,28 28,29 42,24 56,27 70,22 84,26 98,23 112,28 126,21 140,25 154,23 168,27 182,20 200,24"
          fill="none" stroke="#8fc6ff" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" opacity=".85"/>
      </svg>
    </div>`;
  }
  return `<div class="widget-preview" style="flex-direction:column;align-items:stretch;gap:8px">
    <div class="wp-label">${w.label}</div>
    <div class="wp-value" style="font-size:19px">${w.value}</div>
    <div style="height:6px;border-radius:999px;background:rgba(255,255,255,.22);overflow:hidden">
      <div style="height:100%;width:${w.pct}%;border-radius:999px;background:#fff"></div>
    </div>
  </div>`;
}

function renderWidgetsRoute() {
  const cards = WIDGETS.map((w) => `<div class="widget-card">
    <div class="widget-card-head">
      <div>
        <div class="wname">${w.title}</div>
        <div class="wsize">${w.size}</div>
      </div>
      <button class="add-widget-btn" data-action="add-widget" data-widget="${w.title}">Add</button>
    </div>
    ${widgetPreview(w)}
  </div>`).join("");

  return `<div class="route-topbar">
      ${iconBtn("arrowBack", "close-route", { title: "Navigate back" })}
      <div class="title">Homescreen widgets</div>
    </div>
    <main class="screen">
      <div class="stack">
        <div class="card r24 widget-desc-card">
          <div class="w-title">Customize &amp; Add Widgets</div>
          <div class="w-body">Toggle options below to customize all widget styles instantly. Click 'Add' on any card to pin that specific widget to your home screen launcher.</div>
        </div>
        <div class="section-label" style="padding-left:2px">WIDGET SETTINGS</div>
        <div class="card r24" style="overflow:hidden">
          ${settingsRow({
            icon: "update", title: "Update Interval",
            sub: "Frequency of background updates (when monitoring is disabled): 30 Minutes",
            action: "dlg-widget-interval",
          })}
        </div>
        <div class="section-label" style="padding-left:2px;color:var(--on-surface-variant)">AVAILABLE WIDGETS</div>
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
  { key: "notifications", title: "Notifications", desc: "Required to show live speed in the status bar.", icon: "bell" },
  { key: "battery", title: "Battery Optimization", desc: "Required to keep the speed monitor running in the background.", icon: "battery" },
];

function renderOnboarding() {
  const all = PERMISSIONS.every((p) => state.permissions[p.key]);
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
      <div class="ob-logo"><img src="assets/icon.png" alt="ByteMonitor icon" /></div>
      <div class="ob-title">Welcome to ByteMonitor</div>
      <div class="ob-desc">To provide accurate data tracking and live speed monitoring, we need a few permissions.</div>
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
    <div class="dialog-body">Pick the period to plot. The chart adapts its buckets automatically: up to 31 days is drawn per day, up to 120 days per week, and longer spans per month.</div>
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
  "dlg-reset-time": () => optionsDialog({
    title: "Set Reset Time",
    body: "Time of day to start a new tracking cycle.",
    options: ["12:00 AM", "03:00 AM", "06:00 AM", "12:00 PM", "06:00 PM", "09:00 PM"].map((t) => ({ label: t })),
    selected: ["12:00 AM", "03:00 AM", "06:00 AM", "12:00 PM", "06:00 PM", "09:00 PM"].indexOf(state.settings.resetTime),
    action: "pick-reset-time",
  }),
  "dlg-reset-day": () => optionsDialog({
    title: "Select Reset Day of Month",
    body: "All monthly data usage and limit notifications will start counting from this day of the month.",
    options: [1, 5, 10, 15, 20, 25, 28].map((d) => ({ label: `Day ${d}` })),
    selected: [1, 5, 10, 15, 20, 25, 28].indexOf(state.settings.resetDay),
    action: "pick-reset-day",
  }),
  "dlg-speed-unit": () => optionsDialog({
    title: "Select Speed Unit",
    options: [{ label: "Bytes per second (B/s)" }, { label: "Bits per second (bps)" }],
    selected: state.settings.speedUnit.includes("Bytes") ? 0 : 1,
    action: "pick-speed-unit",
  }),
  "dlg-icon-size": () => optionsDialog({
    title: "Icon Size",
    options: [{ label: "Small" }, { label: "Medium" }, { label: "Large" }],
    selected: ["Small", "Medium", "Large"].indexOf(state.settings.iconSize),
    action: "pick-icon-size",
  }),
  "dlg-language": () => optionsDialog({
    title: "Select Language",
    options: LANGUAGES.map((l) => ({ label: l })),
    selected: LANGUAGES.indexOf(state.settings.language),
    action: "pick-language",
  }),
  "dlg-notif-content": () => optionsDialog({
    title: "Notification Content",
    options: [{ label: "Speed Only" }, { label: "Daily Stats Only" }, { label: "Speed & Daily Stats" }],
    selected: ["Speed Only", "Daily Stats Only", "Speed & Daily Stats"].indexOf(state.settings.notificationContent),
    action: "pick-notif-content",
  }),
  "dlg-traffic": () => infoDialog("High Data Alert Settings",
    "Trigger Speed: 10 MB/s\nDuration Above Speed: 30 Secs\nTime Between Alerts: 15 Mins\nReset Speed: 2 MB/s\nDuration Below Reset Speed: 1 Min\n\nAlerts fire only while monitoring is enabled."),
  "dlg-privacy": () => infoDialog("Privacy Policy",
    "Effective Date: April 29, 2026\n\nByteMonitor monitors your device's network speeds and data usage (Wi-Fi and cellular) to help you stay in control of your internet. All monitoring, data usage calculations, and blocking actions are performed locally on your device. We do not collect, store, or transmit any personal data, including browsing history, network traffic content, IP address, or any personally identifiable information.\n\nRequired permissions\n• Usage Access — used to calculate download/upload speeds and track per-app usage.\n• Foreground Service — keeps monitoring running in the background.\n• VPN Service (local) — manages internet access for apps that exceed their limits. 100% local; traffic never leaves your device.\n\nContact: support.godbeast@gmail.com"),
  "dlg-terms": () => infoDialog("Terms and Conditions",
    "1. Acceptance of Terms\nBy using ByteMonitor, you agree to these terms. If you do not agree, please do not use the app.\n\n2. Service Disclaimer\nByteMonitor provides network statistics for informational purposes. Speed measurements and data usage calculations are estimates and may vary from your ISP's official billing records.\n\n3. Battery and Performance\nThis app runs a background service to monitor network traffic and may have a minor impact on battery life.\n\n4. Limitation of Liability\nWe are not responsible for any data overages, loss of data, or device issues resulting from the use of this application."),
  "dlg-licenses": () => infoDialog("Open Source Licenses",
    "• Jetpack Compose — Apache License 2.0\n• Kotlin Coroutines — Apache License 2.0\n• Android Jetpack (Room, DataStore, Lifecycle) — Apache License 2.0\n• Material Components for Android — Apache License 2.0\n• Kotlin Standard Library — Apache License 2.0\n\nThis software is provided \"as is\" without warranty of any kind."),
  "dlg-help": () => optionsDialog({
    title: "Help & Feedback",
    options: [
      { label: "Telegram", icon: "share" },
      { label: "Email", icon: "description" },
      { label: "Report Bug / Suggest Feature", icon: "code" },
    ],
    selected: -1,
    action: "pick-help",
    actions: `<button data-action="close-dialog">Close</button>`,
  }),
  "dlg-more-apps": () => optionsDialog({
    title: "More Apps",
    body: "Discover more tools crafted for productivity and customization.",
    options: [
      { label: "Mookup — mockup generator", icon: "star" },
      { label: "GlanceBar — notification widget", icon: "bolt" },
      { label: "Texpander — text expander", icon: "code" },
    ],
    selected: -1,
    action: "pick-more-apps",
    actions: `<button data-action="close-dialog">Close</button>`,
  }),
  "dlg-rate": () => openDialog(`<div class="dialog-title">Enjoying ByteMonitor?</div>
    <div class="dialog-body">If you find ByteMonitor helpful, please take a moment to rate us! It helps us improve and keep the app ad-free.</div>
    <div class="dialog-options">
      <button class="dialog-option" data-action="rate-now">${ico("star")}<span>Rate on Play Store</span></button>
      <button class="dialog-option" data-action="close-dialog">${ico("clock")}<span>Later</span></button>
      <button class="dialog-option" data-action="close-dialog">${ico("close")}<span>Never</span></button>
    </div>`),
  "dlg-donate": () => openDialog(`<div class="dialog-title">Support ByteMonitor</div>
    <div class="dialog-body">ByteMonitor is open source, ad-free and 100% private. Contributions keep it that way.</div>
    <div class="dialog-options">
      <button class="dialog-option" data-action="donate" data-amount="1.00">${ico("heart")}<span>Small Tip ($1.00)</span></button>
      <button class="dialog-option" data-action="donate" data-amount="2.50">${ico("heart")}<span>Project Supporter ($2.50)</span></button>
      <button class="dialog-option" data-action="donate" data-amount="6.00">${ico("heart")}<span>Project Patron ($6.00)</span></button>
    </div>
    <div class="dialog-actions"><button data-action="close-dialog">Done</button></div>`),
  "dlg-version": () => infoDialog("ByteMonitor",
    "Version 2.4.0 (42)\nAndroid 10+ · Kotlin · Jetpack Compose · Material 3\n\nPackage: com.godbeast.datamonitor\nLicensed under GPLv3."),
  "dlg-widget-interval": () => optionsDialog({
    title: "Select Update Interval",
    options: [{ label: "Manual Only / Disabled" }, { label: "15 Minutes" }, { label: "30 Minutes" }, { label: "1 Hour" }, { label: "3 Hours" }, { label: "6 Hours" }],
    selected: 2,
    action: "pick-widget-interval",
  }),
  "dlg-add-plan": () => {
    const available = AVAILABLE_PLAN_TYPES.filter((t) => !state.plans.some((p) => p.id === t.id));
    if (!available.length) {
      infoDialog("System Plans", "Every system plan is already configured. Open an existing plan to adjust its limit.");
      return;
    }
    optionsDialog({
      title: "Choose Limit Type",
      body: "Set a device-wide data plan to stay in control.",
      options: available.map((t) => ({ label: t.title, icon: t.icon })),
      selected: -1,
      action: "pick-plan",
      actions: `<button data-action="close-dialog">Cancel</button>`,
    });
    state.dialogPick = (i) => {
      const t = available[i];
      state.plans.push({
        id: t.id, title: t.title.replace(" Limit", ""), icon: t.icon, isWifi: t.isWifi,
        limit: t.limit, usage: t.usage, enabled: true, period: t.period, range: t.range,
      });
      closeDialog();
      render();
      toast(`${t.title} added`);
    };
  },
  "dlg-add-app-limit": () => {
    const pool = ["WhatsApp", "Telegram", "Google Maps", "Gmail", "Netflix", "UC Browser"];
    const existing = new Set(state.appLimits.map((l) => l.name));
    const available = pool.filter((n) => !existing.has(n));
    const colors = { WhatsApp: "#25D366", Telegram: "#229ED9", "Google Maps": "#EA4335", Gmail: "#EA4335", Netflix: "#E50914", "UC Browser": "#FF6A00" };
    if (!available.length) {
      infoDialog("App Limits", "All suggested apps already have a limit. Delete one to add it again.");
      return;
    }
    optionsDialog({
      title: "Select Application",
      body: "Add an application to start managing its data usage.",
      options: available.map((n) => ({ label: n, icon: "apps" })),
      selected: -1,
      action: "pick-app-limit",
      actions: `<button data-action="close-dialog">Cancel</button>`,
    });
    state.dialogPick = (i) => {
      const name = available[i];
      state.appLimits.push({
        name, initial: name[0], color: colors[name] || "#607D8B", enabled: true,
        wifiLimit: 500 * MB, wifiUsed: 120 * MB, mobileLimit: 250 * MB, mobileUsed: 40 * MB, over: false,
      });
      closeDialog();
      render();
      toast(`Limit added for ${name}`);
    };
  },
  "dlg-clear-history": () => confirmDialog({
    title: "Clear History",
    body: "Are you sure you want to permanently clear your alert history?",
    confirm: "Delete",
    danger: true,
    action: "confirm-clear-history",
  }),
  "dlg-delete-plan": () => {
    const plan = state.plans[state.dialogData];
    confirmDialog({
      title: "Delete Plan",
      body: `Are you sure you want to remove the limit for ${plan.title}?`,
      confirm: "Delete",
      danger: true,
      action: "confirm-delete-plan",
    });
  },
  "dlg-edit-app-limit": () => {
    const limit = state.appLimits[state.dialogData];
    openDialog(`<div class="dialog-title">Edit App Limit</div>
      <div class="dialog-body">${limit.name} · Wi-Fi ${formatBytes(limit.wifiUsed)} of ${formatBytes(limit.wifiLimit)} · Mobile ${formatBytes(limit.mobileUsed)} of ${formatBytes(limit.mobileLimit)}</div>
      <div class="dialog-options">
        <button class="dialog-option" data-action="toggle-app-limit-dialog">${ico(limit.enabled ? "close" : "check")}<span>${limit.enabled ? "Disable limit" : "Enable limit"}</span></button>
        <button class="dialog-option" data-action="delete-app-limit">${ico("trash")}<span>Remove limit</span></button>
      </div>
      <div class="dialog-actions"><button data-action="close-dialog">Cancel</button></div>`);
  },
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
    case "limits": return renderLimits();
    case "alerts": return renderAlerts();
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

  // alerts FAB needs a fresh host after rendering the screen
  if (state.tab === "alerts" && state.route === null && state.onboardingDone) {
    renderAlertsFab();
  }

  if (!state.lastKey || state.lastKey !== key) {
    $("#screen").classList.remove("screen-enter");
    void $("#screen").offsetWidth;
    $("#screen").classList.add("screen-enter");
  }

  const saved = state.scrollPos[key] || 0;
  requestAnimationFrame(() => { if (scroller) scroller.scrollTop = saved; });

  renderOverlay();
  state.lastKey = key;
}

function renderAlertsFab() {
  if (!state.alerts.length) return;
  $("#fabHost").innerHTML = `<button class="fab" data-action="clear-history" aria-label="Clear History">${ico("trash")}</button>`;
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
  host.innerHTML = state.route === "widgets" ? renderWidgetsRoute() : state.route === "system" ? renderSystemRoute() : "";

  if (state.route === "system") {
    $("#topbar").style.visibility = "hidden";
    $("#bottomnav").style.visibility = "hidden";
  }
}

/* ---------------- actions ---------------- */

function persist() {
  try {
    localStorage.setItem("bytemonitor.preview.onboarding", state.onboardingDone ? "1" : "0");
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
      state.usage.filtersOpen = true;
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
    case "toggle-usage-filters":
      state.usage.filtersOpen = !state.usage.filtersOpen;
      render();
      break;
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

    /* plans */
    case "toggle-plan": {
      const p = state.plans[idx];
      p.enabled = !p.enabled;
      render();
      break;
    }
    case "delete-plan": {
      state.dialogData = idx;
      DIALOGS["dlg-delete-plan"]();
      break;
    }
    case "confirm-delete-plan": {
      state.plans.splice(state.dialogData, 1);
      closeDialog();
      render();
      toast("Plan removed");
      break;
    }
    case "edit-plan":
      toast("Plan editor is part of the native app");
      break;
    case "add-plan":
      DIALOGS["dlg-add-plan"]();
      break;
    case "add-app-limit":
      DIALOGS["dlg-add-app-limit"]();
      break;
    case "pick-plan":
    case "pick-app-limit":
      if (state.dialogPick) state.dialogPick(Number(el.dataset.index));
      break;
    case "toggle-app-limit": {
      const l = state.appLimits[idx];
      l.enabled = !l.enabled;
      render();
      break;
    }
    case "edit-app-limit":
      state.dialogData = idx;
      DIALOGS["dlg-edit-app-limit"]();
      break;
    case "toggle-app-limit-dialog": {
      const l = state.appLimits[state.dialogData];
      l.enabled = !l.enabled;
      closeDialog();
      render();
      break;
    }
    case "delete-app-limit": {
      state.appLimits.splice(state.dialogData, 1);
      closeDialog();
      render();
      toast("App limit removed");
      break;
    }
    case "toggle-firewall":
      state.firewall = !state.firewall;
      render();
      toast(state.firewall ? "Firewall enabled" : "Firewall disabled");
      break;

    /* alerts */
    case "toggle-alert-filters":
      state.alertsFiltersOpen = !state.alertsFiltersOpen;
      render();
      break;
    case "set-alert-category":
      state.alertCategory = el.dataset.value;
      render();
      break;
    case "clear-history":
      DIALOGS["dlg-clear-history"]();
      break;
    case "confirm-clear-history":
      state.alerts = [];
      closeDialog();
      render();
      toast("Alert history cleared");
      break;

    /* settings */
    case "toggle-setting": {
      const row = el.closest(".settings-row");
      const title = row ? row.querySelector(".row-title").textContent : "";
      if (title.includes("Monitoring")) state.settings.monitoring = !state.settings.monitoring;
      else if (title.includes("Material You")) state.materialYou = !state.materialYou;
      else if (title.includes("Amoled")) state.amoled = !state.amoled;
      else if (title.includes("Show Notification")) state.settings.showNotification = !state.settings.showNotification;
      else if (title.includes("High Priority")) state.settings.highPriority = !state.settings.highPriority;
      else if (title.includes("Hide When Offline")) state.settings.hideOffline = !state.settings.hideOffline;
      else if (title.includes("High Data Alerts")) state.settings.highDataAlerts = !state.settings.highDataAlerts;
      else if (title.includes("Auto Update")) state.settings.autoUpdate = !state.settings.autoUpdate;
      render();
      break;
    }

    /* settings dialogs */
    case "dlg-theme": case "dlg-accent": case "dlg-reset-time": case "dlg-reset-day":
    case "dlg-speed-unit": case "dlg-icon-size": case "dlg-language": case "dlg-notif-content":
    case "dlg-traffic": case "dlg-privacy": case "dlg-terms": case "dlg-licenses":
    case "dlg-help": case "dlg-more-apps": case "dlg-rate": case "dlg-donate":
    case "dlg-version": case "dlg-widget-interval":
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
    case "pick-reset-time": {
      const times = ["12:00 AM", "03:00 AM", "06:00 AM", "12:00 PM", "06:00 PM", "09:00 PM"];
      state.settings.resetTime = times[Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    }
    case "pick-reset-day": {
      const days = [1, 5, 10, 15, 20, 25, 28];
      state.settings.resetDay = days[Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    }
    case "pick-speed-unit":
      state.settings.speedUnit = Number(el.dataset.index) === 0 ? "Bytes per second (B/s)" : "Bits per second (bps)";
      closeDialog();
      render();
      break;
    case "pick-icon-size":
      state.settings.iconSize = ["Small", "Medium", "Large"][Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    case "pick-language":
      state.settings.language = LANGUAGES[Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    case "pick-notif-content":
      state.settings.notificationContent = ["Speed Only", "Daily Stats Only", "Speed & Daily Stats"][Number(el.dataset.index)];
      closeDialog();
      render();
      break;
    case "pick-help":
      closeDialog();
      toast(Number(el.dataset.index) === 0 ? "Opening Telegram…" : Number(el.dataset.index) === 1 ? "Opening email composer…" : "Opening GitHub Issues…");
      break;
    case "pick-more-apps":
      closeDialog();
      toast("Opening developer's apps…");
      break;
    case "pick-widget-interval":
      closeDialog();
      toast("Widget update interval updated");
      break;
    case "rate-now":
      closeDialog();
      toast("Thanks for the rating!");
      break;
    case "donate":
      closeDialog();
      toast("Thank you for supporting ByteMonitor!");
      break;
    case "close-dialog":
      closeDialog();
      break;

    /* misc actions */
    case "act-share":
      toast("Share via…");
      break;
    case "act-source":
      toast("github.com/G0DBeasT/bytemonitor");
      break;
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
    case "add-widget":
      toast("Widget pinned to home screen");
      break;

    case "toast-action":
      if (state.toastAction) state.toastAction();
      $("#toastHost").innerHTML = "";
      break;
  }
}

/* ---------------- wiring ---------------- */

document.addEventListener("click", (e) => {
  const el = e.target.closest("[data-action]");
  if (!el) return;
  const action = el.dataset.action;
  if (!action) return;

  // Switches / icon buttons nested inside clickable rows must not double-fire.
  if (el.matches(".switch, .icon-btn, .perm-btn, .text-btn, .dialog-option, .swatch")) {
    e.stopPropagation();
  }

  if (action === "toast-action") {
    handleAction(action, el);
    return;
  }

  handleAction(action, el);
});

$("#scrim").addEventListener("click", closeDialog);

/* Horizontal swipe on the chart walks to the previous / next period. */
(function chartSwipe() {
  let start = null;
  const scroller = $("#screen");
  if (!scroller) return;

  const down = (e) => {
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

/* boot */
(function boot() {
  try {
    if (localStorage.getItem("bytemonitor.preview.onboarding") === "1") state.onboardingDone = true;
  } catch (e) { /* ignore */ }

  $("#chromeThemeIco").innerHTML = ico("sun");
  $("#chromeRestartIco").innerHTML = ico("refresh");
  $("#chromeGitIco").innerHTML = ico("github");

  THEME_MEDIA.addEventListener?.("change", () => {
    if (state.themeMode === "system") render();
  });

  render();
})();
