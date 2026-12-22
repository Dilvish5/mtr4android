# Native engine checks

The native code is original MIT-licensed code. It uses unprivileged Linux socket
APIs and does not embed MTR, traceroute, packet-capture libraries or their source.

Run on Linux with a C++17 compiler:

```sh
sh native-tests/run.sh
```

The suite checks bounded parsing and attribution of synthetic ICMP error-queue
messages, TCP accepted/refused ports, UDP silent/closed ports, ICMP echo over
IPv4 and IPv6, invalid targets, and destruction during concurrent probes. Only
loopback traffic is generated. ICMP tests are explicitly skipped when the host
does not permit ping sockets; the rest must pass.

Build the single-probe developer CLI:

```sh
g++ -std=c++17 -O2 -pthread -Iapp/src/main/cpp \
  app/src/main/cpp/probe_engine.cpp native-tests/probe_cli.cpp \
  -o /tmp/mtr-probe
/tmp/mtr-probe 4 icmp 127.0.0.1 443 1 1500
```

## Android instrumentation checks

With a connected Android emulator or device, run:

```sh
./gradlew connectedDebugAndroidTest
```

`NativeAndroidTest` exercises the actual JNI library in the target application's
UID. Its ten loopback tests cover IPv4/IPv6 ICMP echo, accepted/refused TCP
connections, and closed/silent UDP ports. The UDP closed-port cases also exercise
actual ICMP error-queue decoding. The Android ICMP tests are assertions, not
silently skipped checks.

These are endpoint checks: a loopback probe with TTL/Hop Limit 1 does not traverse
a router. Even a successful run does **not** validate intermediate TCP or ICMP
Time Exceeded responses, real-network loss interpretation or TCP SYN retry
accounting. Those require the controlled-router tests described below.

## Measurement semantics

- Each native call owns a new socket. Kernel demultiplexing isolates replies
  from other calls; ICMP echo payload and sequence are checked as well.
- Hop addresses come from actual ICMP errors. They are never inferred from
  connect duration or borrowed from a different probe protocol.
- A TCP call is a connect attempt, not a crafted one-SYN packet. The kernel may
  retransmit. `TCP_INFO` counters are included when available; returned time is
  elapsed connect/probe time. A refusal is a response, while an open silent UDP
  port remains unconfirmed.
- An un-attributed socket error is excluded from network loss statistics. A
  timeout does not prove the device lacks TCP hop-error-queue support.
- Source ports and ICMP identifiers can vary between probes. ECMP path
  stability is not guaranteed; this is not a Paris-traceroute implementation.
- Session cancellation is cooperative and bounded by 40 ms poll slices.
  Destroy removes the registry entry while in-flight calls retain shared
  ownership; another thread never closes a socket being polled.

## Device validation still required

Host tests do not establish compatibility with Android SELinux/OEM kernels,
mobile NAT64, VPNs, or real routers. Before production, test an ordinary APK on
real Android devices and capture traffic at a controlled router. Inject ICMP
response limiting and forwarding loss separately, and verify TCP retransmission
counts against capture. Verify IPv4/IPv6 TTL-expired hop discovery, open/closed
TCP ports, filtering, network changes and scoped IPv6 addresses.
