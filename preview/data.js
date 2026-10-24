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

function formatSpeed(bytesPerSec, bits) {
  const v = bits ? bytesPerSec * 8 : bytesPerSec;
  const parts = splitBytes(v);
  return parts.value + " " + (bits ? parts.unit.replace("B", "b") : parts.unit) + "/s";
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
    name: "YouTube", initial: "▶", color: "#FF0033",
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

/* ---------- Plans ---------- */

const PLANS = [
  {
    id: "daily_wifi", title: "Daily Wi-Fi", icon: "wifi", isWifi: true,
    limit: 2 * GB, usage: 1022.4 * MB, enabled: true, period: "daily",
  },
  {
    id: "daily_mobile", title: "Daily Mobile", icon: "mobile", isWifi: false,
    limit: 1.5 * GB, usage: 322.1 * MB, enabled: true, period: "daily",
  },
  {
    id: "monthly_wifi", title: "Monthly Wi-Fi", icon: "wifi", isWifi: true,
    limit: 100 * GB, usage: 31.2 * GB, enabled: true, period: "monthly",
  },
  {
    id: "monthly_mobile", title: "Monthly Mobile", icon: "mobile", isWifi: false,
    limit: 50 * GB, usage: 16.6 * GB, enabled: true, period: "monthly",
  },
];

const AVAILABLE_PLAN_TYPES = [
  { id: "daily_wifi", title: "Daily Wi-Fi Limit", icon: "wifi", isWifi: true, period: "daily", limit: 2 * GB, usage: 1022.4 * MB },
  { id: "daily_mobile", title: "Daily Mobile Limit", icon: "mobile", isWifi: false, period: "daily", limit: 1.5 * GB, usage: 322.1 * MB },
  { id: "monthly_wifi", title: "Monthly Wi-Fi Limit", icon: "wifi", isWifi: true, period: "monthly", limit: 50 * GB, usage: 31.2 * GB },
  { id: "monthly_mobile", title: "Monthly Mobile Limit", icon: "mobile", isWifi: false, period: "monthly", limit: 25 * GB, usage: 16.6 * GB },
  { id: "custom_wifi", title: "Custom Wi-Fi Limit", icon: "wifi", isWifi: true, period: "custom", limit: 20 * GB, usage: 8.4 * GB, range: "Oct 01 – Oct 31, 2026" },
  { id: "custom_mobile", title: "Custom Mobile Limit", icon: "mobile", isWifi: false, period: "custom", limit: 10 * GB, usage: 4.2 * GB, range: "Oct 01 – Oct 31, 2026" },
];

const APP_LIMITS = [
  {
    name: "Instagram", initial: "I", color: "#E1306C", enabled: true,
    wifiLimit: 500 * MB, wifiUsed: 412.4 * MB,
    mobileLimit: 250 * MB, mobileUsed: 114.3 * MB,
    over: false,
  },
  {
    name: "YouTube", initial: "▶", color: "#FF0033", enabled: true,
    wifiLimit: 4 * GB, wifiUsed: 2.1 * GB,
    mobileLimit: 1 * GB, mobileUsed: 0.94 * GB,
    over: false,
  },
  {
    name: "Chrome", initial: "C", color: "#4285F4", enabled: true,
    wifiLimit: 0, wifiUsed: 0,
    mobileLimit: 100 * MB, mobileUsed: 118.6 * MB,
    over: true,
  },
  {
    name: "Spotify", initial: "S", color: "#1DB954", enabled: false,
    wifiLimit: 2 * GB, wifiUsed: 0.36 * GB,
    mobileLimit: 200 * MB, mobileUsed: 8.2 * MB,
    over: false,
  },
];

/* ---------- Alerts ---------- */

const ALERTS = [
  {
    id: 1, type: "APP_LIMIT", name: "Instagram", initial: "I", color: "#E1306C",
    subtitle: "App Limit Reached (Limit: 500.0 MB)",
    value: 512.4 * MB, time: "23 Oct 2026 14:32", muted: false,
  },
  {
    id: 2, type: "DAILY_LIMIT", name: "Daily Mobile Limit", initial: "D", color: "#EA4335",
    subtitle: "Daily Limit Reached (Limit: 1.5 GB)",
    value: 1.62 * GB, time: "23 Oct 2026 09:12", muted: false,
  },
  {
    id: 3, type: "HIGH_TRAFFIC", name: "YouTube", initial: "▶", color: "#FF0033",
    subtitle: "High Traffic (12.4 MB/s)",
    value: 842.3 * MB, time: "22 Oct 2026 21:05", muted: false,
  },
  {
    id: 4, type: "MONTHLY_LIMIT", name: "Monthly Wi-Fi Limit", initial: "M", color: "#4285F4",
    subtitle: "Monthly Limit Reached (Limit: 100.0 GB)",
    value: 100.2 * GB, time: "21 Oct 2026 18:47", muted: false,
  },
  {
    id: 5, type: "HIGH_TRAFFIC", name: "Spotify", initial: "S", color: "#1DB954",
    subtitle: "High Traffic (4.8 MB/s)",
    value: 214.8 * MB, time: "20 Oct 2026 11:20", muted: true,
  },
];

const ALERT_CATEGORIES = [
  { id: "ALL", label: "All" },
  { id: "APP_LIMIT", label: "App Limits" },
  { id: "DAILY_LIMIT", label: "Daily Limits" },
  { id: "MONTHLY_LIMIT", label: "Monthly Limits" },
  { id: "HIGH_TRAFFIC", label: "High Traffic" },
];

/* ---------- Widget gallery ---------- */

const WIDGETS = [
  { id: "daily_usage", title: "Daily Usage Widget", size: "4×1 Compact / 4×2 Daily", kind: "simple", label: "TODAY'S USAGE", value: "1.31 GB" },
  { id: "monthly_usage", title: "Monthly Usage Widget", size: "4×1 Compact / 4×2 Monthly", kind: "simple", label: "THIS MONTH", value: "47.8 GB" },
  { id: "today_data", title: "Today's Data Widget", size: "2×2 Circular Progress", kind: "ring", label: "TODAY'S DATA", value: "1.31 GB", ringPct: 62 },
  { id: "speed_monitor", title: "Speed Monitor Widget", size: "4×2 Live Graphs", kind: "speed", label: "SPEED MONITOR" },
  { id: "daily_limit", title: "Daily Network Limit Widget", size: "4×2 Detailed Status", kind: "limit", label: "DAILY NETWORK LIMIT", value: "1.00 / 2.00 GB", pct: 50 },
  { id: "monthly_limit", title: "Monthly Network Limit Widget", size: "4×2 Detailed Status", kind: "limit", label: "MONTHLY NETWORK LIMIT", value: "47.8 / 100 GB", pct: 48 },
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
  { id: "WEEK", label: "This Week" },
  { id: "MONTH", label: "This Month" },
  { id: "YEAR", label: "This Year" },
  { id: "CUSTOM", label: "Custom" },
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

const fmtDayMonth = (d) => d.toLocaleDateString("en-US", { day: "numeric", month: "short" });
const fmtFull = (d) => d.toLocaleDateString("en-US", { day: "numeric", month: "short", year: "numeric" });
const fmtMonth = (d) => d.toLocaleDateString("en-US", { month: "short" });
const fmtMonthYear = (d) => d.toLocaleDateString("en-US", { month: "short", year: "2-digit" });
const fmtHour = (h) => (h % 12 === 0 ? 12 : h % 12) + (h < 12 ? "a" : "p");

/* Returns { labels, dates, values: [{mobile, wifi}], highlightIndex, caption } */
function chartSeries(range, customStart, customEnd) {
  const now = new Date();
  const today = dayStart(now);
  const seedBase = today.getTime() / 86400000;
  let buckets = []; // { date, label, mobile, wifi }
  let rangeEnd = null;

  if (range === "TODAY") {
    const currentHour = now.getHours();
    for (let h = 0; h < 24; h++) {
      const elapsed = h <= currentHour;
      const weight = 0.35 + 0.9 * Math.sin(((h + 2) / 24) * Math.PI); // busier during the day
      const total = elapsed ? (45 + noise(seedBase + h) * 55) * weight * MB : 0;
      const mobileShare = 0.08 + noise(seedBase + h * 7) * 0.2;
      buckets.push({
        date: new Date(today.getTime() + h * 3600000),
        label: fmtHour(h),
        mobile: total * mobileShare,
        wifi: total * (1 - mobileShare),
      });
    }
  } else if (range === "WEEK") {
    for (let i = 6; i >= 0; i--) {
      const d = addDays(today, -i);
      const total = (700 + noise(d.getTime() / 86400000) * 900) * MB;
      const wifiShare = 0.64 + noise(d.getTime() / 86400000 + 3) * 0.26;
      buckets.push({ date: d, label: i === 0 ? "Today" : d.toLocaleDateString("en-US", { weekday: "short" }), wifi: total * wifiShare, mobile: total * (1 - wifiShare) });
    }
  } else if (range === "MONTH") {
    for (let day = 1; day <= now.getDate(); day++) {
      const d = new Date(now.getFullYear(), now.getMonth(), day);
      const total = (500 + noise(d.getTime() / 86400000) * 1500) * MB;
      const wifiShare = 0.6 + noise(d.getTime() / 86400000 + 9) * 0.3;
      buckets.push({ date: d, label: String(day), wifi: total * wifiShare, mobile: total * (1 - wifiShare) });
    }
  } else if (range === "YEAR") {
    for (let i = 11; i >= 0; i--) {
      const d = addMonths(today, -i);
      const total = (18 + noise(d.getTime() / 86400000 / 30) * 42) * GB;
      const wifiShare = 0.55 + noise(d.getTime() / 86400000 / 30 + 4) * 0.3;
      buckets.push({
        date: d,
        label: d.getMonth() === 0 ? fmtMonthYear(d) : fmtMonth(d),
        wifi: total * wifiShare,
        mobile: total * (1 - wifiShare),
      });
    }
  } else {
    // CUSTOM: pick a bucket size from the span, exactly like the ViewModel does.
    const start = customStart ? dayStart(new Date(customStart)) : addDays(today, -29);
    const end = customEnd ? dayStart(new Date(customEnd)) : today;
    rangeEnd = end;
    const dayCount = Math.max(1, Math.round((dayStart(end) - dayStart(start)) / 86400000) + 1);

    if (dayCount <= 31) {
      for (let i = 0; i < dayCount; i++) {
        const d = addDays(start, i);
        const total = (500 + noise(d.getTime() / 86400000) * 1500) * MB;
        const wifiShare = 0.6 + noise(d.getTime() / 86400000 + 9) * 0.3;
        buckets.push({ date: d, label: String(d.getDate()), wifi: total * wifiShare, mobile: total * (1 - wifiShare) });
      }
    } else if (dayCount <= 120) {
      for (let i = 0; i < dayCount; i += 7) {
        const d = addDays(start, i);
        const total = (4 + noise(d.getTime() / 86400000) * 9) * GB;
        const wifiShare = 0.6 + noise(d.getTime() / 86400000 + 2) * 0.25;
        buckets.push({ date: d, label: fmtDayMonth(d), wifi: total * wifiShare, mobile: total * (1 - wifiShare) });
      }
    } else {
      let d = new Date(start.getFullYear(), start.getMonth(), 1);
      while (d <= end) {
        const total = (18 + noise(d.getTime() / 86400000 / 30) * 42) * GB;
        const wifiShare = 0.55 + noise(d.getTime() / 86400000 / 30 + 4) * 0.3;
        buckets.push({
          date: new Date(d),
          label: d.getMonth() === 0 ? fmtMonthYear(d) : fmtMonth(d),
          wifi: total * wifiShare,
          mobile: total * (1 - wifiShare),
        });
        d = addMonths(d, 1);
      }
    }
  }

  if (!buckets.length) {
    buckets.push({ date: today, label: "Today", mobile: 0, wifi: 0 });
  }

  const fmtMonthLong = (d) => d.toLocaleDateString("en-US", { month: "short", year: "numeric" });
  const lastDate = buckets[buckets.length - 1].date;
  const endsToday = dayStart(lastDate).getTime() === today.getTime();
  const caption =
    range === "TODAY" ? fmtFull(today)
      : range === "YEAR" ? fmtMonthLong(buckets[0].date) + " – " + fmtMonthLong(lastDate)
        : range === "CUSTOM" ? fmtFull(buckets[0].date) + " – " + fmtFull(rangeEnd || lastDate)
          : fmtDayMonth(buckets[0].date) + " – " + fmtFull(lastDate);

  return {
    labels: buckets.map((b) => b.label),
    dates: buckets.map((b) => b.date),
    values: buckets.map((b) => ({ mobile: b.mobile, wifi: b.wifi })),
    highlightIndex:
      range === "TODAY" ? new Date().getHours()
        : range === "CUSTOM" && !endsToday ? -1
          : buckets.length - 1,
    caption,
  };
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
