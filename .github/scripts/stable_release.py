"""Trusted GitHub Actions entry points for a stable release with a dated changelog."""

from datetime import date, datetime, timezone
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args, token=None):
    env = os.environ.copy()
    author = env.pop("PR_TOKEN", "")
    if token == "author":
        require(author, "Missing PR author token.")
        env["GH_TOKEN"] = author
    return subprocess.check_output(args, text=True, env=env).strip()


def api(path):
    return json.loads(run("gh", "api", f"repos/{{owner}}/{{repo}}/{path}"))


def summary(message):
    print(message, flush=True)
    with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as output:
        print(message, file=output)


def stable(version):
    require(re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}", version),
            "Expected a stable X.Y.Z version without a v prefix.")
    return tuple(map(int, version.split(".")))


def generate(version, prepared_on):
    requested = stable(version)
    latest = api("releases/latest")["tag_name"]
    require(requested > stable(latest.removeprefix("v")), f"Choose a version newer than {latest}.")
    current = ET.parse("pom.xml").findtext("{*}version") or ""
    require(current.endswith("-SNAPSHOT"), "Merge the next SNAPSHOT PR before starting a release.")
    require(not run("git", "ls-remote", "origin", f"refs/tags/v{version}"), "Tag already exists.")
    run("git", "config", "user.name", "github-actions[bot]")
    run("git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com")
    run("python3", "scripts/set-maven-reactor-version.py", ".", version)
    run("bash", "scripts/verify-release-pom-metadata.sh")
    run("python3", "scripts/changelog.py", "prepare", version, "--date", prepared_on)
    run("git", "add", "-u", "--", "CHANGELOG.md", "pom.xml", "jfoundry-boms/*/pom.xml")
    run("git", "diff", "--cached", "--check")
    require(not run("git", "diff", "--name-only"), "Unexpected edits outside publication POMs and CHANGELOG.md.")
    return run("git", "write-tree")


def prepare(version, auto_merge, prepared_on):
    branch = f"codex/prepare-{version}"
    title = f"chore(release): prepare {version}"
    require(not run("git", "ls-remote", "origin", f"refs/heads/{branch}"),
            f"{branch} exists. Inspect the existing branch and PR.")
    run("git", "switch", "-c", branch)
    run("git", "commit", "-m", title)
    run("git", "push", "-u", "origin", branch)
    url = run("gh", "pr", "create", "--base", "main", "--head", branch, "--title", title,
              "--body", f"Archive changes and align Maven versions and SCM tags for v{version}. Metadata checks passed. "
              "Review CI and the public API comparison before approving publication.", token="author")
    number = url.rsplit("/", 1)[-1]
    require(number.isdecimal(), "Could not identify the release PR.")
    summary(f"[Release PR #{number}]({url}). If prompted, select **Approve workflows** on the PR.")
    if not auto_merge:
        summary("Squash and merge this PR manually after CI passes.")
    dispatched = run("gh", "workflow", "run", "complete-release.yml", "--ref", "main",
                     "-f", f"version={version}", "-f", f"pr={number}",
                     "-f", f"prepared_on={prepared_on}",
                     "-f", f"auto_merge={str(auto_merge).lower()}")
    summary(f"Follow **Complete Release Preparation** for checks and tagging. {dispatched}")


def wait_for_ci(sha, event):
    print(f"Waiting for {event} CI on {sha}", flush=True)
    while True:
        runs = api(f"actions/workflows/ci.yml/runs?head_sha={sha}&event={event}&per_page=1")["workflow_runs"]
        if runs and runs[0]["status"] == "completed" and runs[0]["conclusion"] != "action_required":
            result = runs[0]
            require(result["head_sha"] == sha and result["conclusion"] == "success",
                    f"CI did not pass: {result['html_url']}")
            jobs = api(f"actions/runs/{result['id']}/jobs?per_page=100")["jobs"]
            passed = {job["name"] for job in jobs if job["conclusion"] == "success"}
            required = {"Merge gate", "Test (Java 25)", "Package artifacts", "Maven 4 compatibility"}
            if event == "pull_request":
                required.add("Dependency Review")
            require(required <= passed, f"Missing checks: {sorted(required - passed)}")
            summary(f"[Full CI passed for {sha[:8]}]({result['html_url']})")
            return
        time.sleep(30)


def check_commit(sha, base, tree):
    commit = api(f"git/commits/{sha}")
    require([parent["sha"] for parent in commit["parents"]] == [base]
            and commit["tree"]["sha"] == tree, "Expected exactly the generated version change.")


def complete(version, auto_merge, tree, number):
    require(re.fullmatch(r"[1-9][0-9]*", number), "Invalid PR number.")
    base = os.environ["GITHUB_SHA"]
    path = f"pulls/{number}"
    pr = api(path)
    require(pr["base"]["ref"] == "main" and pr["head"]["ref"] == f"codex/prepare-{version}"
            and pr["head"]["repo"]["full_name"] == os.environ["GITHUB_REPOSITORY"],
            "Expected a release PR from this repository into main.")
    head = pr["head"]["sha"]
    check_commit(head, base, tree)
    summary(f"Waiting for [PR #{number}]({pr['html_url']}). Approve its workflows if prompted.")
    wait_for_ci(head, "pull_request")
    pr = api(path)
    require(pr["head"]["sha"] == head and pr["base"]["ref"] == "main", "PR changed during CI.")
    merged_here = auto_merge and not pr["merged"]
    if merged_here:
        require(api("git/ref/heads/main")["object"]["sha"] == base, "main advanced before merge.")
        run("gh", "pr", "merge", number, "--squash", "--match-head-commit", head,
            "--subject", f"chore(release): prepare {version}")
        pr = api(path)
    while not pr["merged"]:
        require(pr["state"] == "open" and pr["head"]["sha"] == head, "PR changed or closed.")
        time.sleep(30)
        pr = api(path)
    require(pr["head"]["sha"] == head, "PR head changed.")
    commit = pr["merge_commit_sha"]
    check_commit(commit, base, tree)
    require(api("git/ref/heads/main")["object"]["sha"] == commit, "main advanced after merge.")
    # GITHUB_TOKEN merges do not emit a push workflow run.
    event = "push"
    if merged_here or pr["merged_by"]["login"] == "github-actions[bot]":
        run("gh", "workflow", "run", "ci.yml", "--ref", "main")
        event = "workflow_dispatch"
    wait_for_ci(commit, event)
    run("git", "fetch", "--no-tags", "origin", "main")
    require(run("git", "rev-parse", "FETCH_HEAD") == commit, "main advanced. No tag created.")
    tag = f"v{version}"
    run("git", "tag", "-a", tag, commit, "-m", f"Release {version}")
    run("git", "push", "origin", f"refs/tags/{tag}")
    summary(f"Created {tag} at {commit}. If dispatch fails, retry Release with this tag.")
    # A token-created tag does not trigger Dispatch stable release.
    link = run("gh", "workflow", "run", "release.yml", "--ref", "main", "-f", f"release_tag={tag}")
    summary(f"Review and approve **Release** for {tag}. {link}")


if __name__ == "__main__":
    require(os.environ["GITHUB_REF"] == "refs/heads/main"
            and os.environ["GITHUB_REPOSITORY"] == "huahill/jfoundry", "Expected trusted main.")
    version = os.environ["VERSION"]
    auto_merge = os.environ["AUTO_MERGE"] == "true"
    # Rebuild the same tree even when the second workflow runs after midnight UTC.
    prepared_on = (datetime.now(timezone.utc).date() if sys.argv[1] == "prepare"
                   else date.fromisoformat(os.environ["PREPARED_ON"])).isoformat()
    tree = generate(version, prepared_on)
    if sys.argv[1] == "prepare":
        prepare(version, auto_merge, prepared_on)
    elif sys.argv[1] == "complete":
        complete(version, auto_merge, tree, os.environ["PR_NUMBER"])
    else:
        raise SystemExit("Expected prepare or complete.")
