## Summary
Describe the changes and why they are needed.

## Verification
- [ ] `./gradlew testDebugUnitTest --stacktrace` passes
- [ ] `./gradlew lintDebug --stacktrace` passes
- [ ] `./gradlew assembleDebug --stacktrace` passes
- [ ] Tested on an Android device or emulator (include Android version)

## Checklist
- [ ] No analytics, telemetry, or proprietary Play Services dependencies added
- [ ] Preserves clean chart styling (no dotted baselines or zero-usage dots)
- [ ] Any new domain or database logic includes unit tests under `app/src/test/`
