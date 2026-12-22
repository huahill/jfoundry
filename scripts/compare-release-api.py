#!/usr/bin/env python3
"""Compare exported Java declarations in the previous release and the packaged reactor."""

import difflib
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import tempfile
from zipfile import ZipFile


def declarations(jars: list[Path]) -> list[str]:
    classes = set()
    for jar in jars:
        with ZipFile(jar) as archive:
            for name in archive.namelist():
                if name.startswith("io/huahill/jfoundry/") and name.endswith(".class"):
                    classes.add(name[:-6].replace("/", "."))
    if not classes:
        raise ValueError("No JFoundry classes found")
    classpath = os.pathsep.join(map(str, jars))
    result = []
    names = sorted(classes)
    for index in range(0, len(names), 200):
        output = subprocess.check_output(
            ["javap", "-protected", "-classpath", classpath, *names[index:index + 200]], text=True)
        exported = False
        for line in output.splitlines():
            if line.endswith("{"):
                exported = line.startswith(("public ", "protected "))
            if exported and line and not line.startswith("Compiled from "):
                result.append(line + "\n")
            if line == "}":
                exported = False
    if not result:
        raise ValueError("No public declarations found")
    return result


def compare(previous: str, current: str, evidence: Path) -> None:
    with tempfile.TemporaryDirectory() as directory, tarfile.open(evidence, "r:gz") as archive:
        before = []
        for member in archive:
            if (member.isfile() and member.name.startswith("release-evidence/artifacts/")
                    and member.name.endswith(f"-{previous}.jar") and "-integration-tests-" not in member.name):
                jar = Path(directory) / Path(member.name).name
                jar.write_bytes(archive.extractfile(member).read())
                before.append(jar)
        after = sorted(
            path for path in Path(".").rglob(f"target/jfoundry-*-{current}.jar")
            if "-integration-tests-" not in path.name
            and path.parent.parent.name == path.name.removesuffix(f"-{current}.jar")
        )
        changes = difflib.unified_diff(declarations(before), declarations(after), previous, current)
        Path("public-api.diff").write_text("".join(changes) or "No declaration changes.\n", encoding="utf-8")
        print(f"Compared {len(before)} previous and {len(after)} current JARs")


if __name__ == "__main__":
    old, new, artifact = sys.argv[1:]
    if not all(re.fullmatch(r"\d+\.\d+\.\d+", version) for version in (old, new)):
        raise ValueError("Stable versions expected")
    compare(old, new, Path(artifact))
