"""Guards for the history backfill correctness repair (2026-11-10).

The first cut of the on-device archive backfill attributed whole
NetworkStatsManager buckets to the usage day a bucket started. For the
all-time aggregate bucket Android returns outside its retention window, that
wrote every ever-counted byte as a 1970-01-01 row — and never captured the
real, per-day buckets for the months the OS still had. These guards pin the
corrected behavior so it cannot silently regress.

Static source guards — they run without an Android SDK.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
HISTORY = ROOT / "app/src/main/java/com/godbeast/datamonitor/data/history"
ARCHIVE = (HISTORY / "AppUsageArchive.kt").read_text()
ARCHIVE_USE = (HISTORY / "UsageArchive.kt").read_text()
DB = (HISTORY / "UsageHistoryDb.kt").read_text()
RECEIVERS = (ROOT / "app/src/main/java/com/godbeast/datamonitor/receiver/Receivers.kt").read_text()
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
MAIN = (ROOT / "app/src/main/java/com/godbeast/datamonitor/MainActivity.kt").read_text()


class OverlapAttributionTest(unittest.TestCase):
    def test_walk_overlap_exists_and_proportions(self):
        self.assertIn("fun walkOverlap(", ARCHIVE_USE)
        # Proportional to shared time, never double counts.
        self.assertIn("overlap.toDouble() / span.toDouble()", ARCHIVE_USE)

    def test_coarse_buckets_are_skipped(self):
        self.assertIn("MAX_BUCKET_SPAN_MS", ARCHIVE_USE)
        self.assertIn("if (span <= 0 || span > MAX_BUCKET_SPAN_MS) return emptyList()", ARCHIVE_USE)

    def test_no_forced_day_attribution_remains(self):
        self.assertNotIn("forcedDay", ARCHIVE_USE)

    def test_backfill_regression_cleanup(self):
        # One-time repair drops the bogus pre-2021 rows before re-backfilling.
        self.assertIn("deleteTotalsBefore(minimumValidDay())", ARCHIVE_USE)
        self.assertIn("deleteAppDaysBefore(UsageArchive.minimumValidDay())", ARCHIVE)
        self.assertIn('META_TOTALS_BACKFILL_V2', ARCHIVE_USE)
        self.assertIn('META_APP_DAY_BACKFILL_V2', ARCHIVE)

    def test_db_supports_backfill_cleanup(self):
        self.assertIn("fun deleteTotalsBefore(", DB)
        self.assertIn("fun deleteAppDaysBefore(", DB)

    def test_device_totals_prefer_uid_all_buckets(self):
        # When the OS hands us its own device-wide bucket we use it rather than
        # summing per-UID buckets (double count / missed UIDs).
        self.assertIn("UID_ALL_TOTALS", ARCHIVE_USE)
        self.assertIn("val source = if (allDays.isNotEmpty()) allDays else uidDays", ARCHIVE_USE)

    def test_per_app_backfill_walks_overlap(self):
        self.assertIn("UsageArchive.walkOverlap(", ARCHIVE)


class RecordingCadenceTest(unittest.TestCase):
    def test_main_activity_bootstraps_history_after_onboarding(self):
        self.assertIn("UsageHistoryScheduler.bootstrap(applicationContext)", MAIN)
        self.assertIn("UsageHistoryScheduler.schedule(applicationContext)", MAIN)

    def test_boot_triggers_forced_catch_up(self):
        self.assertIn('bootstrap(context, forceCatchUp = true)', RECEIVERS)

    def test_dead_network_wakeup_receiver_is_gone(self):
        self.assertNotIn("NetworkWakeupReceiver", MANIFEST)
        self.assertNotIn("class NetworkWakeupReceiver", RECEIVERS)

    def test_periodic_history_worker_runs_even_with_widgets_off(self):
        self.assertIn("UsageHistoryWorker", RECEIVERS)
        self.assertIn("PERIODIC_WORK", RECEIVERS)


class WidgetPickerPreviewTest(unittest.TestCase):
    def test_launcher_picker_uses_static_previews(self):
        for info in (ROOT / "app/src/main/res/xml").glob("*_widget_info.xml"):
            text = info.read_text()
            self.assertIn("previewLayout", text, info.name)
            self.assertNotRegex(text, r'previewLayout="@layout/(widget_daily|widget_monthly)"',
                                f"{info.name} still previews the runtime placeholder layout")

    def test_static_previews_exist_and_are_remoteviews_safe(self):
        allowed_tags = {
            "FrameLayout", "LinearLayout", "RelativeLayout",
            "TextView", "ImageView", "View",
        }
        import xml.etree.ElementTree as ET
        for name in ("widget_daily_preview.xml", "widget_monthly_preview.xml"):
            path = ROOT / "app/src/main/res/layout" / name
            self.assertTrue(path.exists(), name)
            for el in ET.parse(path).getroot().iter():
                tag = el.tag.rsplit("}", 1)[-1]
                self.assertIn(tag, allowed_tags, f"{name}: <{tag}> is not RemoteViews-safe")

    def test_previews_carry_the_gallery_mock_content(self):
        daily = (ROOT / "app/src/main/res/layout/widget_daily_preview.xml").read_text()
        self.assertIn("TODAY", daily.upper())
        self.assertIn("2.4 GB", daily)
        monthly = (ROOT / "app/src/main/res/layout/widget_monthly_preview.xml").read_text()
        self.assertIn("widget_preview_cell4", monthly)

    def test_dead_widget_furniture_is_gone(self):
        self.assertFalse((ROOT / "app/src/main/res/drawable/widget_progress_mobile.xml").exists())
        self.assertFalse((ROOT / "app/src/main/res/drawable/widget_progress_wifi.xml").exists())
        self.assertFalse((ROOT / "app/src/main/res/xml/today_data_widget_info.xml").exists())
        self.assertFalse((ROOT / "app/src/main/res/layout/widget_today_data.xml").exists())
        self.assertFalse((ROOT / "app/src/main/res/layout/widget_today_data_preview.xml").exists())
        strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
        self.assertNotIn("settings_widget_usage_type", strings)
        self.assertNotIn("widget_title_todays_data", strings)
        self.assertNotIn("title_todays_data_widget", strings)


if __name__ == "__main__":
    unittest.main()
