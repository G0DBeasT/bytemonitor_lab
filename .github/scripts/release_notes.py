"""Build a GitHub release body that ByteMonitor's ReleaseChangelogParser can read."""

import os
import re
import subprocess
import sys
from pathlib import Path


# Keep the headings and order in sync with ChangelogCategory in the app.
CATEGORIES = {
    "New": ("new", "feat", "feature", "features", "add", "added", "introduced"),
    "Fixes": ("fix", "fixes", "fixed", "bugfix", "bug fixes", "hotfix", "resolved", "corrected"),
    "Performance": (
        "perf", "performance", "improve", "improved", "improvements", "optim", "optimize",
        "optimized", "optimised", "refactor", "refactored", "reduced",
    ),
    "Changes": ("change", "changes", "changed", "chore", "docs"),
}
LABELS = {word: title for title, words in CATEGORIES.items() for word in words}
RELEASE_LINE = re.compile(
    r"(?:configured )?released? v\d+\.\d+\.\d+(?: \(versionCode \d+\)| with versionCode \d+)?",
    re.IGNORECASE,
)


def format_notes(text: str) -> str:
    groups = {title: [] for title in CATEGORIES}
    section = None
    for line in text.splitlines():
        item = re.sub(r"^[•*-]\s*", "", line.strip().replace("**", "")).strip()
        if not item or RELEASE_LINE.fullmatch(item) or item.casefold().startswith("full changelog:"):
            continue
        if item.startswith(("## ", "### ")):
            section = LABELS.get(item.lstrip("# ").rstrip(":").casefold())
            continue
        # Accept explicit labels (including conventional commits like fix(ui):).
        prefix = re.match(r"([\w ]+)(?:\([^)]*\))?!?:\s*(.*)", item)
        if prefix and prefix[1].casefold() in LABELS:
            category = LABELS[prefix[1].casefold()]
            item = prefix[2].strip()
            if not item:
                section = category
                continue
        else:
            category = section or LABELS.get(item.split()[0].casefold(), "Changes")
        if item not in groups[category]:
            groups[category].append(item)

    return "\n\n".join(
        f"## {title}\n" + "\n".join(f"- {item}" for item in items)
        for title, items in groups.items() if items
    )


def git(*args: str) -> str:
    return subprocess.check_output(["git", *args], encoding="utf-8").strip()


def main() -> None:
    tag = os.environ["GITHUB_REF_NAME"]
    code = os.environ["APP_VERSION_CODE"]
    changelog = Path("fastlane/metadata/android/en-US/changelogs") / f"{code}.txt"
    notes = format_notes(changelog.read_text(encoding="utf-8-sig")) if changelog.is_file() else ""

    previous = git(
        "describe", "--tags", "--first-parent", "--abbrev=0", "--always",
        "--match", "v[0-9]*", "--exclude", tag, "HEAD",
    )
    # With no matching tag, git describe --always returns a commit hash.
    if not previous.startswith("v"):
        previous = None

    if not notes:
        print(f"::warning::No entries in {changelog}. Using commit subjects.", file=sys.stderr)
        revisions = f"{previous}..HEAD" if previous else "HEAD"
        notes = format_notes(git("log", "--no-merges", "--format=%s", revisions))
    if not notes:
        sys.exit(f"No release notes found. Add entries to {changelog}.")

    print(notes)
    if previous:
        repo = f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}"
        print(f"\n**Full Changelog**: {repo}/compare/{previous}...{tag}")


if __name__ == "__main__":
    main()
