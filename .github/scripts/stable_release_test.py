"""Exercise the Actions release path against local Git repositories and simulated GitHub APIs."""

import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import stable_release as release


ROOT = Path(__file__).resolve().parents[2]
VERSION = "3.2.0"
PREPARED_ON = "2026-01-31"
REPO = "huahill/jfoundry"


class StableReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        original = Path.cwd()
        self.addCleanup(os.chdir, original)
        os.chdir(root)
        self.git("init", "-q", "--bare", "-b", "main", "remote")
        self.git("clone", "-q", "remote", "source")
        os.chdir("source")
        self.git("config", "user.name", "Tester")
        self.git("config", "user.email", "test@example.org")
        Path("scripts").mkdir()
        for script in ("changelog.py", "set-maven-reactor-version.py", "verify-release-pom-metadata.sh",
                       "verify-release-pom-metadata.py"):
            shutil.copy(ROOT / "scripts" / script, "scripts")
        pom = """<project><groupId>io.github.huahill</groupId><artifactId>fixture</artifactId>
<version>3.2.0-SNAPSHOT</version><scm><tag>v3.1.0</tag></scm></project>"""
        Path("CHANGELOG.md").write_text("""# Changelog

## [Unreleased]

### Added

- A capability.

## [3.1.0] - 2025-12-01

### Fixed

- An issue.

[Unreleased]: https://github.com/huahill/jfoundry/compare/v3.1.0...main
[3.1.0]: https://github.com/huahill/jfoundry/compare/v3.0.0...v3.1.0
""")
        Path("pom.xml").write_text(pom)
        bom = Path("jfoundry-boms/example/pom.xml")
        bom.parent.mkdir(parents=True)
        bom.write_text(pom)
        self.git("add", ".")
        self.git("commit", "-qm", "Base")
        self.git("push", "-q", "origin", "main")
        self.base = self.git("rev-parse", "HEAD")
        self.calls = []
        self.merged = False
        self.missing = None
        self.patches = [
            patch.dict(os.environ, GITHUB_SHA=self.base, GITHUB_REPOSITORY=REPO,
                       GITHUB_STEP_SUMMARY=str(root / "summary")),
            patch.object(release, "api", self.api),
            patch.object(release, "run", self.command),
            patch.object(release.time, "sleep", side_effect=AssertionError("Unexpected wait")),
        ]
        for item in self.patches:
            item.start()
            self.addCleanup(item.stop)

    @staticmethod
    def git(*args):
        return subprocess.check_output(["git", *args], text=True).strip()

    def command(self, *args, token=None):
        if args[0] != "gh":
            return subprocess.check_output(args, text=True).strip()
        self.calls.append(args)
        if args[1:3] == ("pr", "create"):
            self.assertEqual(token, "author")
            return "https://github.com/huahill/jfoundry/pull/42"
        if args[1:3] == ("pr", "merge"):
            self.assertIn("--squash", args)
            self.assertIn(self.head, args)
            self.merge("github-actions[bot]")
        else:
            self.assertEqual(args[1:3], ("workflow", "run"))
        return ""

    def merge(self, user):
        self.actor = user
        self.commit = self.git("commit-tree", self.tree, "-p", self.base, "-m", "Squash")
        self.git("push", "-q", "origin", self.commit + ":refs/heads/main")
        self.merged = True

    def api(self, path):
        if path == "releases/latest":
            return {"tag_name": "v3.1.0"}
        if path == "pulls/42":
            return {"base": {"ref": "main"}, "head": {"ref": "codex/prepare-" + VERSION,
                    "repo": {"full_name": REPO}, "sha": self.head}, "html_url": "PR",
                    "merged": self.merged, "merge_commit_sha": getattr(self, "commit", None),
                    "merged_by": {"login": getattr(self, "actor", "")}}
        if path.startswith("git/commits/"):
            sha = path.rsplit("/", 1)[1]
            return {"parents": [{"sha": self.git("rev-parse", sha + "^")}],
                    "tree": {"sha": self.git("rev-parse", sha + "^{tree}")}}
        if path == "git/ref/heads/main":
            return {"object": {"sha": self.git("rev-parse", "origin/main")}}
        if path.startswith("actions/workflows/ci.yml/runs?"):
            return {"workflow_runs": [{"head_sha": self.head if "event=pull_request" in path else self.commit,
                    "status": "completed", "conclusion": "success", "id": 1, "html_url": "CI"}]}
        if path == "actions/runs/1/jobs?per_page=100":
            names = ["Test (Java 25)", "Package artifacts", "Dependency Review", "Merge gate",
                     "Maven 4 compatibility"]
            return {"jobs": [{"name": name, "conclusion": "success"} for name in names if name != self.missing]}
        self.fail(path)

    def prepare(self):
        self.tree = release.generate(VERSION, PREPARED_ON)
        self.assertIn("## [3.2.0] - " + PREPARED_ON, Path("CHANGELOG.md").read_text())
        release.prepare(VERSION, True, PREPARED_ON)
        self.assertIn("prepared_on=" + PREPARED_ON, self.calls[-1])
        self.head = self.git("rev-parse", "HEAD")
        self.git("switch", "-q", "--detach", self.base)
        self.assertEqual(self.tree, release.generate(VERSION, PREPARED_ON))

    def test_auto_merge_and_annotated_tag(self):
        self.prepare()
        release.complete(VERSION, True, self.tree, "42")
        self.assertEqual("tag", self.git("cat-file", "-t", "v" + VERSION))
        self.assertEqual(self.commit, self.git("rev-parse", "v" + VERSION + "^{}"))
        self.assertEqual(["complete-release.yml", "ci.yml", "release.yml"],
                         [args[3] for args in self.calls if args[1] == "workflow"])
        with self.assertRaises(SystemExit):
            release.generate(VERSION, PREPARED_ON)

    def test_manual_merge_uses_push_ci(self):
        self.prepare()
        self.merge("maintainer")
        release.complete(VERSION, False, self.tree, "42")
        self.assertEqual(["complete-release.yml", "release.yml"],
                         [args[3] for args in self.calls if args[1] == "workflow"])

    def test_rejects_other_changes_and_missing_checks(self):
        self.prepare()
        with self.assertRaisesRegex(SystemExit, "generated version"):
            release.complete(VERSION, True, "wrong-tree", "42")
        for self.missing in ("Dependency Review", "Merge gate", "Package artifacts"):
            with self.assertRaisesRegex(SystemExit, "Missing checks"):
                release.complete(VERSION, True, self.tree, "42")
        self.assertFalse(self.merged)
        self.assertFalse(self.git("tag"))

    def test_never_tags_a_changed_squash_tree(self):
        self.prepare()
        expected = self.tree
        self.tree = self.git("rev-parse", self.base + "^{tree}")
        self.merge("maintainer")
        with self.assertRaisesRegex(SystemExit, "generated version"):
            release.complete(VERSION, False, expected, "42")
        self.assertFalse(self.git("tag"))

    def test_rejects_invalid_or_old_versions(self):
        for invalid in ("v3.2.0", "3.2.0-RC1", "3.2.0-SNAPSHOT", "3.1.0", "3.2.0\n", "3.02.0"):
            with self.assertRaises(SystemExit):
                release.generate(invalid, PREPARED_ON)
        self.assertFalse(self.git("status", "--porcelain"))


if __name__ == "__main__":
    unittest.main()
