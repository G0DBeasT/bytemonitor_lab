"""Regression checks for the connected three-tier usage archive.

The SQLite tests exercise a reference model of the exact schema/window rules;
the source tests guard the Android wiring. Neither replaces an Android build.
Run: python3 -m unittest discover -s tests -v
"""

from pathlib import Path
import sqlite3
import time
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/godbeast/datamonitor"
HOUR = 3_600_000
DAY = 24 * HOUR
FULL_MASK = (1 << 24) - 1


def read(path):
    return path.read_text(encoding="utf-8")


def encode_hours(hours):
    out = bytearray()
    for hour in sorted(hours):
        out.append(hour)
        for value in hours[hour]:
            value = max(0, value)
            while value >= 0x80:
                out.append((value & 0x7F) | 0x80)
                value >>= 7
            out.append(value)
    return bytes(out)


def decode_hours(blob):
    hours = {}
    pos = 0

    def varint():
        nonlocal pos
        result = shift = 0
        while pos < len(blob):
            byte = blob[pos]
            pos += 1
            result |= (byte & 0x7F) << shift
            if not byte & 0x80:
                return result
            shift += 7
        return result

    while pos < len(blob):
        hour = blob[pos]
        pos += 1
        if hour > 23:
            break
        hours[hour] = [varint(), varint(), varint(), varint()]
    return hours


SCHEMA = """
CREATE TABLE daily_usage(day INTEGER PRIMARY KEY, cellular_rx INTEGER NOT NULL DEFAULT 0,
 cellular_tx INTEGER NOT NULL DEFAULT 0, wifi_rx INTEGER NOT NULL DEFAULT 0, wifi_tx INTEGER NOT NULL DEFAULT 0);
CREATE TABLE app_hour(day INTEGER NOT NULL, uid INTEGER NOT NULL, hours BLOB NOT NULL,
 PRIMARY KEY(day, uid)) WITHOUT ROWID;
CREATE TABLE app_day(day INTEGER NOT NULL, uid INTEGER NOT NULL, cellular_rx INTEGER NOT NULL DEFAULT 0,
 cellular_tx INTEGER NOT NULL DEFAULT 0, wifi_rx INTEGER NOT NULL DEFAULT 0, wifi_tx INTEGER NOT NULL DEFAULT 0,
 PRIMARY KEY(day, uid)) WITHOUT ROWID;
CREATE TABLE app_uid(uid INTEGER PRIMARY KEY, package TEXT NOT NULL, label TEXT, last_seen INTEGER NOT NULL);
CREATE TABLE hour_coverage(day INTEGER PRIMARY KEY, mask INTEGER NOT NULL) WITHOUT ROWID;
CREATE TABLE archive_meta(key TEXT PRIMARY KEY, value INTEGER NOT NULL) WITHOUT ROWID;
"""


class ArchiveModel:
    """Reference implementation of AppUsageArchive.appsForWindow (midnight reset)."""

    def __init__(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript(SCHEMA)

    def record_hour(self, epoch_day, hour, per_uid):
        existing = {uid: decode_hours(blob) for uid, blob in
                    self.db.execute("SELECT uid, hours FROM app_hour WHERE day=?", (epoch_day,))}
        for uid in set(existing) | set(per_uid):
            hours = existing.get(uid, {})
            if uid in per_uid:
                hours[hour] = per_uid[uid]
            else:
                hours.pop(hour, None)
            if hours:
                self.db.execute("INSERT OR REPLACE INTO app_hour VALUES(?,?,?)",
                                (epoch_day, uid, encode_hours(hours)))
            else:
                self.db.execute("DELETE FROM app_hour WHERE day=? AND uid=?", (epoch_day, uid))
        mask = self.db.execute("SELECT mask FROM hour_coverage WHERE day=?", (epoch_day,)).fetchone()
        mask = (mask[0] if mask else 0) | (1 << hour)
        self.db.execute("INSERT OR REPLACE INTO hour_coverage VALUES(?,?)", (epoch_day, mask))
        self.db.commit()

    def apps_for_window(self, start, end, now):
        if end <= start or end >= now:
            return None
        first, last = start // DAY, end // DAY
        acc = {}
        for epoch_day in range(first, last + 1):
            day_begin, day_end = epoch_day * DAY, (epoch_day + 1) * DAY - 1
            window_start, window_end = max(start, day_begin), min(end, day_end)
            whole_day = window_start == day_begin and window_end >= day_end
            row = self.db.execute("SELECT mask FROM hour_coverage WHERE day=?", (epoch_day,)).fetchone()
            mask = row[0] if row else 0
            hours = []
            complete = True
            for hour in range(24):
                slot_start, slot_end = day_begin + hour * HOUR, day_begin + (hour + 1) * HOUR - 1
                if slot_end < window_start or slot_start > window_end:
                    continue
                if slot_start < window_start or slot_end > window_end:
                    complete = False
                    break
                hours.append(hour)
                if not mask & (1 << hour):
                    complete = False
            if complete and hours:
                for uid, blob in self.db.execute("SELECT uid, hours FROM app_hour WHERE day=?", (epoch_day,)):
                    entry = acc.setdefault(uid, [0, 0, 0, 0])
                    for hour, values in decode_hours(blob).items():
                        if hour in hours:
                            for i in range(4):
                                entry[i] += values[i]
            elif whole_day and self.db.execute("SELECT 1 FROM app_day WHERE day=? LIMIT 1", (epoch_day,)).fetchone():
                for uid, *values in self.db.execute(
                        "SELECT uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM app_day WHERE day=?", (epoch_day,)):
                    entry = acc.setdefault(uid, [0, 0, 0, 0])
                    for i in range(4):
                        entry[i] += values[i]
            else:
                return None
        return sorted(((uid, sum(values), values) for uid, values in acc.items()),
                      key=lambda item: item[1], reverse=True)


class ArchiveModelTest(unittest.TestCase):
    def setUp(self):
        self.model = ArchiveModel()
        self.now = 20_000 * DAY + 12 * HOUR
        self.old_day = 20_000 - 152

    def test_exact_hour_five_months_later(self):
        start = self.old_day * DAY + 16 * HOUR
        self.model.record_hour(self.old_day, 16, {
            10003: [70_767, 119_342, 74_619_952, 14_774],
            10065: [2_512_972, 36, 15_385, 73],
        })
        self.model.record_hour(self.old_day, 17, {10003: [999, 999, 999, 999]})
        result = self.model.apps_for_window(start, start + HOUR - 1, self.now)
        self.assertEqual([uid for uid, _, _ in result], [10003, 10065])
        self.assertEqual(result[0][2], [70_767, 119_342, 74_619_952, 14_774])
        self.assertEqual(result[0][1], 74_824_835)

    def test_complete_zero_hour_is_empty_not_missing(self):
        start = self.old_day * DAY + 4 * HOUR
        self.model.record_hour(self.old_day, 4, {})
        self.assertEqual(self.model.apps_for_window(start, start + HOUR - 1, self.now), [])

    def test_missing_historical_hour_does_not_fall_back_to_os(self):
        start = self.old_day * DAY + 4 * HOUR
        self.assertIsNone(self.model.apps_for_window(start, start + HOUR - 1, self.now))

    def test_live_window_is_not_answered_by_archive(self):
        start = self.now - 10 * 60 * 1000
        self.assertIsNone(self.model.apps_for_window(start, self.now, self.now))

    def test_whole_day_uses_daily_tier_after_rollup_without_double_counting(self):
        day = self.old_day
        self.model.db.execute("INSERT INTO app_day VALUES(?,?,?,?,?,?)",
                              (day, 10003, 10, 20, 30, 40))
        self.model.db.commit()
        result = self.model.apps_for_window(day * DAY, (day + 1) * DAY - 1, self.now)
        self.assertEqual(result, [(10003, 100, [10, 20, 30, 40])])

    def test_complete_hourly_day_is_not_added_to_daily_tier(self):
        day = self.old_day
        for hour in range(24):
            self.model.record_hour(day, hour, {10003: [1, 1, 1, 1]})
        self.model.db.execute("INSERT INTO app_day VALUES(?,?,?,?,?,?)",
                              (day, 10003, 24, 24, 24, 24))
        self.model.db.commit()
        result = self.model.apps_for_window(day * DAY, (day + 1) * DAY - 1, self.now)
        self.assertEqual(result, [(10003, 96, [24, 24, 24, 24])])

    def test_hour_older_than_retention_cannot_use_daily_total(self):
        day = self.old_day
        self.model.db.execute("INSERT INTO app_day VALUES(?,?,?,?,?,?)", (day, 10003, 1, 2, 3, 4))
        self.model.db.execute("DELETE FROM hour_coverage WHERE day=?", (day,))
        self.model.db.commit()
        start = day * DAY + 16 * HOUR
        self.assertIsNone(self.model.apps_for_window(start, start + HOUR - 1, self.now))


class UsageHistoryWiringTest(unittest.TestCase):
    def test_missing_helper_and_three_tiers_exist(self):
        helper = read(JAVA / "data/history/UsageArchive.kt")
        db = read(JAVA / "data/history/UsageHistoryDb.kt")
        recorder = read(JAVA / "data/history/AppUsageArchive.kt")
        self.assertIn("object UsageArchive", helper)
        for name in ("dayStart", "usageDayOf", "backfillTotals", "readClosedWindow", "appSlicesForWindow"):
            self.assertIn(f"fun {name}", helper)
        for table in ("daily_usage", "app_hour", "app_day", "app_uid"):
            self.assertIn(table, db)
        self.assertIn("HOURLY_RETENTION_YEARS = 5L", recorder)
        self.assertIn("CATCH_UP_HOURS = 48", recorder)
        self.assertIn("minusYears(HOURLY_RETENTION_YEARS)", recorder)
        self.assertIn("deleteAppHoursBefore(cutoff)", recorder)

    def test_workmanager_records_independently_of_widgets(self):
        receivers = read(JAVA / "receiver/Receivers.kt")
        main = read(JAVA / "MainActivity.kt")
        self.assertIn("class UsageHistoryWorker", receivers)
        self.assertIn("PeriodicWorkRequestBuilder<UsageHistoryWorker>(15, TimeUnit.MINUTES)", receivers)
        self.assertIn("AppUsageArchive.onTick", receivers)
        self.assertIn("UsageArchive.backfillTotals", receivers)
        self.assertIn("AppUsageArchive.backfillAppDays", receivers)
        self.assertIn("AppUsageArchive.catchUp", receivers)
        self.assertIn("AppUsageArchive.rollup", receivers)
        self.assertIn("forceCatchUp = true", receivers)
        self.assertIn("UsageHistoryScheduler.schedule", main)
        self.assertIn("UsageHistoryScheduler.bootstrap", main)
        self.assertIn("cancelUniqueWork(\"WidgetUpdateWorker\")", receivers)
        self.assertNotIn("cancelUniqueWork(PERIODIC_WORK)", receivers)

    def test_viewmodels_read_archive_first_and_limit_os_to_live_tail(self):
        helper = read(JAVA / "data/history/UsageArchive.kt")
        home = read(JAVA / "ui/viewmodels/HomeViewModel.kt")
        apps = read(JAVA / "ui/viewmodels/AppUsageViewModel.kt")
        self.assertIn("if (endMillis >= liveStart)", helper)
        self.assertIn("liveCollector(liveBegin, endMillis)", helper)
        self.assertIn("archiveBucketSplit", home)
        self.assertIn("UsageArchive.readClosedWindow", home)
        self.assertIn("UsageArchive.appSlicesForWindow", home)
        self.assertIn("UsageArchive.appSlicesForWindow", apps)
        self.assertIn("AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute)", home)

    def test_coverage_and_backfill_bookkeeping_are_transactional(self):
        db = read(JAVA / "data/history/UsageHistoryDb.kt")
        recorder = read(JAVA / "data/history/AppUsageArchive.kt")
        self.assertIn("fun recordHourSlot", db)
        self.assertIn("db.beginTransaction()", db)
        self.assertIn("db.setTransactionSuccessful()", db)
        self.assertIn("hour_coverage", db)
        self.assertIn("archive_meta", db)
        self.assertIn("db.recordHourSlot(epochDay, hour, rows)", recorder)
        self.assertIn("META_APP_DAY_BACKFILL", recorder)
        self.assertIn("META_LAST_ROLLUP_DAY", recorder)

    def test_multitier_schema_and_5_year_retention_tables(self):
        db = read(JAVA / "data/history/UsageHistoryDb.kt")
        for table in ("tier_hour", "tier_day", "tier_week", "tier_month", "tier_year", "archive_meta"):
            self.assertIn(table, db)
        self.assertIn("schema_version", db)
        self.assertIn("first_day", db)
        self.assertIn("last_rollup", db)
        self.assertIn("horizon_day", db)

    def test_retention_horizon_binary_probe_exists(self):
        recorder = read(JAVA / "data/history/AppUsageArchive.kt")
        self.assertIn("fun probeRetentionHorizon", recorder)
        self.assertIn("maxDaysBack", recorder)

    def test_daily_granularity_disabled_for_ranges_older_than_5_years(self):
        home_vm = read(JAVA / "ui/viewmodels/HomeViewModel.kt")
        app_vm = read(JAVA / "ui/viewmodels/AppUsageViewModel.kt")
        chip = read(JAVA / "ui/components/GraphFilterChip.kt")
        chart = read(JAVA / "ui/components/WeekChart.kt")
        self.assertIn("fun isDailyEnabled()", home_vm)
        self.assertIn("fun isDailyEnabled()", app_vm)
        self.assertIn("isOptionEnabled", chip)
        self.assertIn("isDailyEnabled", chart)

    def test_backup_and_uninstall_survival_rules(self):
        manifest = read(ROOT / "app/src/main/AndroidManifest.xml")
        extraction = read(ROOT / "app/src/main/res/xml/data_extraction_rules.xml")
        backup = read(ROOT / "app/src/main/res/xml/backup_rules.xml")
        self.assertIn('android:allowBackup="true"', manifest)
        self.assertIn('android:dataExtractionRules="@xml/data_extraction_rules"', manifest)
        self.assertIn('android:fullBackupContent="@xml/backup_rules"', manifest)
        self.assertIn('path="usage_history.db"', extraction)
        self.assertIn('path="usage_history.db"', backup)

    def test_secondary_and_tertiary_backup_helpers(self):
        backup_src = read(JAVA / "data/history/ArchiveBackup.kt")
        self.assertIn("object ArchiveBackup", backup_src)
        self.assertIn("fun exportArchive", backup_src)
        self.assertIn("fun importArchive", backup_src)
        self.assertIn("fun createDownloadsSnapshot", backup_src)


if __name__ == "__main__":
    unittest.main()
