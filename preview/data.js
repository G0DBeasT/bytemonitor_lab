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
