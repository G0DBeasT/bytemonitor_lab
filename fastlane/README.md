# App Store & F-Droid Metadata

This directory follows the standard [Fastlane Supply](https://docs.fastlane.tools/actions/supply/) structure (`fastlane/metadata/android/en-US/`) required for automatic listing ingestion by F-Droid and IzzyOnDroid.

## ByteMonitor release notes

Before tagging a release, write the notes once in `metadata/android/en-US/changelogs/<versionCode>.txt` using the Android version code from [app/build.gradle.kts](../app/build.gradle.kts). For example, v0.0.23 uses `5.txt`.

Use one change per line. The [release workflow](../.github/workflows/release.yml) groups entries beginning with words like `Added`, `Fixed`, and `Optimized`. Other entries default to Changes. To choose an exact card, start a line with its label, as in this example.

```text
• New: Theme mode previews
• Fixes: Update notifications now clear after installation
• Performance: Faster chart loading
• Changes: Refreshed update banner
```

Only populated cards appear. If the matching file is missing or has no usable entries, the workflow uses commit subjects since the previous release tag. If neither source has entries, the workflow stops before signing.
