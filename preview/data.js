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
    name: "System apps", initial: "S", color: "#5F6368",
    total: 61.2 * MB, down: 48.7 * MB, up: 12.5 * MB, wifi: 44.6 * MB, mobile: 16.6 * MB,
    isSystemGroup: true,
  },
];

const SYSTEM_APPS = [
  { name: "Android System", initial: "A", color: "#3DDC84", total: 24.6 * MB, down: 19.8 * MB, up: 4.8 * MB, wifi: 18.1 * MB, mobile: 6.5 * MB },
  { name: "Tethering & Hotspot", initial: "T", color: "#8AB4F8", total: 14.2 * MB, down: 12.1 * MB, up: 2.1 * MB, wifi: 0, mobile: 14.2 * MB },
  { name: "Media Service", initial: "M", color: "#C58AF9", total: 8.9 * MB, down: 7.4 * MB, up: 1.5 * MB, wifi: 7.6 * MB, mobile: 1.3 * MB },
  { name: "DNS Resolver", initial: "D", color: "#FDD663", total: 5.4 * MB, down: 2.8 * MB, up: 2.6 * MB, wifi: 4.9 * MB, mobile: 0.5 * MB },
  { name: "Removed apps", initial: "R", color: "#9AA0A6", total: 3.1 * MB, down: 2.4 * MB, up: 0.7 * MB, wifi: 2.8 * MB, mobile: 0.3 * MB },
];

/* ---------- Widget gallery ---------- */

/* Sizes a widget can be dragged to on the launcher. */
const WIDGET_SIZES = [
  { id: "2x2", label: "2×2", hint: "Compact" },
  { id: "4x2", label: "4×2", hint: "Default" },
  { id: "4x4", label: "4×4", hint: "Tall" },
];

const WIDGETS = [
  { id: "daily_usage", title: "Daily Usage Widget", kind: "day-graph", kindLabel: "Day graph",
    label: "TODAY'S USAGE", defaultSize: "4x2" },
  { id: "monthly_usage", title: "Monthly Usage Widget", kind: "heatmap", kindLabel: "Month heatmap",
    label: "THIS MONTH", defaultSize: "4x2" },
  { id: "today_data", title: "Today's Data Widget", kind: "ring", label: "TODAY'S DATA",
    value: "1.31 GB", ringPct: 100, fixedSize: "2×2 Ring" },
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
  { id: "TODAY", label: "Today" },
  { id: "WEEK", label: "Week" },
  { id: "MONTH", label: "Month" },
  { id: "YEAR", label: "Year" },
  { id: "CUSTOM", label: "Custom" },
];

/* How far back the ‹ arrow can walk, per period. */
const CHART_MAX_BACK = { TODAY: 90, WEEK: 52, MONTH: 36, YEAR: 20, CUSTOM: 0 };

const NETWORK_FILTERS = [
  { id: "combined", label: "Both" },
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

/** Length of a month, leap February included. `month` is zero based. */
function daysInMonth(year, month) {
  return new Date(year, month + 1, 0).getDate();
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
 * offset = 0 is the current period, -1 the previous one, -2 the one before…
 * YEAR is a calendar year (Jan–Dec); a new year therefore starts a brand new
 * graph whose first bar is January.
 */
function chartSeries(range, customStart, customEnd, offset = 0) {
  const now = new Date();
  const today = dayStart(now);
  const back = Math.min(0, Math.max(-(CHART_MAX_BACK[range] ?? 0), offset || 0));
  const maxBack = CHART_MAX_BACK[range] ?? 0;
  let buckets = [];
  let title = "";
  let subtitle = "";
  let highlightIndex = -1;
  let step = 1;
  let scrollable = false;

  if (range === "TODAY") {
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
    title = back === 0 ? "Today" : back === -1 ? "Yesterday" : fmtDayMonth(day);
    subtitle = fmtFull(day);
    highlightIndex = isToday ? currentHour : -1;
    step = 4;
  } else if (range === "WEEK") {
    // A calendar week, Sunday → Saturday, always drawn with all seven slots.
    // Days that have not happened yet keep their slot but draw no bar.
    const weekStart = addDays(today, -today.getDay() + back * 7);
    for (let i = 0; i < 7; i++) {
      const d = addDays(weekStart, i);
      const future = d.getTime() > today.getTime();
      const seed = d.getTime() / 86400000;
      const total = future ? 0 : (700 + noise(seed) * 900) * MB;
      const wifiShare = 0.64 + noise(seed + 3) * 0.26;
      const isToday = d.getTime() === today.getTime();
      const label = isToday ? "Today" : d.toLocaleDateString("en-US", { weekday: "short" });
      buckets.push(bucket(d, label, total, wifiShare, seed));
    }
    title = `${fmtDayMonth(buckets[0].date)} – ${fmtDayMonth(buckets[6].date)}`;
    subtitle = `${fmtDayMonth(buckets[0].date)} – ${fmtFull(buckets[6].date)}`;
    highlightIndex = back === 0 ? today.getDay() : -1;
    step = 1;
  } else if (range === "MONTH") {
    // Whole month on the axis from day 1 — 28, 29, 30 or 31 slots depending on
    // the month — with bars only for the days that already happened.
    const first = new Date(now.getFullYear(), now.getMonth() + back, 1);
    const isCurrent = back === 0;
    const lastDay = daysInMonth(first.getFullYear(), first.getMonth());
    for (let day = 1; day <= lastDay; day++) {
      const d = new Date(first.getFullYear(), first.getMonth(), day);
      const future = d.getTime() > today.getTime();
      const seed = d.getTime() / 86400000;
      const total = future ? 0 : (500 + noise(seed) * 1500) * MB;
      const wifiShare = 0.6 + noise(seed + 9) * 0.3;
      buckets.push(bucket(d, String(day), total, wifiShare, seed));
    }
    const sameYear = first.getFullYear() === now.getFullYear();
    title = sameYear ? fmtMonthName(first) : `${fmtMonthName(first)} ${first.getFullYear()}`;
    subtitle = `${fmtMonthName(first)} ${first.getFullYear()} · ${lastDay} day${lastDay > 1 ? "s" : ""}`;
    highlightIndex = isCurrent ? now.getDate() - 1 : -1;
    step = lastDay > 24 ? 7 : lastDay > 14 ? 5 : lastDay > 9 ? 3 : 1;
    // The first tick of a month graph reads as the month name, like GlassWire.
    if (buckets.length) buckets[0].label = fmtMonth(first);
  } else if (range === "YEAR") {
    // Calendar year: January → December, all twelve slots present. A new year
    // therefore starts a fresh graph whose first bar is January only.
    const year = now.getFullYear() + back;
    for (let m = 0; m < 12; m++) {
      const d = new Date(year, m, 1);
      const future = back === 0 && m > now.getMonth();
      const seed = d.getTime() / 86400000 / 30;
      const total = future ? 0 : (18 + noise(seed) * 42) * GB;
      const wifiShare = 0.55 + noise(seed + 4) * 0.3;
      buckets.push(bucket(d, fmtMonth(d), total, wifiShare, seed));
    }
    title = String(year);
    subtitle = back === 0 ? `${year} · Jan – ${fmtMonth(now)}` : `${year} · full year`;
    highlightIndex = back === 0 ? now.getMonth() : -1;
    step = 1;
  } else {
    // CUSTOM: one bar per day, always. Up to four months is squeezed into the
    // card by shrinking bars and gaps; anything longer stays daily and scrolls
    // horizontally. Month names mark the first of each month.
    const start = customStart ? dayStart(new Date(customStart)) : addDays(today, -29);
    const rawEnd = customEnd ? dayStart(new Date(customEnd)) : today;
    const end = rawEnd.getTime() < start.getTime() ? start : rawEnd;
    const dayCount = Math.max(1, Math.round((end.getTime() - start.getTime()) / 86400000) + 1);

    // Days spanned by the four months starting at the range start: the widest
    // window that still has to fit on one screen.
    let fitDays = 0;
    for (let m = 0; m < 4; m++) fitDays += daysInMonth(start.getFullYear(), start.getMonth() + m);
    scrollable = dayCount > fitDays;

    // Day numbers only while they can breathe. A step of 0 disables day ticks
    // altogether, leaving month names as the only labels past two months.
    step = dayCount <= 14 ? 1 : dayCount <= 31 ? 5 : dayCount <= 62 ? 10 : 0;
    const monthOnly = dayCount > 62;

    for (let i = 0; i < dayCount; i++) {
      const d = addDays(start, i);
      const future = d.getTime() > today.getTime();
      const seed = d.getTime() / 86400000;
      const total = future ? 0 : (500 + noise(seed) * 1500) * MB;
      const wifiShare = 0.6 + noise(seed + 9) * 0.3;
      const b = bucket(d, String(d.getDate()), total, wifiShare, seed);
      b.tick = String(d.getDate());
      // The first of every month carries the month name. On long, month-only
      // ranges the opening bar does too, so the axis has a left anchor.
      if (d.getDate() === 1 || (monthOnly && i === 0)) b.monthLabel = fmtMonth(d);
      buckets.push(b);
    }
    title = "Custom range";
    subtitle = `${fmtDayMonth(start)} – ${fmtDayMonth(end)}`;
    highlightIndex = end.getTime() <= today.getTime() ? buckets.length - 1 : -1;
  }

  if (!buckets.length) buckets.push(bucket(today, "Today", 0, 1, today.getTime()));

  // Axis ticks: month names always show, day ticks thin out, and the last slot
  // is labelled too so every period reads as a complete axis.
  const axis = [];
  let lastTick = -99;
  buckets.forEach((b, i) => {
    const pinned = buckets.length <= 12 && i === highlightIndex;
    if (b.monthLabel || i % step === 0 || pinned) {
      axis.push(b.monthLabel || b.tick || b.label);
      lastTick = i;
    } else {
      axis.push("");
    }
  });
  // Close the axis at the final slot, but only when the label has room to sit.
  const last = buckets.length - 1;
  if (range !== "CUSTOM" && last > 0 && !buckets[last].monthLabel) {
    if (last - lastTick >= Math.max(1, Math.ceil(step / 2))) {
      axis[last] = buckets[last].tick || buckets[last].label;
    }
  }

  return {
    range,
    offset: back,
    canBack: Math.abs(back) < maxBack,
    canForward: back < 0,
    title,
    subtitle,
    axis,
    labels: buckets.map((b) => b.label),
    dates: buckets.map((b) => b.date),
    values: buckets.map((b) => ({ mobile: b.mobile, wifi: b.wifi, down: b.down, up: b.up, total: b.total })),
    highlightIndex,
    scrollable,
    axisStarts: buckets.map((b) => !!b.monthLabel),
  };
}

/**
 * Totals for the whole period, or for a single bucket when one is selected.
 * The network filter narrows the numbers, so picking "Wi-Fi only" makes the
 * summary row and the app list describe Wi-Fi traffic alone.
 */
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
