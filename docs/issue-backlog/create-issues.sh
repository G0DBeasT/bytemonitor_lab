#!/usr/bin/env bash
# Files the review backlog (01.md … 21.md) as GitHub issues.
#
#   ./create-issues.sh                 # defaults to G0DBeasT/bytemonitor
#   ./create-issues.sh owner/repo
#
# Requires your own authenticated gh CLI (`gh auth login`) with Issues write on the repo.
# Idempotent: issues whose exact title already exists are skipped.
#
# NOTE: this whole folder (docs/issue-backlog) is temporary — delete it after filing:
#   git rm -r docs/issue-backlog
#   git commit -m "Remove issue backlog drafts (filed as GitHub issues)"
set -uo pipefail
cd "$(dirname "$0")"
REPO="${1:-G0DBeasT/bytemonitor}"

command -v gh >/dev/null || { echo "ERROR: gh CLI not installed (https://cli.github.com)"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "ERROR: not logged in. Run: gh auth login"; exit 1; }

ensure_label() {
  gh label list --repo "$REPO" --limit 200 --json name --jq '.[].name' 2>/dev/null \
    | grep -Fxq "$1" || gh label create "$1" --repo "$REPO" --color "$2" --description "$3" >/dev/null 2>&1
}
ensure_label bug           d73a4a "Something isn't working"
ensure_label performance   fbca04 "Costs battery, CPU or time"
ensure_label testing       bfd4f2 "Tests and testability"
ensure_label ci            c5def5 "Build / CI / automation"
ensure_label i18n          d4c5f9 "Translations and locales"
ensure_label code-quality  e99695 "Structure, duplication, dead code"
ensure_label play-store    f9d0c4 "Google Play policy and release risk"
ensure_label documentation 0075ca "Improvements or additions to documentation"

EXISTING=$(gh issue list --repo "$REPO" --state all --limit 500 --json title --jq '.[].title' 2>/dev/null)

created=0; skipped=0; failed=0
: > created-issues.txt
while IFS=$'\t' read -r num title labels; do
  [ -z "${num:-}" ] && continue
  if printf '%s\n' "$EXISTING" | grep -Fxq "$title"; then
    echo "skip   $num  $title"; skipped=$((skipped+1)); continue
  fi
  out=$(gh issue create --repo "$REPO" --title "$title" --label "$labels" --body-file "$num.md" 2>&1)
  if [ $? -eq 0 ]; then
    echo "added  $out"
    printf '%s\t%s\t%s\n' "$num" "$title" "$out" >> created-issues.txt
    created=$((created+1))
  else
    echo "FAILED $num  $title"; echo "       $out"; failed=$((failed+1))
    case "$out" in
      *"Resource not accessible by integration"*|*"403"*)
        echo; echo "This token cannot create issues (needs Issues: write). Stopping."
        exit 1;;
    esac
  fi
done < manifest.tsv

echo
echo "created=$created  skipped=$skipped  failed=$failed"
echo "View: https://github.com/$REPO/issues"
echo
if [ "$skipped" -eq 0 ] && [ "$failed" -eq 0 ]; then
  cat <<'DONE'
All 21 issues are filed. This folder has done its job — please remove it now:

    git rm -r docs/issue-backlog
    git commit -m "Remove issue backlog drafts (filed as GitHub issues)"
    git push

DONE
else
  echo "Some issues were skipped/failed — keep this folder until the backlog is complete."
fi
