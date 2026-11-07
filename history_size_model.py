#!/usr/bin/env python3
"""
Empirical storage model for ByteMonitor's per-app hourly history.

Replicates the EXACT schema from data/history/UsageHistoryDb.kt and the EXACT
HourBlob varint encoding from data/history/AppUsageArchive.kt, fills it with
realistic synthetic usage, and MEASURES the resulting SQLite file size.

This answers: "how much space to store per-app, per-hour rx/tx (Wi-Fi + mobile)
so that tapping the 4 PM bar on a day 5 months ago shows the app list for that hour?"
"""
import os, sqlite3, random, math, tempfile

random.seed(42)

# ---- exact schema (UsageHistoryDb.kt) -------------------------------------
SCHEMA = """
CREATE TABLE daily_usage (
    day INTEGER PRIMARY KEY,
    cellular_rx INTEGER NOT NULL DEFAULT 0,
    cellular_tx INTEGER NOT NULL DEFAULT 0,
    wifi_rx INTEGER NOT NULL DEFAULT 0,
    wifi_tx INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE app_hour (
    day INTEGER NOT NULL,
    uid INTEGER NOT NULL,
    hours BLOB NOT NULL,
    PRIMARY KEY (day, uid)
) WITHOUT ROWID;
CREATE TABLE app_day (
    day INTEGER NOT NULL,
    uid INTEGER NOT NULL,
    cellular_rx INTEGER NOT NULL DEFAULT 0,
    cellular_tx INTEGER NOT NULL DEFAULT 0,
    wifi_rx INTEGER NOT NULL DEFAULT 0,
    wifi_tx INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (day, uid)
) WITHOUT ROWID;
CREATE TABLE app_uid (
    uid INTEGER PRIMARY KEY,
    package TEXT NOT NULL,
    label TEXT,
    last_seen INTEGER NOT NULL
);
CREATE TABLE hour_coverage (
    day INTEGER PRIMARY KEY,
    mask INTEGER NOT NULL
) WITHOUT ROWID;
CREATE TABLE archive_meta (
    key TEXT PRIMARY KEY,
    value INTEGER NOT NULL
) WITHOUT ROWID;
"""

# ---- exact HourBlob varint encoding (AppUsageArchive.kt) ------------------
def write_varint(out, value):
    v = max(0, value)
    while v >= 0x80:
        out.append((v & 0x7F) | 0x80)
        v >>= 7
    out.append(v)

def encode_hours(hours):
    """hours: dict hour -> [cellRx, cellTx, wifiRx, wifiTx]"""
    out = bytearray()
    for hour in sorted(hours):
        out.append(hour)
        for v in hours[hour]:
            write_varint(out, v)
    return bytes(out)

def varint_len(value):
    v = max(0, value); n = 1
    while v >= 0x80:
        v >>= 7; n += 1
    return n

# ---- realistic usage generation -------------------------------------------
# Counter magnitudes per active app-hour. Most app-hours are small (background
# sync), a few are large (streaming / downloads). Log-spread between ~200 B and
# ~400 MB. rx >> tx typically.
def sample_counter(scale=1.0):
    # log-uniform between 200 bytes and 400 MB, biased toward the small end
    lo, hi = math.log(200), math.log(400 * 1024 * 1024)
    mag = math.exp(random.uniform(lo, hi)) * scale
    return int(mag)

def gen_day(active_apps, hours_per_app, heavy=False):
    """Return {uid: {hour: [cRx,cTx,wRx,wTx]}} for one day."""
    day = {}
    # choose which apps are active today
    todays = random.sample(POOL, active_apps)
    for uid in todays:
        # number of active hours for this app today (around the mean)
        h = max(1, min(24, int(random.gauss(hours_per_app, hours_per_app * 0.5))))
        hours = random.sample(range(24), h)
        scale = 3.0 if (heavy and random.random() < 0.25) else 1.0
        rec = {}
        for hr in hours:
            # an app-hour usually uses one transport predominantly
            if random.random() < 0.6:  # wifi-dominant
                wrx, wtx = sample_counter(scale), sample_counter(scale) // 6
                crx, ctx = sample_counter() // 20, sample_counter() // 40
            else:                       # cellular-dominant
                crx, ctx = sample_counter(scale), sample_counter(scale) // 6
                wrx, wtx = sample_counter() // 20, sample_counter() // 40
            rec[hr] = [crx, ctx, wrx, wtx]
        day[uid] = rec
    return day

POOL = list(range(10_000, 10_000 + 90))   # 90 installed apps that can use network

PROFILES = {
    # name: (apps active per day, avg active hours per app, heavy?)
    "Light  (~15 apps/day, ~4 h each)":  (15, 4, False),
    "Typical(~30 apps/day, ~6 h each)":  (30, 6, False),
    "Heavy  (~55 apps/day, ~8 h each)":  (55, 8, True),
}

def build(days, active_apps, hours_per_app, heavy, path):
    if os.path.exists(path): os.remove(path)
    con = sqlite3.connect(path)
    con.executescript(SCHEMA)
    con.execute("PRAGMA journal_mode=WAL;")
    con.execute("PRAGMA page_size=4096;")
    base_day = 20_000
    app_hour_bytes = 0
    app_hour_rows = 0
    active_hour_records = 0
    for d in range(days):
        day = gen_day(active_apps, hours_per_app, heavy)
        tot = [0, 0, 0, 0]
        for uid, hours in day.items():
            blob = encode_hours(hours)
            con.execute("INSERT OR REPLACE INTO app_hour(day,uid,hours) VALUES(?,?,?)",
                        (base_day + d, uid, blob))
            app_hour_bytes += len(blob)
            app_hour_rows += 1
            active_hour_records += len(hours)
            for v in hours.values():
                for i in range(4): tot[i] += v[i]
        con.execute("INSERT OR REPLACE INTO daily_usage VALUES(?,?,?,?,?)",
                    (base_day + d, *tot))
        con.execute("INSERT OR REPLACE INTO hour_coverage VALUES(?,?)",
                    (base_day + d, (1 << 24) - 1))
    con.execute("INSERT OR REPLACE INTO archive_meta VALUES('totals_backfill_done',1)")
    con.execute("INSERT OR REPLACE INTO archive_meta VALUES('app_day_backfill_done',1)")
    # uid labels (one row per app ever seen)
    for uid in POOL:
        con.execute("INSERT OR REPLACE INTO app_uid VALUES(?,?,?,?)",
                    (uid, f"com.example.app{uid}", f"App {uid}", 1_700_000_000_000))
    con.commit()
    con.execute("PRAGMA wal_checkpoint(TRUNCATE);")
    # measure per-table bytes via dbstat
    sizes = {}
    try:
        for name, in con.execute("SELECT name FROM sqlite_master WHERE type='table'"):
            b = con.execute("SELECT SUM(pgsize) FROM dbstat WHERE name=?", (name,)).fetchone()[0]
            sizes[name] = b or 0
    except sqlite3.OperationalError:
        sizes = {}
    file_size = os.path.getsize(path)
    con.close()
    return {
        "file": file_size, "tables": sizes,
        "blob_bytes": app_hour_bytes, "rows": app_hour_rows,
        "active_hours": active_hour_records,
    }

def mb(b): return b / (1024 * 1024)

print("=" * 78)
print("EMPIRICAL STORAGE — exact schema + exact HourBlob encoding, measured SQLite")
print("=" * 78)

# Per-unit cost first (single typical day)
r = build(1, 30, 6, False, tempfile.mktemp(suffix=".db"))
print(f"\nOne typical day (30 apps, ~6 active h each):")
print(f"  app_hour rows           : {r['rows']}")
print(f"  active app-hour records : {r['active_hours']}")
print(f"  packed blob bytes       : {r['blob_bytes']}  "
      f"({r['blob_bytes']/max(1,r['active_hours']):.1f} B per active app-hour)")
print(f"  app_hour table on disk  : {r['tables'].get('app_hour',0)} B  "
      f"({r['tables'].get('app_hour',0)/max(1,r['rows']):.1f} B per app-day row incl. keys/index)")

DURATIONS = [("5 months", 152), ("1 year", 365), ("5 years (hourly retention cap)", 1826)]
for pname, (apps, hrs, heavy) in PROFILES.items():
    print("\n" + "-" * 78)
    print(f"PROFILE: {pname}")
    print(f"{'Duration':<34}{'app_hour':>12}{'daily+uid':>12}{'TOTAL DB':>12}{'per day':>10}")
    for dname, days in DURATIONS:
        path = tempfile.mktemp(suffix=".db")
        r = build(days, apps, hrs, heavy, path)
        ah = r["tables"].get("app_hour", 0)
        other = r["tables"].get("daily_usage", 0) + r["tables"].get("app_uid", 0)
        tot = r["file"]
        print(f"{dname+' ('+str(days)+' d)':<34}{mb(ah):>10.2f}MB{mb(other):>10.3f}MB{mb(tot):>10.2f}MB{tot/days/1024:>8.1f}KB")
        os.remove(path)

# Rolled-up daily tier (what hourly becomes after 5 years)
print("\n" + "-" * 78)
print("ROLLED-UP DAILY TIER (app_day) — per-app daily totals, kept forever")
for pname, (apps, hrs, heavy) in PROFILES.items():
    path = tempfile.mktemp(suffix=".db")
    con = sqlite3.connect(path); con.executescript(SCHEMA)
    con.execute("PRAGMA page_size=4096;")
    for d in range(365):
        day = gen_day(apps, hrs, heavy)
        for uid, hours in day.items():
            t = [sum(v[i] for v in hours.values()) for i in range(4)]
            con.execute("INSERT OR REPLACE INTO app_day VALUES(?,?,?,?,?,?)",
                        (20_000 + d, uid, *t))
    con.commit()
    b = con.execute("SELECT SUM(pgsize) FROM dbstat WHERE name='app_day'").fetchone()[0] or 0
    con.close(); os.remove(path)
    print(f"  {pname:<38} 1 yr of app_day = {mb(b):.3f} MB  ({b/365/1024:.2f} KB/day)")

print("\n" + "=" * 78)
print("Note: measured with 4 KB pages, WAL checkpointed. Real-world varies with")
print("app count, active hours, and traffic magnitude; the per-active-app-hour")
print("blob cost (~11-14 B) is the stable unit to scale from.")
print("=" * 78)
