"""Source/manifest regression checks for the no-ongoing-notification contract.

These tests do not replace an Android build or device test. They guard the
project-wide removal and the upgrade cleanup paths that a plain UI test misses.
Run: python3 -m unittest discover -s tests -v
"""

from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
JAVA = MAIN / "java/com/godbeast/datamonitor"
ANDROID = "{http://schemas.android.com/apk/res/android}"
CLEANUP_CALL = "NotificationCleanup.removeLegacyNotifications("


def read(path):
    return path.read_text(encoding="utf-8")


def kotlin_code(text):
    """Remove comments/string literals before scanning executable API calls.

    One left-to-right pass is important: an apostrophe in a comment must not be
    mistaken for the start of a Kotlin character literal.
    """
    token = re.compile(
        r'"""[\s\S]*?"""|/\*[\s\S]*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\''
    )

    def replace(match):
        value = match.group()
        return "" if value.startswith(("//", "/*")) else '""'

    return token.sub(replace, text)


def class_body(text, name):
    match = re.search(r"\bclass\s+" + re.escape(name) + r"\b", text)
    if not match:
        raise AssertionError(f"Missing class {name}")
    start = text.index("{", match.end())
    depth = 0
    for index in range(start, len(text)):
        if text[index] == "{":
            depth += 1
        elif text[index] == "}":
            depth -= 1
            if depth == 0:
                return text[start : index + 1]
    raise AssertionError(f"Unclosed class {name}")


class NoPersistentNotificationsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest_text = read(MAIN / "AndroidManifest.xml")
        cls.manifest = ET.fromstring(cls.manifest_text)
        cls.application = cls.manifest.find("application")
        cls.receivers = read(JAVA / "receiver/Receivers.kt")
        cls.cleanup = read(JAVA / "utils/NotificationCleanup.kt")

    def test_no_foreground_service_or_tile_is_declared(self):
        self.assertEqual(self.application.findall("service"), [])
        permissions = {
            node.get(ANDROID + "name")
            for node in self.manifest.findall("uses-permission")
        }
        self.assertFalse(any("FOREGROUND_SERVICE" in value for value in permissions))
        self.assertNotIn("foregroundServiceType", self.manifest_text)
        for node in self.application.findall("receiver"):
            self.assertNotIn("TileService", node.get(ANDROID + "name", ""))
            self.assertNotIn("android.service.quicksettings.action.QS_TILE", self.manifest_text)

    def test_legacy_notification_producers_and_layout_are_deleted(self):
        for relative in (
            "java/com/godbeast/datamonitor/service/NetworkMonitoringService.kt",
            "java/com/godbeast/datamonitor/service/MonitoringTile.kt",
            "res/layout/notification_compact_usage.xml",
        ):
            self.assertFalse((MAIN / relative).exists(), relative)

    def test_no_production_code_can_post_or_promote_an_ongoing_notification(self):
        forbidden = (
            r"\bNotificationCompat\b",
            r"\bNotification\s*\.\s*Builder\s*\(",
            r"\bNotificationChannel\s*\(",
            r"\bcreateNotificationChannel\s*\(",
            r"\bFLAG_ONGOING_EVENT\b",
            r"\bFLAG_NO_CLEAR\b",
            r"\bforegroundServiceBehavior\b",
            r"\bstartForeground(?:Service)?\s*\(",
            r"\bstartService\s*\(",
            r"\bsetForeground\s*\(",
            r"\bForegroundInfo\b",
            r"\bsetOngoing\s*\(",
            r"\bsetOnlyAlertOnce\s*\(",
            r"\bnotify\s*\(",
            r"\bsafeNotify\s*\(",
            r"\bcancelAll\s*\(",
        )
        for path in JAVA.rglob("*.kt"):
            code = kotlin_code(read(path))
            for pattern in forbidden:
                self.assertIsNone(re.search(pattern, code), f"{path}: {pattern}")

    def test_application_registered_and_cleans_before_ui_or_workers(self):
        self.assertEqual(
            self.application.get(ANDROID + "name"), ".ByteMonitorApplication"
        )
        source = read(JAVA / "ByteMonitorApplication.kt")
        body = class_body(kotlin_code(source), "ByteMonitorApplication")
        self.assertIn("super.onCreate()", body)
        self.assertIn(CLEANUP_CALL, body)
        self.assertLess(body.index("super.onCreate()"), body.index(CLEANUP_CALL))

    def test_boot_and_package_replacement_are_registered(self):
        receiver = next(
            node
            for node in self.application.findall("receiver")
            if node.get(ANDROID + "name") == ".receiver.BootReceiver"
        )
        actions = {
            node.get(ANDROID + "name")
            for node in receiver.findall("intent-filter/action")
        }
        self.assertIn("android.intent.action.BOOT_COMPLETED", actions)
        self.assertIn("android.intent.action.MY_PACKAGE_REPLACED", actions)
        self.assertEqual(receiver.get(ANDROID + "enabled"), "true")
        # These are protected system broadcasts; do not require exported=false
        # and accidentally prevent the system from delivering update cleanup.
        self.assertEqual(receiver.get(ANDROID + "exported"), "true")

    def test_receiver_cleans_for_both_actions_before_scheduling(self):
        body = kotlin_code(class_body(self.receivers, "BootReceiver"))
        self.assertIn("Intent.ACTION_BOOT_COMPLETED", body)
        self.assertIn("Intent.ACTION_MY_PACKAGE_REPLACED", body)
        self.assertIn(CLEANUP_CALL, body)
        self.assertLess(body.index(CLEANUP_CALL), body.index("UsageHistoryScheduler.bootstrap("))

    def test_restored_and_periodic_workers_clean_without_foreground_promotion(self):
        for name in ("MonitoringBootstrapWorker", "WidgetUpdateWorker", "UsageHistoryWorker"):
            body = kotlin_code(class_body(self.receivers, name))
            self.assertIn(CLEANUP_CALL, body)
            self.assertNotIn("setForeground", body)
            self.assertNotIn("ForegroundInfo", body)
        bootstrap = kotlin_code(class_body(self.receivers, "MonitoringBootstrapWorker"))
        self.assertLess(bootstrap.index(CLEANUP_CALL), bootstrap.index("onboardingCompleted.first()"))

    def test_activity_cleanup_remains_as_an_additional_entry_point(self):
        source = kotlin_code(read(JAVA / "MainActivity.kt"))
        self.assertIn(CLEANUP_CALL, source)

    def test_cleanup_targets_only_the_legacy_id_and_known_channels(self):
        expected_channels = {"USAGE_MONITOR_V1", "NetworkMonitoringActive",
                             "NetworkMonitoringActive_HIGH", "NetworkMonitoringActive_LOW"}
        expected_channels.update(
            f"SPEED_METER_V{version}_{level}"
            for version in range(2, 8)
            for level in ("HIGH", "DEFAULT")
        )
        self.assertEqual(
            set(re.findall(r'"((?:USAGE_MONITOR|NetworkMonitoringActive|SPEED_METER)[^"]*)"', self.cleanup)),
            expected_channels,
        )
        self.assertIn("private const val LEGACY_NOTIFICATION_ID = 1", self.cleanup)
        code = kotlin_code(self.cleanup)
        self.assertIn("manager.cancel(LEGACY_NOTIFICATION_ID)", code)
        self.assertIn("LEGACY_CHANNELS.forEach", code)
        self.assertIn("manager.deleteNotificationChannel(channel)", code)
        self.assertNotIn("cancelAll", code)

    def test_legacy_component_is_stop_only_and_cleanup_is_retryable(self):
        self.assertIn(
            '"com.godbeast.datamonitor.service.NetworkMonitoringService"', self.cleanup
        )
        code = kotlin_code(self.cleanup)
        self.assertIn("appContext.stopService(", code)
        self.assertNotIn("startService", code)
        self.assertIn("@Synchronized", code)
        self.assertIn("if (cleanupSucceeded) return", code)
        self.assertIn("cleanupSucceeded = succeeded", code)

    def test_ordinary_alert_permission_remains_optional(self):
        permissions = {
            node.get(ANDROID + "name")
            for node in self.manifest.findall("uses-permission")
        }
        self.assertIn("android.permission.POST_NOTIFICATIONS", permissions)
        onboarding = read(JAVA / "ui/screens/OnboardingScreen.kt")
        self.assertRegex(
            onboarding,
            r"val isEnabled\s*=\s*usageAccessGranted\s*&&\s*isIgnoringBatteryOptimizations",
        )
        self.assertIn("android.Manifest.permission.POST_NOTIFICATIONS", onboarding)

    def test_no_legacy_channel_or_custom_layout_resources_remain(self):
        forbidden = (
            "channel_usage_monitor", "notification_compact_usage", "text_today_label",
            "text_usage_separator", "text_wifi_usage", "text_mobile_usage",
        )
        for path in (MAIN / "res").rglob("*.xml"):
            text = read(path)
            for token in forbidden:
                self.assertNotIn(token, text, str(path))

    def test_android_xml_is_well_formed(self):
        for path in MAIN.rglob("*.xml"):
            ET.parse(path)

    def test_touched_kotlin_delimiters_are_balanced(self):
        paths = (
            JAVA / "ByteMonitorApplication.kt",
            JAVA / "MainActivity.kt",
            JAVA / "receiver/Receivers.kt",
            JAVA / "utils/NotificationCleanup.kt",
        )
        for path in paths:
            code = kotlin_code(read(path))
            for opening, closing in (("{", "}"), ("(", ")"), ("[", "]")):
                self.assertEqual(code.count(opening), code.count(closing), str(path))


if __name__ == "__main__":
    unittest.main()
