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
  usage: {
    timeFilter: "day",
    networkFilter: "all",
    offset: 0,
    expanded: null,
    timeMenu: false,
    networkMenu: false,
    filtersOpen: true,
  },
  settings: {
    language: "System Default",
    autoUpdate: true,
  },
  dialogPick: null,
  dialogData: 0,
  /* Launcher size picked per widget; defaults come from WIDGETS. */
  widgetSizes: {},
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
  if (state.tab === "usage") {
    actions = iconBtn("filter", "toggle-usage-filters", {
      cls: state.usage.filtersOpen ? "is-on" : "",
      title: "Toggle Filters",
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
  // Selected state is carried by the filled block only — no leading checkmark.
  const menu = state.chart.menuOpen
    ? `<div class="dropdown range-menu">${CHART_RANGES.map(
        (r) => `<button class="${state.chart.range === r.id ? "selected" : ""}" data-action="set-chart-range" data-range="${r.id}" aria-pressed="${state.chart.range === r.id}">
          <span>${r.label}</span>
        </button>`
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip filter-chip--range ${state.chart.menuOpen ? "open" : ""}" data-action="toggle-chart-menu" aria-haspopup="menu" aria-expanded="${state.chart.menuOpen}" aria-label="Change chart period">
      <span>${chartRangeLabel()}</span>
    </button>
    ${menu}
  </div>`;
}

function networkFilterSelector() {
  const menu = state.chart.networkMenu
    ? `<div class="dropdown range-menu right">${NETWORK_FILTERS.map(
        (f) => `<button class="${state.chartMetric === f.id ? "selected" : ""}" data-action="set-chart-metric" data-metric="${f.id}" aria-pressed="${state.chartMetric === f.id}">
          <span>${f.label}</span>
        </button>`
      ).join("")}</div>`
    : "";

  return `<div class="filter-chip-wrap">
    <button class="filter-chip filter-chip--network ${state.chart.networkMenu ? "open" : ""}" data-action="toggle-chart-network" aria-haspopup="menu" aria-expanded="${state.chart.networkMenu}" aria-label="Change network filter">
      <span>${networkFilterLabel()}</span>
    </button>
    ${menu}
  </div>`;
}

function metricColor() {
  return state.chartMetric === "wifi" ? "var(--secondary)" : state.chartMetric === "mobile" ? "var(--tertiary)" : "var(--primary)";
}

/* Thin pill bars, dotted baseline, sparse axis — GlassWire-like.
   Bars and their axis label share one column, so the two can never drift
   apart however many slots a period draws. */
function buildChart() {
  const series = chartSeries(state.chart.range, state.chart.customStart, state.chart.customEnd, state.chart.offset);
  const ceiling = chartCeiling(state.chart.range, series.values);
  const metric = state.chartMetric;
  const color = metricColor();
  const isCustom = state.chart.range === "CUSTOM";

  const raws = series.values.map((v) =>
    metric === "combined" ? v.mobile + v.wifi : metric === "wifi" ? v.wifi : v.mobile
  );
  const isEmpty = raws.every((v) => v < 1);
  const count = series.labels.length;
  // Custom ranges size their bars from the day count instead of a bucket class.
  const barSize = isCustom
    ? (series.scrollable ? "custom-scroll" : "custom-fit")
    : count <= 7 ? "wide" : count <= 12 ? "mid" : count <= 16 ? "slim" : "thin";
  const selected = state.chart.selected;

  const bars = series.labels.map((label, i) => {
    const raw = raws[i] || 0;
    const ratio = ceiling > 0 ? Math.min(1, raw / ceiling) : 0;
    // A visible stub for tiny buckets, like the reference screenshot.
    const visual = raw > 0 ? Math.max(0.045, Math.pow(ratio, 0.7)) : 0;
    const isSelected = i === selected;
    const isCurrent = i === series.highlightIndex;
    const dim = selected >= 0 && !isSelected;
    const axisLabel = series.axis[i] || "";
    const monthLabel = isCustom && series.axisStarts[i] && axisLabel;
    return `<div class="chart-col ${isSelected ? "selected" : ""} ${isCurrent ? "current" : ""} ${dim ? "dim" : ""}"
        data-action="select-bar" data-index="${i}" title="${label} · ${formatBytes(raw)}">
      <div class="bar-area">
        <div class="bar" style="height:${Math.round(visual * 100)}%;--bar-color:${isSelected ? "var(--secondary)" : color}"></div>
      </div>
      <div class="col-label${monthLabel ? " month" : ""}">${axisLabel ? `<span>${axisLabel}</span>` : ""}</div>
    </div>`;
  }).join("");

  // A custom range scrubs by scrolling, so it has no ‹ › period steppers.
  const titleBlock = `<div class="period-title">
        <span class="period-name">${series.title}</span>
        <span class="period-sub">${series.subtitle}</span>
      </div>`;
  const nav = isCustom
    ? `<div class="period-nav bare">${titleBlock}</div>`
    : `<div class="period-nav">
      <button class="period-arrow" data-action="chart-prev" ${series.canBack ? "" : "disabled"} aria-label="Previous period">${ico("chevronLeft")}</button>
      ${titleBlock}
      <button class="period-arrow" data-action="chart-next" ${series.canForward ? "" : "disabled"} aria-label="Next period">${ico("chevronRight")}</button>
    </div>`;

  return `<section class="card chart-card">
    <div class="home-filters">
      ${chartRangeSelector()}
      ${networkFilterSelector()}
    </div>
    ${nav}
    <div class="chart-swipe"${series.scrollable ? ' data-scroll="1"' : ""}>
      <div class="chart-max">${formatBytes(ceiling)}</div>
      <div class="chart-plot">
        <div class="chart-viewport${series.scrollable ? " scrollable" : ""}">
          <div class="chart-bars ${barSize}">${bars}</div>
          ${isEmpty ? `<div class="chart-empty">${ico("chart")}<span>No data usage recorded</span></div>` : ""}
        </div>
        <div class="chart-baseline"></div>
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
  const netLabels = { all: "Both", mobile: "Mobile", wifi: "Wi-Fi" };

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

function settingsGroup(label, rows) {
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
    }),
    settingsRow({ icon: "globe", title: "Language", sub: s.language, action: "dlg-language" })
  );
  const appearance = settingsGroup("Appearance", appearanceRows);

  const widgets = settingsGroup("Home Widget", [
    settingsRow({
      icon: "widgets", title: "Homescreen widgets",
      sub: "Add usage widgets to your launcher", action: "open-widgets",
    }),
  ]);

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
  ]);

  return `<div class="stack" style="gap:6px;padding-bottom:8px">
    ${appearance}${widgets}${about}
    <div class="version-block">
      <div class="logo"><img src="assets/icon.png" alt="ByteMonitor icon" /></div>
      <div class="v">ByteMonitor 2.4.0</div>
      <div class="c">Private by design · 100% offline</div>
    </div>
  </div>`;
}

/* ---------------- widgets route ---------------- */

/* Daily usage as a real graph: one bar per hour of today, future hours empty.
   `size` is the launcher cell size the user picked, and drives how much of the
   widget is drawn — a 2×2 drops the axis, a 4×4 adds a peak readout. */
function widgetDayGraph(w, size) {
  const compact = size === "2x2";
  const series = chartSeries("TODAY", null, null, 0);
  const vals = series.values.map((v) => v.mobile + v.wifi);
  const max = Math.max(...vals, 1);
  const total = vals.reduce((a, b) => a + b, 0);
  const peak = vals.indexOf(max);
  const bars = vals.map((v, i) => {
    const h = v > 0 ? Math.max(6, Math.round((v / max) * 100)) : 0;
    return `<i class="${v > 0 ? "" : "empty"}" style="height:${h}%" title="${series.labels[i]} · ${formatBytes(v)}"></i>`;
  }).join("");

  return `<div class="widget-preview wg size-${size}">
    <div class="wg-head">
      <span class="wp-label">${w.label}</span>
      <span class="wg-total">${formatBytes(total)}</span>
    </div>
    <div class="wg-bars">${bars}</div>
    ${compact ? "" : `<div class="wg-axis"><span>12a</span><span>6a</span><span>12p</span><span>6p</span><span>11p</span></div>`}
    ${size === "4x4" ? `<div class="wg-foot">Peak ${series.labels[peak]} · ${formatBytes(max)}</div>` : ""}
  </div>`;
}

/* Shades are ranked against the month itself, the way GitHub ranks
   contributions: each day with data is placed on the ramp by how it compares
   with the other days. Scaling by "value / month max" instead collapses a young
   month onto a single shade — with two days of 822 MB and 926 MB both landed on
   the darkest step — so the ramp looked broken until the month filled up.
   Days with identical usage deliberately share a shade. */
function heatLevels(vals) {
  const levels = vals.map(() => 0);
  const active = vals.map((v, i) => i).filter((i) => vals[i] > 0);
  const n = active.length;
  if (!n) return levels;
  if (n === 1) {
    // One day of data: it is the busiest day by definition.
    levels[active[0]] = 4;
    return levels;
  }

  // Two significant digits before ranking, so two days a megabyte apart share a
  // shade instead of inventing a difference the grid cannot honestly show.
  const key = vals.map((v) => (v > 0 ? Number(v.toPrecision(2)) : 0));
  const order = [...active].sort((a, b) => key[a] - key[b]);
  let i = 0;
  while (i < n) {
    let j = i;
    while (j + 1 < n && key[order[j + 1]] === key[order[i]]) j++;
    const rank = ((i + j) / 2) / (n - 1);
    const level = 1 + Math.min(3, Math.floor(rank * 3.999));
    for (let k = i; k <= j; k++) levels[order[k]] = level;
    i = j + 1;
  }
  return levels;
}

/* Month as a contribution grid: one square per day, darker/brighter in the
   accent colour as that day's usage grows. A 2×2 keeps only the squares. */
function widgetHeatmap(w, size) {
  const compact = size === "2x2";
  const series = chartSeries("MONTH", null, null, 0);
  const vals = series.values.map((v) => v.mobile + v.wifi);
  const max = Math.max(...vals, 1);
  const total = vals.reduce((a, b) => a + b, 0);
  const peak = vals.indexOf(max);
  const now = new Date();
  const midnight = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const first = series.dates[0];

  // Squares line up under their weekday, so day 1 sits in the right column.
  const levels = heatLevels(vals);
  const cells = [];
  for (let i = 0; i < first.getDay(); i++) cells.push('<span class="hm-cell blank"></span>');
  series.dates.forEach((d, i) => {
    const v = vals[i];
    const future = d.getTime() > midnight.getTime();
    const stamp = d.toLocaleDateString("en-US", { day: "numeric", month: "short" });
    cells.push(`<span class="hm-cell l${levels[i]}${future ? " future" : ""}" title="${stamp} · ${formatBytes(v)}"></span>`);
  });

  const peakDate = series.dates[peak].toLocaleDateString("en-US", { day: "numeric", month: "short" });

  return `<div class="widget-preview hm size-${size}">
    <div class="hm-head">
      <div class="hm-figures">
        <span class="wp-label">${w.label}</span>
        <span class="hm-total">${formatBytes(total)}</span>
      </div>
      ${compact ? "" : `<span class="hm-month">${first.toLocaleDateString("en-US", { month: "long", year: "numeric" })}</span>`}
    </div>
    <div class="hm-grid">${cells.join("")}</div>
    ${compact ? "" : `<div class="hm-legend"><span>Less</span><i class="l0"></i><i class="l1"></i><i class="l2"></i><i class="l3"></i><i class="l4"></i><span>More</span></div>`}
    ${size === "4x4" ? `<div class="hm-foot">Busiest ${peakDate} · ${formatBytes(max)}</div>` : ""}
  </div>`;
}

function widgetPreview(w, size) {
  if (w.kind === "day-graph") return widgetDayGraph(w, size);
  return widgetHeatmap(w, size);
}

function renderWidgetsRoute() {
  const cards = WIDGETS.map((w) => {
    const size = w.defaultSize ? (state.widgetSizes[w.id] || w.defaultSize) : null;
    const sizeLabel = w.defaultSize
      ? `${size.replace("x", "×")} · ${w.kindLabel}`
      : w.fixedSize;
    const picker = w.defaultSize
      ? `<div class="widget-sizes" role="group" aria-label="${w.title} size">${WIDGET_SIZES.map(
          (sz) => `<button class="ws-chip ${sz.id === size ? "selected" : ""}"
            data-action="set-widget-size" data-widget="${w.id}" data-size="${sz.id}"
            aria-pressed="${sz.id === size}"><b>${sz.label}</b><i>${sz.hint}</i></button>`
        ).join("")}</div>`
      : "";

    return `<div class="widget-card">
      <div class="widget-card-head">
        <div>
          <div class="wname">${w.title}</div>
          <div class="wsize">${sizeLabel}</div>
        </div>
        <button class="add-widget-btn" data-action="add-widget" data-widget="${w.title}">Add</button>
      </div>
      ${picker}
      ${widgetPreview(w, size)}
    </div>`;
  }).join("");

  return `<div class="route-topbar">
      ${iconBtn("arrowBack", "close-route", { title: "Navigate back" })}
      <div class="title">Homescreen widgets</div>
    </div>
    <main class="screen">
      <div class="stack">
        <div class="section-label" style="padding-left:2px">WIDGET SETTINGS</div>
        <div class="card r24" style="overflow:hidden">
          ${settingsRow({
            icon: "update", title: "Update Interval",
            sub: "How often the widgets refresh: 30 Minutes",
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
  { key: "notifications", title: "Notifications", desc: "Required to show the ongoing usage notification.", icon: "bell" },
  { key: "battery", title: "Battery Optimization", desc: "Required to keep usage monitoring running in the background.", icon: "battery" },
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
    <div class="dialog-body">Pick the period to plot. Every day gets its own bar: up to four months fits on one screen, and anything longer stays daily and scrolls sideways.</div>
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
  "dlg-language": () => optionsDialog({
    title: "Select Language",
    options: LANGUAGES.map((l) => ({ label: l })),
    selected: LANGUAGES.indexOf(state.settings.language),
    action: "pick-language",
  }),
  "dlg-privacy": () => infoDialog("Privacy Policy",
    "Effective Date: April 29, 2026\n\nByteMonitor monitors your device's data usage (Wi-Fi and cellular) to help you stay in control of your internet. All monitoring and data usage calculations are performed locally on your device. We do not collect, store, or transmit any personal data, including browsing history, network traffic content, IP address, or any personally identifiable information.\n\nRequired permissions\n• Usage Access — used to track per-app and total data usage.\n• Foreground Service — keeps monitoring running in the background."),
  "dlg-terms": () => infoDialog("Terms and Conditions",
    "1. Acceptance of Terms\nBy using ByteMonitor, you agree to these terms. If you do not agree, please do not use the app.\n\n2. Service Disclaimer\nByteMonitor provides network statistics for informational purposes. Data usage calculations are estimates and may vary from your ISP's official billing records.\n\n3. Battery and Performance\nThis app runs a background service to monitor network traffic and may have a minor impact on battery life.\n\n4. Limitation of Liability\nWe are not responsible for any data overages, loss of data, or device issues resulting from the use of this application."),
  "dlg-licenses": () => infoDialog("Open Source Licenses",
    "• Jetpack Compose — Apache License 2.0\n• Kotlin Coroutines — Apache License 2.0\n• Android Jetpack (DataStore, Lifecycle) — Apache License 2.0\n• Material Components for Android — Apache License 2.0\n• Kotlin Standard Library — Apache License 2.0\n\nThis software is provided \"as is\" without warranty of any kind."),
  "dlg-version": () => infoDialog("ByteMonitor",
    "Version 2.4.0 (42)\nAndroid 10+ · Kotlin · Jetpack Compose · Material 3\n\nPackage: com.godbeast.datamonitor\nLicensed under GPLv3."),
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

/* Identifies "which chart is on screen", so scrolling isn't reset needlessly. */
let lastChartSig = null;
function chartSignature() {
  const c = state.chart;
  return `${c.range}|${c.customStart || ""}|${c.customEnd || ""}|${state.chartMetric}|${c.offset}`;
}

function render() {
  applyTheme();

  const scroller = $("#screen");
  const key = state.route || (state.onboardingDone ? state.tab : "onboarding");
  if (state.lastKey) state.scrollPos[state.lastKey] = scroller ? scroller.scrollTop : 0;

  // A scrollable custom chart keeps its place when only the selection changes,
  // and parks at the most recent day whenever the range itself changes.
  const sig = chartSignature();
  const vpBefore = $(".chart-viewport.scrollable");
  const prevChartScroll = vpBefore && sig === lastChartSig ? vpBefore.scrollLeft : null;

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
  requestAnimationFrame(() => {
    if (scroller) scroller.scrollTop = saved;
    const vp = $(".chart-viewport.scrollable");
    if (vp) vp.scrollLeft = prevChartScroll === null ? vp.scrollWidth : prevChartScroll;
    lastChartSig = sig;
  });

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
    case "dlg-language": case "dlg-traffic": case "dlg-privacy": case "dlg-terms": case "dlg-licenses":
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
    case "pick-language":
      state.settings.language = LANGUAGES[Number(el.dataset.index)];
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
    case "act-source":
      toast("github.com/G0DBeasT/bytemonitor");
      break;
    case "act-check-updates":
      toast("Checking for updates…");
      setTimeout(() => toast("ByteMonitor is up to date!"), 1200);
      break;

    /* routes */
    case "set-widget-size":
      state.widgetSizes[el.dataset.widget] = el.dataset.size;
      render();
      break;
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
  if (el.matches(".switch, .icon-btn, .perm-btn, .dialog-option, .swatch")) {
    e.stopPropagation();
  }

  if (action === "toast-action") {
    handleAction(action, el);
    return;
  }

  handleAction(action, el);
});

/* ---------------- dropdown dismissal ---------------- */

function anyMenuOpen() {
  return !!(state.chart.menuOpen || state.chart.networkMenu ||
            state.usage.timeMenu || state.usage.networkMenu);
}

/* Clears every open dropdown and reports whether anything was actually open. */
function closeAllMenus() {
  const wasOpen = anyMenuOpen();
  state.chart.menuOpen = false;
  state.chart.networkMenu = false;
  state.usage.timeMenu = false;
  state.usage.networkMenu = false;
  return wasOpen;
}

/* A tap anywhere outside an open dropdown closes it. Registered after the
   action handler so selecting a row still runs its own action first; the chip
   wrappers are excluded so the toggle keeps working instead of closing and
   immediately reopening. */
document.addEventListener("click", (e) => {
  if (!anyMenuOpen()) return;
  if (e.target.closest && e.target.closest(".filter-chip-wrap, .chip-wrap")) return;
  if (closeAllMenus()) render();
});

document.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  if (closeAllMenus()) render();
});

$("#scrim").addEventListener("click", closeDialog);

/* Horizontal swipe on the chart walks to the previous / next period. */
(function chartSwipe() {
  let start = null;
  const scroller = $("#screen");
  if (!scroller) return;

  const down = (e) => {
    const zone = e.target.closest && e.target.closest(".chart-swipe");
    // A scrollable custom chart owns horizontal drags — don't steal them.
    if (!zone || zone.dataset.scroll === "1") { start = null; return; }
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
