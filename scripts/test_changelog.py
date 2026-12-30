"""Exercise changelog releases without editing the checkout or contacting GitHub."""

from datetime import date
from pathlib import Path
import unittest

import changelog


LOG = """# Changelog

## [Unreleased]

### Added

- New option.

## [1.0.0] - 2025-12-31

### Fixed

- Old issue.

[Unreleased]: https://github.com/example/project/compare/v1.0.0...main
[1.0.0]: https://github.com/example/project/compare/v0.9.0...v1.0.0
"""
DAY = date(2026, 1, 1)


class ChangelogTest(unittest.TestCase):
    def test_repository_changelog(self):
        path = Path(changelog.__file__).resolve().parents[1] / "CHANGELOG.md"
        changelog.parse(path.read_text(encoding="utf-8"))

    def test_rollover_preserves_history_and_renders_only_requested_notes(self):
        updated = changelog.archive(LOG, "1.1.0", DAY)
        self.assertIn("## [Unreleased]\n\n## [1.1.0] - 2026-01-01", updated)
        self.assertIn("/compare/v1.1.0...main", updated)
        self.assertEqual(changelog.notes(LOG, "v1.0.0"), changelog.notes(updated, "v1.0.0"))
        body = changelog.notes(updated, "v1.1.0")
        self.assertIn("New option.", body)
        self.assertIn("/compare/v1.0.0...v1.1.0", body)
        self.assertNotIn("Old issue.", body)
        self.assertNotIn("...main", body)
        self.assertNotIn("Unreleased", body)
        with self.assertRaises(SystemExit):
            changelog.archive(updated, "1.2.0", DAY)

    def test_prerelease_uses_pending_changes_without_archiving(self):
        body = changelog.notes(LOG, "v1.1.0-RC1")
        self.assertIn("/compare/v1.0.0...v1.1.0-RC1", body)
        self.assertNotIn("Old issue.", body)

    def test_rejects_invalid_or_duplicate_releases_and_missing_notes(self):
        for version in ("0.9.9", "1.0.0", "1.0", "v1.0.1", "01.2.0"):
            with self.subTest(version=version), self.assertRaises(SystemExit):
                changelog.archive(LOG, version, DAY)
        with self.assertRaises(SystemExit):
            changelog.notes(LOG, "v1.2.0")

    def test_rejects_broken_structure(self):
        for bad in (LOG.replace("v1.0.0...main", "v0.9.0...main"),
                    LOG.replace("Added", "Misc"), LOG.replace("- New option.", ""),
                    LOG.replace("[1.0.0]:", "[0.0.0]:"), LOG.replace("Unreleased", "Next"),
                    LOG.replace("### Fixed", "### Fixed\n\n- First.\n\n### Fixed")):
            with self.subTest(bad=bad), self.assertRaises(SystemExit):
                changelog.parse(bad)


if __name__ == "__main__":
    unittest.main()
