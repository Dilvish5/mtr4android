#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
# Copyright (c) 2026 MTR - Multi Trace Route contributors.
"""Inventory resolved runtime POM declarations and artifact license resources.

Use the Gradle dependency report, not every file in a shared Gradle cache. This
script records evidence; a POM license field alone is not a legal review of all
bundled code. It performs no network access and does not modify dependencies.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import io
from pathlib import Path
import re
import xml.etree.ElementTree as ET
import zipfile


POM_NS = {"m": "http://maven.apache.org/POM/4.0.0"}
LICENSE_RESOURCE = re.compile(r"(?:^|/)(?:licen[cs]e(?:s)?|notice(?:s)?|copying|copyright)(?:[./_-]|$)", re.I)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def coordinates(report: str) -> list[tuple[str, str, str]]:
    found: set[tuple[str, str, str]] = set()
    for line in report.splitlines():
        if "---" not in line or "(c)" in line:
            continue
        if "FAILED" in line:
            raise ValueError("Dependency resolution failed: " + line.strip())
        match = re.search(r"---\s+([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+(?::[^\s]+)?)(?:\s+->\s+([^\s]+))?", line)
        if not match:
            continue
        parts = match.group(1).split(":")
        replacement = match.group(2)
        if replacement and ":" in replacement:
            parts = replacement.split(":")
        elif replacement:
            parts = parts[:2] + [replacement]
        if len(parts) != 3:
            raise ValueError("Version is not resolved: " + line.strip())
        found.add((parts[0], parts[1], parts[2]))
    if not found:
        raise ValueError("No resolved Maven coordinates found in dependency report")
    return sorted(found)


def archive_resources(data: bytes, prefix: str = "") -> list[tuple[str, bytes]]:
    result: list[tuple[str, bytes]] = []
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for name in archive.namelist():
            if name.endswith("/"):
                continue
            if LICENSE_RESOURCE.search(name):
                result.append((prefix + name, archive.read(name)))
            elif name == "classes.jar" or (name.startswith("libs/") and name.endswith(".jar")):
                result.extend(archive_resources(archive.read(name), prefix + name + "!"))
    return result


def primary_pom(cache: Path, coordinate: tuple[str, str, str]) -> Path:
    poms = sorted((cache / coordinate[0] / coordinate[1] / coordinate[2]).glob("*/*.pom"))
    name = ":".join(coordinate)
    if not poms:
        raise ValueError("Missing primary POM in cache: " + name)
    if len({sha256(path.read_bytes()) for path in poms}) != 1:
        raise ValueError("Conflicting cached POMs require review: " + name)
    return poms[0]


def licenses(cache: Path, coordinate: tuple[str, str, str], depth: int = 0) -> tuple[list[ET.Element], Path, tuple[str, str, str]]:
    if depth > 12:
        raise ValueError("Cyclic/deep parent POM inheritance requires review")
    pom = primary_pom(cache, coordinate)
    root = ET.fromstring(pom.read_bytes())
    declarations = root.findall("m:licenses/m:license", POM_NS)
    if declarations:
        return declarations, pom, coordinate
    parent = root.find("m:parent", POM_NS)
    if parent is None:
        raise ValueError("No explicit or inherited POM license; inspect upstream: " + ":".join(coordinate))
    parent_coord = tuple(parent.findtext("m:" + field, "", POM_NS) for field in ("groupId", "artifactId", "version"))
    if any(not part or "${" in part for part in parent_coord):
        raise ValueError("Unresolved parent POM: " + ":".join(coordinate))
    return licenses(cache, parent_coord, depth + 1)


def pom_url(coordinate: tuple[str, str, str]) -> str:
    group, artifact, version = coordinate
    repository = "https://dl.google.com/dl/android/maven2/" if group.startswith("androidx.") else "https://repo.maven.apache.org/maven2/"
    return repository + "/".join((group.replace(".", "/"), artifact, version, f"{artifact}-{version}.pom"))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", required=True, type=Path, help="Gradle releaseRuntimeClasspath dependencies report")
    parser.add_argument("--cache", required=True, type=Path, help="Gradle caches/modules-2/files-2.1 directory")
    parser.add_argument("--output", required=True, type=Path, help="Destination TSV file")
    args = parser.parse_args()
    rows = []
    for group, artifact, version in coordinates(args.report.read_text()):
        coordinate = ":".join((group, artifact, version))
        directory = args.cache / group / artifact / version
        pom = primary_pom(args.cache, (group, artifact, version))
        declarations, license_pom, license_coordinate = licenses(args.cache, (group, artifact, version))
        names = [node.findtext("m:name", "", POM_NS) for node in declarations]
        urls = [node.findtext("m:url", "", POM_NS) for node in declarations]
        archives = sorted(path for path in directory.glob("*/*") if path.suffix in (".aar", ".jar") and not path.stem.endswith(("-sources", "-javadoc")))
        resources: list[str] = []
        for archive in archives:
            for name, data in archive_resources(archive.read_bytes()):
                resources.append(f"{archive.name}!{name} [sha256={sha256(data)}]")
        rows.append({
            "coordinate": coordinate,
            "pom_license_name": " | ".join(names),
            "pom_license_url": " | ".join(urls),
            "pom_url": pom_url((group, artifact, version)),
            "pom_sha256": sha256(pom.read_bytes()),
            "license_declaring_pom_url": pom_url(license_coordinate),
            "license_declaring_pom_sha256": sha256(license_pom.read_bytes()),
            "artifact_sha256": " | ".join(path.name + "=" + sha256(path.read_bytes()) for path in archives) or "metadata/variant coordinator; no archive in cache",
            "embedded_license_resources": " | ".join(resources) or "none found in cached selected archives; upstream notice supplied separately",
        })
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]), delimiter="\t")
        writer.writeheader()
        writer.writerows(rows)
    print(f"Inventoried {len(rows)} resolved coordinates; evidence saved to {args.output}")
    print("Review licenses and bundled notices before calling the dependency set approved.")


if __name__ == "__main__":
    main()
