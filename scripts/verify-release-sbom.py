#!/usr/bin/env python3
"""Check both aggregate CycloneDX documents before Central publication."""

import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


def verify(directory: Path, version: str) -> None:
    document = json.loads((directory / "bom.json").read_text(encoding="utf-8"))
    xml = ET.parse(directory / "bom.xml").getroot()
    if document["bomFormat"] != "CycloneDX" or xml.tag != f"{{http://cyclonedx.org/schema/bom/{document['specVersion']}}}bom":
        raise ValueError("Expected matching CycloneDX formats")

    def coordinates(component):
        return component.get("group", ""), component["name"], component.get("version", "")

    def xml_coordinates(component):
        return tuple(component.findtext(f"{{*}}{key}", "") for key in ("group", "name", "version"))

    group = "io.github.huahill"
    expected = (group, "jfoundry-parent", version)
    if (coordinates(document["metadata"]["component"]) != expected
            or xml_coordinates(xml.find("{*}metadata/{*}component")) != expected):
        raise ValueError(f"Expected aggregate SBOM for {expected}")

    components = {coordinates(item) for item in document["components"]}
    if components != {xml_coordinates(item) for item in xml.findall("{*}components/{*}component")}:
        raise ValueError("JSON and XML SBOM components differ")
    if (group, "jfoundry-domain-core", version) not in components:
        raise ValueError("Aggregate SBOM lacks the domain core")
    for owner, name, release in components:
        if owner == group and (name.endswith("-integration-tests") or release != version):
            raise ValueError(f"Unexpected reactor component {name} at {release}")
    print(f"Verified aggregate SBOM for {version} with {len(components)} component coordinates")


if __name__ == "__main__":
    verify(Path(sys.argv[1]), sys.argv[2])
