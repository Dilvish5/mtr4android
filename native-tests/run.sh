#!/bin/sh
# SPDX-License-Identifier: MIT
# Copyright (c) 2026 MTR - Multi Trace Route contributors.
set -eu
test_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
test_build=$(mktemp -d "${TMPDIR:-/tmp}/mtr-native.XXXXXX")
trap 'rm -rf "$test_build"' EXIT HUP INT TERM
compiler=${CXX:-g++}
"$compiler" -std=c++17 -O2 -g -Wall -Wextra -Wpedantic -Wconversion -Wshadow \
  -pthread -I"$test_root/app/src/main/cpp" \
  "$test_root/app/src/main/cpp/probe_engine.cpp" \
  "$test_root/native-tests/probe_tests.cpp" -o "$test_build/probe-tests"
"$test_build/probe-tests"
