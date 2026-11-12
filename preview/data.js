/* Mock data for the ByteMonitor UI preview.
   Values mirror a typical "heavy Wi-Fi day" so every widget has something to show. */

const KB = 1024;
const MB = 1024 * KB;
const GB = 1024 * MB;

const UNITS = ["B", "KB", "MB", "GB", "TB"];

function splitBytes(bytes) {
  let value = Math.abs(bytes);
  let unit = 0;
  while (value >= 1024 && unit < UNITS.length - 1) {
    value /= 1024;
    unit++;
  }
  const decimals = unit === 0 ? 0 : value >= 100 ? 0 : value >= 10 ? 1 : 2;
  return { value: Number(value.toFixed(decimals)), unit: UNITS[unit] };
}

function formatBytes(bytes) {
  if (!bytes || bytes < 1) return "0 B";
  const { value, unit } = splitBytes(bytes);
  return value + " " + unit;
}

function formatBytesParts(bytes) {
  if (!bytes || bytes < 1) return { value: "0", unit: "B" };
  const { value, unit } = splitBytes(bytes);
  return { value: String(value), unit };
}

/* ---------- Home ---------- */

const HOME = {
  today: {
    total: 1344.5 * MB,
    down: 1183.0 * MB,
    up: 161.5 * MB,
    wifi: 1022.4 * MB,
    mobile: 322.1 * MB,
  },
  month: {
    total: 47.8 * GB,
    wifi: 31.2 * GB,
    mobile: 16.6 * GB,
  },
};

/* Last 7 days ending today, in bytes (total / wifi / mobile) */
function buildWeek() {
  const totalsMB = [920, 1420, 1180, 760, 1030, 1640, 1344.5];
  const wifiShare = [0.78, 0.86, 0.91, 0.62, 0.8, 0.88, 0.78];
  const now = new Date();
  const days = [];
  for (let i = 0; i < 7; i++) {
    const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - (6 - i));
    const total = totalsMB[i] * MB;
    const wifi = total * wifiShare[i];
    days.push({
      date: d,
      label:
        i === 6
          ? "Today"
          : d.toLocaleDateString("en-US", { weekday: "short" }),
      total,
      wifi,
      mobile: total - wifi,
      isToday: i === 6,
    });
  }
  return days;
}

const WEEK = buildWeek();

function weekYAxis(metric) {
  const max = Math.max(...WEEK.map((d) => (metric === "combined" ? d.total : metric === "wifi" ? d.wifi : d.mobile)));
  const nice = niceCeil(max);
  const labels = [];
  for (let i = 4; i >= 0; i--) labels.push(formatBytes((nice / 4) * i));
  return { max: nice, labels };
}

function niceCeil(bytes) {
  const steps = [50 * MB, 100 * MB, 250 * MB, 500 * MB, 1 * GB, 2 * GB, 5 * GB, 10 * GB, 25 * GB, 50 * GB, 100 * GB];
  for (const s of steps) if (bytes <= s) return s;
  return Math.ceil(bytes / (100 * GB)) * 100 * GB;
}

/* ---------- App usage ---------- */

const APPS = [
  {
    name: "Instagram", initial: "I", color: "#E1306C",
    total: 412.4 * MB, down: 356.2 * MB, up: 56.2 * MB, wifi: 298.1 * MB, mobile: 114.3 * MB,
  },
  {
    name: "YouTube", initial: "Y", color: "#FF0033",
    total: 286.1 * MB, down: 268.9 * MB, up: 17.2 * MB, wifi: 231.4 * MB, mobile: 54.7 * MB,
  },
  {
    name: "Chrome", initial: "C", color: "#4285F4",
    total: 168.9 * MB, down: 149.3 * MB, up: 19.6 * MB, wifi: 122.6 * MB, mobile: 46.3 * MB,
  },
  {
    name: "WhatsApp", initial: "W", color: "#25D366",
    total: 132.7 * MB, down: 108.4 * MB, up: 24.3 * MB, wifi: 96.8 * MB, mobile: 35.9 * MB,
  },
  {
    name: "Spotify", initial: "S", color: "#1DB954",
    total: 96.4 * MB, down: 94.1 * MB, up: 2.3 * MB, wifi: 88.2 * MB, mobile: 8.2 * MB,
  },
  {
    name: "Telegram", initial: "T", color: "#229ED9",
    total: 74.2 * MB, down: 58.6 * MB, up: 15.6 * MB, wifi: 61.3 * MB, mobile: 12.9 * MB,
  },
  {
    name: "Google Play Store", initial: "P", color: "#34A853",
    total: 51.8 * MB, down: 49.2 * MB, up: 2.6 * MB, wifi: 48.9 * MB, mobile: 2.9 * MB,
  },
  {
    name: "Google Maps", initial: "M", color: "#EA4335",
    total: 38.5 * MB, down: 31.2 * MB, up: 7.3 * MB, wifi: 12.4 * MB, mobile: 26.1 * MB,
  },
  {
    name: "Gmail", initial: "G", color: "#EA4335",
    total: 22.3 * MB, down: 18.4 * MB, up: 3.9 * MB, wifi: 18.1 * MB, mobile: 4.2 * MB,
  },
  {
    name: "Tethering & Hotspot", initial: "T", color: "#00897B",
    total: 14.2 * MB, down: 12.1 * MB, up: 2.1 * MB, wifi: 0, mobile: 14.2 * MB,
  },
  {
    name: "Removed", initial: "R", color: "#78909C",
    total: 3.1 * MB, down: 2.4 * MB, up: 0.7 * MB, wifi: 2.8 * MB, mobile: 0.3 * MB,
  },
  {
    name: "Android System", initial: "A", color: "#3DDC84",
    total: 24.6 * MB, down: 19.8 * MB, up: 4.8 * MB, wifi: 18.1 * MB, mobile: 6.5 * MB,
  },
  {
    name: "Media Service", initial: "M", color: "#C58AF9",
    total: 8.9 * MB, down: 7.4 * MB, up: 1.5 * MB, wifi: 7.6 * MB, mobile: 1.3 * MB,
  },
  {
    name: "DNS Resolver", initial: "D", color: "#FDD663",
    total: 5.4 * MB, down: 2.8 * MB, up: 2.6 * MB, wifi: 4.9 * MB, mobile: 0.5 * MB,
  },
];

const SYSTEM_APPS = [
  { name: "Android System", initial: "A", color: "#3DDC84", total: 24.6 * MB, down: 19.8 * MB, up: 4.8 * MB, wifi: 18.1 * MB, mobile: 6.5 * MB },
  { name: "Media Service", initial: "M", color: "#C58AF9", total: 8.9 * MB, down: 7.4 * MB, up: 1.5 * MB, wifi: 7.6 * MB, mobile: 1.3 * MB },
  { name: "DNS Resolver", initial: "D", color: "#FDD663", total: 5.4 * MB, down: 2.8 * MB, up: 2.6 * MB, wifi: 4.9 * MB, mobile: 0.5 * MB },
];

/* ---------- Widget gallery ---------- */

const WIDGETS = [
  { id: "daily_usage", title: "Daily Usage Widget", size: "4x1 Compact / 4x2 Daily", kind: "daygraph" },
  { id: "monthly_usage", title: "Monthly Usage Widget", size: "4x1 Compact / 4x2 Monthly", kind: "heatmap" },
  { id: "todays_data", title: "Today's Data Widget", size: "2x2 Circular Progress", kind: "todaydata" },
];

/* ---------- Accent palette ---------- */

const ACCENTS = [
  { name: "Blue", hex: "#0056D2" },
  { name: "Indigo", hex: "#3F51B5" },
  { name: "Purple", hex: "#6A4CBC" },
  { name: "Pink", hex: "#B3245B" },
  { name: "Red", hex: "#B3261E" },
  { name: "Orange", hex: "#B45309" },
  { name: "Amber", hex: "#7A5900" },
  { name: "Green", hex: "#2E7D32" },
  { name: "Teal", hex: "#00695C" },
  { name: "Cyan", hex: "#006874" },
];

/* ---------- Chart periods (mirrors ui/components/WeekChart.kt -> ChartRange) ---------- */

const CHART_RANGES = [
  { id: "TODAY", label: "Daily" },
  { id: "WEEK", label: "Weekly" },
  { id: "MONTH", label: "Monthly" },
  { id: "YEAR", label: "Yearly" },
  { id: "CUSTOM", label: "Custom" },
];

/* How far back the ‹ arrow can walk, per period. */
const CHART_MAX_BACK = { TODAY: 90, WEEK: 52, MONTH: 36, YEAR: 20, CUSTOM: 0 };

const NETWORK_FILTERS = [
  { id: "combined", label: "Both" },
  { id: "mobile", label: "Mobile" },
  { id: "wifi", label: "Wi-Fi" },
];

/* ---------- App Usage filters: same chip control as the Home graph ---------- */

const USAGE_TIME_FILTERS = [
  { id: "day", label: "Daily" },
  { id: "month", label: "Monthly" },
  { id: "custom", label: "Custom" },
];

const USAGE_NETWORK_FILTERS = [
  { id: "all", label: "Both" },
  { id: "mobile", label: "Mobile" },
  { id: "wifi", label: "Wi-Fi" },
];

function dayStart(date) {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate());
}

function addDays(date, days) {
  const d = new Date(date.getFullYear(), date.getMonth(), date.getDate());
  d.setDate(d.getDate() + days);
  return d;
}

function addMonths(date, months) {
  const d = new Date(date.getFullYear(), date.getMonth() + months, 1);
  return d;
}

/* Stable pseudo-random in [0,1) so the chart doesn't jitter between renders. */
function noise(seed) {
  const x = Math.sin(seed * 12.9898) * 43758.5453;
  return x - Math.floor(x);
}

function hashString(str) {
  let h = 2166136261;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return (h >>> 0) / 4294967295;
}

const fmtDayMonth = (d) => d.toLocaleDateString("en-US", { day: "numeric", month: "short" });
const fmtFull = (d) => d.toLocaleDateString("en-US", { day: "numeric", month: "short", year: "numeric" });
const fmtMonth = (d) => d.toLocaleDateString("en-US", { month: "short" });
const fmtMonthYear = (d) => d.toLocaleDateString("en-US", { month: "short", year: "2-digit" });
const fmtMonthName = (d) => d.toLocaleDateString("en-US", { month: "long" });
const fmtHour = (h) => (h % 12 === 0 ? 12 : h % 12) + (h < 12 ? "a" : "p");

/* Splits a bucket total into download / upload (upload is the smaller side). */
function splitDirection(total, seed) {
  const up = total * (0.06 + noise(seed + 31) * 0.1);
  return { up, down: total - up };
}

/* Builds one bucket, including the direction split used by the summary row. */
function bucket(date, label, total, wifiShare, seed) {
  const wifi = total * wifiShare;
  const mobile = total - wifi;
  const d = splitDirection(total, seed);
  return { date, label, total, wifi, mobile, down: d.down, up: d.up };
}

/**
 * Builds the buckets of one chart period.
 *
 * Every period draws its FULL calendar frame up front — 24 hours for a day,
 * Sunday → Saturday for a week, all 28–31 days for a month, January → December
 * for a year. Buckets that have not happened yet stay empty (zero) and bars
 * simply fill their slot as time passes; the frame never grows.
 *
 * CUSTOM is always one bar per day. Up to four months (123 days) fit the plot
 * width; longer ranges keep that bar density and scroll horizontally, with the
 * month name printed on the 1st of each month.
 *
 * offset = 0 is the current period, -1 the previous one, -2 the one before…
 */
const CUSTOM_FIT_DAYS = 123; /* max days in any 4 consecutive calendar months */

function chartSeries(range, customStart, customEnd, offset = 0) {
  const now = new Date();
  const today = dayStart(now);
  const back = Math.min(0, Math.max(-(CHART_MAX_BACK[range] ?? 0), offset || 0));
  const maxBack = CHART_MAX_BACK[range] ?? 0;
  let buckets = [];
  let axis = null; /* per-bucket tick labels; null = use bucket labels */
  let title = "";
  let subtitle = "";
  let highlightIndex = -1;
  const future = (d) => dayStart(d).getTime() > today.getTime();

  if (range === "TODAY") {
    // Full 24-hour frame; hours still ahead stay empty.
    const day = addDays(today, back);
    const isToday = back === 0;
    const currentHour = now.getHours();
    for (let h = 0; h < 24; h++) {
      const elapsed = !isToday || h <= currentHour;
      const weight = 0.35 + 0.9 * Math.sin(((h + 2) / 24) * Math.PI);
      const seed = day.getTime() / 86400000 + h;
      const total = elapsed ? (45 + noise(seed) * 55) * weight * MB : 0;
      const wifiShare = 0.7 + noise(seed + 7) * 0.25;
      buckets.push(bucket(new Date(day.getTime() + h * 3600000), fmtHour(h), total, wifiShare, seed));
    }
    /* All 24 slots are drawn; only some hours carry a tick label. */
    axis = buckets.map((_, h) => (h % 4 === 0 ? String(h + 1) : ""));
    title = back === 0 ? "Today" : back === -1 ? "Yesterday" : fmtDayMonth(day);
    subtitle = fmtFull(day);
    highlightIndex = isToday ? currentHour : -1;
  } else if (range === "WEEK") {
    // Fixed calendar week, Sunday → Saturday. Days yet to come stay empty.
    const weekStart = addDays(today, -today.getDay() + back * 7);
    for (let i = 0; i < 7; i++) {
      const d = addDays(weekStart, i);
      const seed = d.getTime() / 86400000;
      const total = future(d) ? 0 : (700 + noise(seed) * 900) * MB;
      const wifiShare = 0.64 + noise(seed + 3) * 0.26;
      buckets.push(bucket(d, d.toLocaleDateString("en-US", { weekday: "short" }), total, wifiShare, seed));
    }
    const weekEnd = addDays(weekStart, 6);
    title = `${fmtDayMonth(weekStart)} – ${fmtDayMonth(weekEnd)}`;
    subtitle = `${fmtDayMonth(weekStart)} – ${fmtFull(weekEnd)}`;
    highlightIndex = back === 0 ? today.getDay() : -1;
  } else if (range === "MONTH") {
    // Whole month (28/29/30/31 bars) from day 1; future days stay empty.
    const first = new Date(now.getFullYear(), now.getMonth() + back, 1);
    const isCurrent = back === 0;
    const daysInMonth = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
    for (let day = 1; day <= daysInMonth; day++) {
      const d = new Date(first.getFullYear(), first.getMonth(), day);
      const seed = d.getTime() / 86400000;
      const total = future(d) ? 0 : (500 + noise(seed) * 1500) * MB;
      const wifiShare = 0.6 + noise(seed + 9) * 0.3;
      buckets.push(bucket(d, String(day), total, wifiShare, seed));
    }
    // Every day keeps its bar; tick labels appear on some days only.
    axis = buckets.map((b, i) => (i % 5 === 0 ? b.label : ""));
    const sameYear = first.getFullYear() === now.getFullYear();
    title = sameYear ? fmtMonthName(first) : `${fmtMonthName(first)} ${first.getFullYear()}`;
    subtitle = `${fmtMonthName(first)} ${first.getFullYear()} · ${daysInMonth} day${daysInMonth > 1 ? "s" : ""}`;
    highlightIndex = isCurrent ? now.getDate() - 1 : -1;
  } else if (range === "YEAR") {
    // Calendar year: all 12 months Jan → Dec; months ahead stay empty.
    const year = now.getFullYear() + back;
    for (let m = 0; m < 12; m++) {
      const d = new Date(year, m, 1);
      const seed = d.getTime() / 86400000 / 30;
      const total = future(d) ? 0 : (18 + noise(seed) * 42) * GB;
      const wifiShare = 0.55 + noise(seed + 4) * 0.3;
      buckets.push(bucket(d, fmtMonth(d), total, wifiShare, seed));
    }
    title = String(year);
    subtitle = `${year} · Jan – Dec`;
    highlightIndex = back === 0 ? now.getMonth() : -1;
  } else {
    // CUSTOM: one bar per day, always. Thickness/gap adapt so four months fit
    // one screen; longer ranges scroll freely (handled by the renderer).
    let start = customStart ? dayStart(new Date(customStart)) : addDays(today, -29);
    let end = customEnd ? dayStart(new Date(customEnd)) : today;
    if (end < start) { const t = start; start = end; end = t; }
    const dayCount = Math.max(1, Math.round((end - start) / 86400000) + 1);
    const spansMonths = start.getMonth() !== end.getMonth() || start.getFullYear() !== end.getFullYear();

    for (let i = 0; i < dayCount; i++) {
      const d = addDays(start, i);
      const seed = d.getTime() / 86400000;
      const total = future(d) ? 0 : (500 + noise(seed) * 1500) * MB;
      const wifiShare = 0.6 + noise(seed + 9) * 0.3;
      buckets.push(bucket(d, String(d.getDate()), total, wifiShare, seed));
    }

    if (spansMonths) {
      // Month name only, printed on the 1st of each month (and on the first
      // bar when the range starts mid-month, so the origin is readable).
      axis = buckets.map((b, i) =>
        i === 0 || b.date.getDate() === 1 ? fmtMonth(b.date) : ""
      );
    } else if (dayCount > 10) {
      // Single-month range: thin the day ticks like the Month view.
      axis = buckets.map((b, i) => (i % 5 === 0 ? b.label : ""));
    }
    title = "Custom range";
    subtitle = `${fmtDayMonth(start)} – ${fmtFull(end)}`;
    highlightIndex = end.getTime() >= today.getTime() ? buckets.length - 1 : -1;
  }

  if (!buckets.length) buckets.push(bucket(today, "Today", 0, 1, today.getTime()));
  if (!axis) axis = buckets.map((b) => b.label);

  // Live refresh demo: grow the current bucket by the traffic accumulated since
  // the page loaded, so the dashboard visibly updates in place. This mirrors the
  // app's foreground live refresh (only the live bucket changes; history is fixed).
  const liveExtra = (typeof state !== "undefined" && state.live) ? state.live.extra : 0;
  if (back === 0 && liveExtra > 0 && highlightIndex >= 0 && buckets[highlightIndex]) {
    const b = buckets[highlightIndex];
    const wifiShare = b.total > 0 ? b.wifi / b.total : 0.75;
    const upShare = b.total > 0 ? b.up / b.total : 0.1;
    b.wifi += liveExtra * wifiShare;
    b.mobile += liveExtra * (1 - wifiShare);
    b.down += liveExtra * (1 - upShare);
    b.up += liveExtra * upShare;
    b.total += liveExtra;
  }

  return {
    range,
    offset: back,
    canBack: range !== "CUSTOM" && Math.abs(back) < maxBack,
    canForward: range !== "CUSTOM" && back < 0,
    title,
    subtitle,
    axis,
    labels: buckets.map((b) => b.label),
    dates: buckets.map((b) => b.date),
    values: buckets.map((b) => ({ mobile: b.mobile, wifi: b.wifi, down: b.down, up: b.up, total: b.total })),
    highlightIndex,
    /* Custom layout hints: total daily bars + whether the plot must scroll. */
    dayCount: range === "CUSTOM" ? buckets.length : 0,
    scrollable: range === "CUSTOM" && buckets.length > CUSTOM_FIT_DAYS,
  };
}

function chartTotals(series, selectedIndex = -1, metric = "combined") {
  const values = selectedIndex >= 0 && selectedIndex < series.values.length
    ? [series.values[selectedIndex]]
    : series.values;
  const sum = (key) => values.reduce((acc, v) => acc + (v[key] || 0), 0);
  const down = sum("down");
  const up = sum("up");
  const wifi = sum("wifi");
  const mobile = sum("mobile");
  const directionRatio = down + up > 0 ? down / (down + up) : 0.9;

  if (metric === "wifi") {
    return { down: wifi * directionRatio, up: wifi * (1 - directionRatio), wifi, mobile: 0, total: wifi };
  }
  if (metric === "mobile") {
    return { down: mobile * directionRatio, up: mobile * (1 - directionRatio), wifi: 0, mobile, total: mobile };
  }
  return { down, up, wifi, mobile, total: down + up };
}

/* Round ceiling so the tallest bar of the selected period fills the plot. */
/* GitHub-style heat levels (0–4) for a month of daily totals.
   Uses quartile thresholds of the days that actually have data, so the shades
   spread across the real distribution instead of being dominated by a single
   heavy day, and darker always means more usage (monotonic). Days that have not
   happened yet, or moved no data, are level 0. */
function heatmapLevels(values, elapsedCount) {
  const sample = values
    .filter((t, i) => i < elapsedCount && t > 0)
    .sort((a, b) => a - b);
  if (!sample.length) return values.map(() => 0);
  const at = (p) => sample[Math.min(sample.length - 1, Math.floor(p * (sample.length - 1)))];
  const q1 = at(0.25), q2 = at(0.5), q3 = at(0.75);
  return values.map((t, i) => {
    if (i >= elapsedCount || t <= 0) return 0;
    if (t <= q1) return 1;
    if (t <= q2) return 2;
    if (t <= q3) return 3;
    return 4;
  });
}

function chartCeiling(range, values) {
  const max = values.reduce((m, v) => Math.max(m, v.mobile + v.wifi), 0);
  const minByRange = {
    TODAY: 100 * MB,
    WEEK: 1 * GB,
    MONTH: 2 * GB,
    YEAR: 10 * GB,
    CUSTOM: 2 * GB,
  };
  const target = Math.max(max, minByRange[range] || 1 * GB);
  const steps = [100, 250, 500].map((n) => n * MB)
    .concat([1, 1.5, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 50, 75, 100, 150, 200].map((n) => n * GB));
  return steps.find((s) => s >= target) || target * 1.2;
}

/* ---------- Per period app usage ---------- */

const APP_CATALOG = [
  { name: "Tethering", initial: "T", color: "#7C8798", weight: 150 },
  { name: "Instagram", initial: "I", color: "#E1306C", weight: 104 },
  { name: "Removed", initial: "R", color: "#9AA0A6", weight: 78 },
  { name: "Google Play Store", initial: "G", color: "#34A853", weight: 70 },
  { name: "Chrome", initial: "C", color: "#4285F4", weight: 64 },
  { name: "Brave", initial: "B", color: "#FB542B", weight: 52 },
  { name: "Smash Karts", initial: "K", color: "#5B8DEF", weight: 44 },
  { name: "YouTube", initial: "Y", color: "#FF0033", weight: 38 },
  { name: "WhatsApp", initial: "W", color: "#25D366", weight: 30 },
  { name: "Spotify", initial: "S", color: "#1DB954", weight: 24 },
  { name: "System services", initial: "S", color: "#8A8F98", weight: 18 },
];

/**
 * Deterministic app breakdown for any window. The same period always produces
 * the same list, and the totals add up to the chart total of that window.
 */
function appsForWindow(seedKey, totals) {
  const seed = hashString(String(seedKey));
  const rows = APP_CATALOG.map((app, i) => {
    const jitter = 0.6 + noise(seed * 97 + i * 13) * 0.95;
    return { ...app, raw: app.weight * jitter };
  });
  const sum = rows.reduce((acc, r) => acc + r.raw, 0) || 1;
  const total = totals.total || 1;
  const wifiRatio = totals.total > 0 ? totals.wifi / totals.total : 0;
  const downRatio = totals.total > 0 ? totals.down / totals.total : 0.9;

  return rows
    .map((row, i) => {
      const share = row.raw / sum;
      const appTotal = total * share;
      const appWifi = appTotal * Math.min(1, wifiRatio * (0.7 + noise(seed * 31 + i * 7) * 0.6));
      const appDown = appTotal * Math.min(1, downRatio * (0.85 + noise(seed * 17 + i * 5) * 0.3));
      return {
        name: row.name,
        initial: row.initial,
        color: row.color,
        total: appTotal,
        wifi: appWifi,
        mobile: appTotal - appWifi,
        down: appDown,
        up: appTotal - appDown,
      };
    })
    .sort((a, b) => b.total - a.total);
}
