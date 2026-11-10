"""Settings is English-only and stripped back: no Language option, no Privacy /
Terms / Licenses pages, the About section links straight to the GitHub repo, and
no app-icon / tagline footer. Guards that no trace of the removed pieces is left.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
KT = ROOT / "app/src/main/java/com/godbeast/datamonitor"
RES = ROOT / "app/src/main/res"
SETTINGS = KT / "ui/screens/SettingsScreen.kt"
STRINGS = RES / "values/strings.xml"
JS = ROOT / "preview/app.js"
CSS = ROOT / "preview/styles.css"
REPO = "https://github.com/G0DBeasT/bytemonitor"


def kotlin_sources():
    return {p: p.read_text() for p in KT.rglob("*.kt")}


class EnglishOnlyTest(unittest.TestCase):
    def test_no_translation_folders(self):
        self.assertEqual(sorted(d.name for d in RES.glob("values-*")), ["values-night"])

    def test_language_machinery_is_deleted(self):
        self.assertFalse((KT / "ui/dialogs/LanguageDialog.kt").exists())
        self.assertFalse((KT / "utils/LocaleHelper.kt").exists())
        for path, src in kotlin_sources().items():
            for token in ("LocaleHelper", "LocaleContextWrapper", "LanguageDialog",
                          "repository.language", "viewModel.language", "setLanguage",
                          "currentAppliedLanguage", "R.string.language_", "settings_language"):
                self.assertNotIn(token, src, f"{path.name}: {token}")

    def test_repository_has_no_language_preference(self):
        saved = (KT / "data/Saved.kt").read_text()
        self.assertNotIn("LANGUAGE", saved)
        self.assertNotIn("language", saved)
        # the neighbours of the removed flow must survive
        for member in ("liveRefreshSeconds", "widgetUsageType", "widgetUpdateInterval",
                       "checkUpdatesAutomatically", "lastUpdateCheckTime",
                       "ignoredUpdateVersion", "setOnboardingCompleted"):
            self.assertIn(member, saved, member)

    def test_activity_is_fixed_english_ltr(self):
        main = (KT / "MainActivity.kt").read_text()
        self.assertNotIn("applyLocale", main)
        self.assertNotIn("localizedContext", main)
        self.assertIn("LocalLayoutDirection provides LayoutDirection.Ltr", main)

    def test_dates_and_sizes_are_english(self):
        for name in ("ui/viewmodels/HomeViewModel.kt", "ui/viewmodels/AppUsageViewModel.kt",
                     "ui/screens/AppUsageScreen.kt", "utils/SizeFormatter.kt"):
            src = (KT / name).read_text()
            self.assertNotIn("Locale.getDefault()", src, name)
        formatter = (KT / "utils/SizeFormatter.kt").read_text()
        self.assertIn("Locale.ENGLISH", formatter)
        self.assertNotIn("localizeDigits", formatter)
        self.assertNotIn("isAr", formatter)

    def test_no_language_strings(self):
        text = STRINGS.read_text()
        self.assertNotIn('name="settings_language"', text)
        self.assertNotIn('name="language_', text)
        self.assertNotIn("dialog_select_language_title", text)


class AboutSectionTest(unittest.TestCase):
    def test_legal_pages_are_gone(self):
        self.assertFalse((KT / "ui/dialogs/Legal.kt").exists())
        text = STRINGS.read_text()
        for token in ("legal_privacy_policy", "legal_terms_conditions", "legal_licenses",
                      "settings_privacy_policy", "settings_terms_conditions", "settings_licenses"):
            self.assertNotIn(token, text, token)
        settings = SETTINGS.read_text()
        for token in ("LegalDialog", "showPrivacyDialog", "showTermsDialog", "showLicensesDialog",
                      "Privacy Policy", "Terms", "Licenses"):
            self.assertNotIn(token, settings, token)

    def test_about_links_to_the_repository(self):
        settings = SETTINGS.read_text()
        self.assertIn(f'private const val REPO_URL = "{REPO}"', settings)
        self.assertIn("Intent(Intent.ACTION_VIEW, REPO_URL.toUri())", settings)
        self.assertIn("title = stringResource(R.string.settings_repo_link)", settings)
        self.assertIn('<string name="settings_repo_link">github.com/G0DBeasT/bytemonitor</string>',
                      STRINGS.read_text())
        self.assertNotIn("settings_view_source", settings)
        self.assertNotIn("proudly open source", STRINGS.read_text())

    def test_about_has_exactly_four_rows(self):
        settings = SETTINGS.read_text()
        about = settings[settings.index("settings_section_about"):]
        about = about[: about.index("\n        }")]
        self.assertEqual(about.count("SettingsItem("), 4)
        for token in ("settings_repo_link", "settings_auto_check_updates",
                      "settings_check_updates", "settings_version_label"):
            self.assertIn(token, about)

    def test_appearance_has_no_language_row(self):
        settings = SETTINGS.read_text()
        appearance = settings[settings.index("settings_section_appearance"):
                              settings.index("settings_section_refresh")]
        self.assertNotIn("Language", appearance)
        self.assertNotIn("Icons.Rounded.Language", settings)

    def test_no_branding_footer_anywhere_in_settings(self):
        settings = SETTINGS.read_text()
        for token in ("Private by design", "version-block", "PainterResource(R.mipmap",
                      "ic_launcher", "100% offline"):
            self.assertNotIn(token, settings, token)


class PreviewSettingsTest(unittest.TestCase):
    def setUp(self):
        self.js = JS.read_text()
        self.css = CSS.read_text()

    def test_language_removed(self):
        for token in ("LANGUAGES", "dlg-language", "pick-language", "Select Language",
                      'title: "Language"', "state.settings.language"):
            self.assertNotIn(token, self.js, token)

    def test_legal_removed(self):
        for token in ("dlg-privacy", "dlg-terms", "dlg-licenses", "Privacy Policy",
                      "Terms & Conditions", "Open Source Licenses"):
            self.assertNotIn(token, self.js, token)

    def test_repo_link_row(self):
        self.assertIn(f'const REPO_URL = "{REPO}";', self.js)
        start = self.js.index('const about = settingsGroup(')
        about = self.js[start:self.js.index('return `<div class="stack"', start)]
        self.assertIn('settingsRow({ icon: "github", title: REPO_LABEL, href: REPO_URL })', about)
        self.assertNotIn("Source Code", about)
        self.assertNotIn("act-source", self.js)
        # rendered as a real anchor that opens the repo
        self.assertIn('href="${href}" target="_blank" rel="noopener noreferrer"', self.js)

    def test_branding_footer_removed(self):
        for token in ("version-block", "Private by design", "100% offline", "ByteMonitor 2.4.0<"):
            self.assertNotIn(token, self.js, token)
        self.assertNotIn(".version-block", self.css)
        self.assertNotIn("assets/icon.png", self.js[self.js.index("function renderSettings"):
                                                 self.js.index("/* ---------------- widgets route")])

    def test_about_group_shape(self):
        start = self.js.index('const about = settingsGroup(')
        about = self.js[start:self.js.index('return `<div class="stack"', start)]
        self.assertEqual(about.count("settingsRow("), 4)


if __name__ == "__main__":
    unittest.main()
