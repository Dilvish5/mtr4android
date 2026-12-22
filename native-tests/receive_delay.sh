#!/bin/sh
# SPDX-License-Identifier: MIT
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
g++ -std=c++17 -O2 -pthread -Iapp/src/main/cpp app/src/main/cpp/probe_engine.cpp native-tests/receive_delay.cpp -Wl,--wrap=recvmsg,--wrap=recvfrom -o "$tmp/delay"
"$tmp/delay"
