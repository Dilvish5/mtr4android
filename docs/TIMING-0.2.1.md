# 0.2.1 timing candidate

This source update uses cy.ionescu.mtr, version code 3. It has not been built or run on Android. Earlier verification notes refer to 0.2.0 only.

ICMP echo and UDP start timing immediately before send. TCP starts timing at connect. The native engine requests SO_TIMESTAMPNS on each new socket and reads ancillary timestamps for datagrams and ICMP errors. The monotonic timer still controls deadlines. Missing, invalid or inconsistent timestamps use elapsed time measured by the calling thread. TCP connect results without a kernel receive timestamp include local scheduling delay. Actual Wi-Fi wake-up time can still contribute to the measurement.

Parallel rounds rotate the first TTL to avoid always charging a post-idle delay to TTL 1. Discovery and sequential fixed-port UDP retain their original ordering. Replies stay associated with the requested TTL.

## Host regression test

Run sh native-tests/run.sh and sh native-tests/receive_delay.sh on Linux. The latter uses linker wrappers to pause the receiving thread for 30 ms after the kernel returns a response. On loopback, the original build reported 30.48 ms for a UDP echo and 30.77 ms for a closed UDP port. The candidate reported 0.08 ms and 0.03 ms in one run. This demonstrates sensitivity to scheduling delay. It does not identify the cause of any particular Wi-Fi trace.

69 other host checks passed. The host blocked direct IPv4 and IPv6 ping sockets. No physical phone test has been performed.

## Android validation

Build with ./gradlew testDebugUnitTest lintDebug assembleDebug bundleRelease using the SDK versions in README.md. Compare 100 ICMP probes directly to the gateway with a multi-hop trace to a stable endpoint, on the same handset and network. Check best, median, average and P95 on both. Repeat with TCP and UDP and compare with the previous build. Keep raw observations. Never force earlier hops to have lower measured RTT.
