# Issue backlog — 21 drafts (TEMPORARY FOLDER)

> ## ⚠️ Delete this folder once the issues are filed
>
> This directory is a **staging area**, not documentation. Its only purpose is to be copied into
> GitHub issues and then removed, so the repository never carries a second, drifting copy of the
> issue tracker.
>
> ```bash
> cd docs/issue-backlog && ./create-issues.sh G0DBeasT/bytemonitor
> # ...then, from the repository root, once all 21 issues exist:
> git rm -r docs/issue-backlog
> git commit -m "Remove issue backlog drafts (filed as GitHub issues)"
> git push
> ```
>
> If you file them by hand instead, delete this folder in the same PR/session you finish filing.
> Leaving it in place means someone will later "fix" a draft that no longer matches the real issue.

---

## What this is

A static code review of commit `649fdcb` (branch `master`) produced 21 findings. Each file
`01.md` … `21.md` is a ready-to-paste issue body:

- **Summary** — the problem in two sentences.
- **Where** — exact `file:line` references (plus the symbol to search if lines have drifted).
- **Why it matters** — user/release impact, so priority is obvious months later.
- **Suggested fix** — a concrete approach, not just "clean this up".
- **Acceptance criteria** — checkboxes, so "done" is unambiguous.

`manifest.tsv` holds `number ⇥ title ⇥ labels` in filing order.

## How to file

```bash
gh auth login                 # your own account, with Issues write on the repo
cd docs/issue-backlog
./create-issues.sh G0DBeasT/bytemonitor
```

The script creates the labels it needs if they are missing, skips issues whose title already exists
(re-runnable), writes `created-issues.txt` with the URLs, and stops immediately with an explanation
if the token cannot create issues.

## The backlog

| # | Priority | Labels | Issue |
|---|----------|--------|-------|
| 01 | P0 | bug, performance | Monitoring loop rebroadcasts widget updates every second and re-queries network stats every 2s |
| 02 | P0 | bug | MONTH chart ignores the configured monthly reset day, so chart and summary disagree |
| 03 | P0 | bug | Home chart uses fixed 24-hour days, breaking across DST |
| 04 | P0 | bug, performance | Service and QS tile read DataStore with `runBlocking` in `attachBaseContext` |
| 05 | P0 | performance, code-quality | Widget providers: unscoped coroutines, a DataStore read per update, ~450 duplicated lines |
| 06 | P0 | bug, i18n | Hour axis labels are mangled by string surgery ("1p", broken in other locales) |
| 07 | P0 | performance | Home chart runs 2 `NetworkStatsManager` queries per bar (48+ on cold start) |
| 08 | P0 | bug, performance | `AppUpdateHelper`: new `OkHttpClient` per check, no timeouts, unstructured coroutine |
| 09 | P1 | play-store, bug | Play policy and permission risks: unused BILLING permission, battery-optimization gate, `specialUse` FGS |
| 10 | P1 | bug | Monitoring on/off has three independent code paths and no failure handling |
| 11 | P1 | testing | No unit or instrumentation tests, and the core logic is hard to test |
| 12 | P1 | ci, testing | No CI pipeline (no `.github/workflows`) |
| 13 | P1 | code-quality | No dependency injection; ViewModel factories hand-rolled in seven places |
| 14 | P1 | code-quality, bug | Usage-period and reset-day math duplicated in five places |
| 15 | P2 | code-quality | Dead code and monolith files (unused receiver, unused widget setting, `delay(500)` hack, 26 unused strings) |
| 16 | P2 | code-quality, performance | Unused dependencies and disabled KSP incremental build |
| 17 | P2 | i18n | 42 strings are untranslated in all 17 locales |
| 18 | P2 | i18n | Hardcoded English strings and forced-English time formatting |
| 19 | P2 | i18n | Locale handling: deprecated `updateConfiguration`, no `localeConfig` / `LocaleManager` |
| 20 | P3 | documentation | README is inaccurate and incomplete; no CONTRIBUTING/templates; USDT placeholder still published |
| 21 | P3 | code-quality, ci | Build config hygiene: versionCode drift, unconditional `signingConfig`, template ProGuard rules |

## Suggested order of work

1. **#11 + #14** — extract one `UsagePeriod` helper with unit tests; fixes #02 and #03 and unblocks #01/#05/#07.
2. **#12** — CI, so every later change is verified (lint, tests, translation parity).
3. **#01, #05, #07** — the battery/performance cluster (biggest user-visible win).
4. **#10, #09** — reliability and Play-release risk.
5. **#04, #06, #08, #13** — smaller correctness/quality items.
6. **#15 – #21** — cleanup, i18n sweep, docs, build config.
