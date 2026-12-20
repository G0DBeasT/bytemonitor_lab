import io
import os
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest.mock import patch

import release_notes


class ReleaseNotesTest(unittest.TestCase):
    def test_fastlane_bullets_group_in_app_order(self):
        notes = release_notes.format_notes("""
            • Fixed totals
            • Added previews
            • Updated colors
            • Optimized queries
            • Fixed totals
            • Released v0.0.23 (versionCode 5)
        """)
        self.assertEqual(notes, (
            "## New\n- Added previews\n\n## Fixes\n- Fixed totals\n\n"
            "## Performance\n- Optimized queries\n\n## Changes\n- Updated colors"
        ))

    def test_explicit_categories_override_guessing(self):
        notes = release_notes.format_notes("""
            ## New
            * Improved theme picker
            - Fixes: Missing labels
            ### Changes
            • Added contrast to icons
            **Full Changelog**: https://example.org/compare/old...new
        """)
        self.assertEqual(notes, (
            "## New\n- Improved theme picker\n\n## Fixes\n- Missing labels\n\n"
            "## Changes\n- Added contrast to icons"
        ))

    def test_empty_categories_and_metadata_do_not_create_cards(self):
        self.assertEqual(release_notes.format_notes(
            "## Fixes\n•\n• Configured release v0.0.22 with versionCode 4"
        ), "")

    def test_missing_file_uses_only_commits_since_previous_release(self):
        env = {
            "APP_VERSION_CODE": "999", "GITHUB_REF_NAME": "v2.0.0",
            "GITHUB_SERVER_URL": "https://github.com", "GITHUB_REPOSITORY": "owner/repo",
        }
        output = io.StringIO()
        with (
            patch.dict(os.environ, env),
            patch.object(release_notes.Path, "is_file", return_value=False),
            patch.object(release_notes, "git", side_effect=["v1.0.0", "fix(ui): Restore labels"]) as git,
            redirect_stdout(output), redirect_stderr(io.StringIO()),
        ):
            release_notes.main()
        self.assertIn("v1.0.0..HEAD", git.call_args.args)
        self.assertEqual(output.getvalue(), (
            "## Fixes\n- Restore labels\n\n"
            "**Full Changelog**: https://github.com/owner/repo/compare/v1.0.0...v2.0.0\n"
        ))


if __name__ == "__main__":
    unittest.main()
