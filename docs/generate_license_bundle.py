#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
# Copyright (c) 2026 MTR - Multi Trace Route contributors.
"""Build the offline license screen from the reviewed, pinned local notices.

No download occurs here. Update LICENSES/SOURCES.tsv after reviewing a new
upstream version, then run this script from any working directory.
"""
from __future__ import annotations

import csv
import hashlib
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
LICENSE_DIR = ROOT / "LICENSES"
BUNDLED = (
    "Apache-2.0.txt",
    "AndroidX-LICENSE.txt",
    "Kotlin-COPYRIGHT.txt",
    "Kotlin-ThreeTen-BSD.txt",
    "Kotlin-Boost-1.0.txt",
    "Coroutines-LICENSE.txt",
    "Serialization-LICENSE.txt",
    "JetBrains-Annotations-LICENSE.txt",
    "Guava-ListenableFuture-LICENSE.txt",
    "JSpecify-LICENSE.txt",
    "LLVM-libcxx-LICENSE.txt",
    "Android-NDK-r28c-LLVM-NOTICE.txt",
    "Gradle-LICENSE.txt",
    "JUnit-EPL-1.0.txt",
    "Hamcrest-BSD.txt",
)


def main() -> None:
    with (LICENSE_DIR / "SOURCES.tsv").open(encoding="utf-8", newline="") as stream:
        sources = {row["filename"]: row for row in csv.DictReader(stream, delimiter="\t")}
    output = [
        "MTR - Multi Trace Route\nOpen-source notices and licenses\n\n",
        (ROOT / "THIRD_PARTY_NOTICES.md").read_text(encoding="utf-8"),
        "\n\nOriginal application license\n\n",
        (ROOT / "LICENSE").read_text(encoding="utf-8"),
    ]
    for name in BUNDLED:
        content = (LICENSE_DIR / name).read_bytes()
        if hashlib.sha256(content).hexdigest() != sources[name]["sha256"]:
            raise SystemExit(f"Unreviewed license text changed: {name}")
        output.extend(("\n\n" + "=" * 70 + "\n" + name + "\n" + "=" * 70 + "\n\n", content.decode("utf-8")))
    destination = ROOT / "app/src/main/assets/licenses.txt"
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text("".join(output), encoding="utf-8")
    print(f"Bundled {len(BUNDLED)} reviewed license texts ({destination.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
