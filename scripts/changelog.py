"""Check, archive and render the repository's Keep a Changelog entries."""

import argparse
from datetime import date, datetime, timezone
from pathlib import Path
import re


VERSION = r"(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){2}"
TYPES = ["Security", "Removed", "Changed", "Deprecated", "Fixed", "Added"]
UNRELEASED = "## [Unreleased]"


def require(condition, message):
    if not condition:
        raise SystemExit(f"CHANGELOG.md: {message}")


def parse(text):
    content, marker, footer = text.partition("\n[Unreleased]: ")
    require(content.startswith("# Changelog\n") and marker, "missing title or Unreleased link")
    links = {}
    for name, url in re.findall(r"^\[([^\]]+)\]: (https://\S+)$", marker + footer, re.M):
        require(name not in links, f"duplicate link for {name}")
        links[name] = url

    entries = {}
    for section in re.split(r"^## ", content, flags=re.M)[1:]:
        title, _, body = section.partition("\n")
        if not entries:
            require("## " + title == UNRELEASED, "Unreleased must come first")
            name = "Unreleased"
        else:
            match = re.fullmatch(rf"\[({VERSION})\] - (\d{{4}}-\d{{2}}-\d{{2}})(?: \[YANKED\])?", title)
            if match is None:
                raise SystemExit(f"CHANGELOG.md: invalid release heading {title}")
            name, day = match.groups()
            date.fromisoformat(day)
        require(name in links and name not in entries, f"missing link or duplicate heading for {name}")
        blocks = re.split(r"^### ", body, flags=re.M)[1:]
        require(blocks or (name == "Unreleased" and not body.strip()), f"no changes for {name}")
        seen = set()
        for block in blocks:
            kind, _, items = block.partition("\n")
            require(kind in TYPES and kind not in seen, f"unknown or duplicate type {kind}")
            require(re.search(r"^- \S", items, re.M), f"empty {kind} in {name}")
            seen.add(kind)
        entries[name] = body.strip()
    require(len(entries) >= 2, "expected Unreleased and a dated release")
    latest = list(entries)[1]
    match = re.fullmatch(r"(https://github\.com/[^/]+/[^/]+)/compare/([^/]+)\.\.\.main",
                         links["Unreleased"])
    if match is None:
        raise SystemExit("CHANGELOG.md: invalid Unreleased comparison")
    repo, base = match.groups()
    require((base == f"v{latest}" and links[latest].endswith(f"...{base}"))
            or (re.fullmatch(r"[a-f0-9]{40}", base) and links[latest] == f"{repo}/commit/{base}"),
            "Unreleased must start from the latest entry")
    return entries, links


def archive(text, version, day):
    entries, links = parse(text)
    require(re.fullmatch(VERSION, version) and version not in links, "expected a new X.Y.Z version")
    latest = list(entries)[1]
    require(tuple(map(int, version.split("."))) > tuple(map(int, latest.split("."))),
            f"expected a version newer than {latest}")
    require(entries["Unreleased"], "add notable changes before preparing a release")
    previous = links["Unreleased"].removesuffix("...main")
    repo = previous.split("/compare/")[0]
    result = text.replace(UNRELEASED, f"{UNRELEASED}\n\n## [{version}] - {day}", 1)
    result = result.replace(
        f'[Unreleased]: {links["Unreleased"]}',
        f"[Unreleased]: {repo}/compare/v{version}...main\n[{version}]: {previous}...v{version}", 1)
    parse(result)
    return result


def notes(text, tag):
    entries, links = parse(text)
    require(re.fullmatch(rf"v{VERSION}(?:-[\w.-]+)?", tag), "expected a version tag")
    name = "Unreleased" if "-" in tag else tag[1:]
    require(entries.get(name), f"missing changes for {tag}")
    url = links[name]
    if name == "Unreleased":
        url = url.removesuffix("main") + tag
    repo = links["Unreleased"].split("/compare/")[0]
    return (f"{entries[name]}\n\n[Full changes]({url}) · "
            f"[Contributors]({repo}/graphs/contributors)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check")
    prepare = commands.add_parser("prepare")
    prepare.add_argument("version")
    prepare.add_argument("--date", type=date.fromisoformat, default=datetime.now(timezone.utc).date())
    commands.add_parser("notes").add_argument("tag")
    args = parser.parse_args()
    path = Path("CHANGELOG.md")
    text = path.read_text(encoding="utf-8")
    if args.command == "prepare":
        path.write_text(archive(text, args.version, args.date), encoding="utf-8")
    elif args.command == "notes":
        print(notes(text, args.tag))
    else:
        parse(text)


if __name__ == "__main__":
    main()
