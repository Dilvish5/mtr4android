# Device and measurement validation

Use this matrix to record the evidence needed before a public production release. A row is not passed until the indicated test is performed on the identified build/device. Unit tests and host-native tests do not substitute for Android/OEM networking tests.

## Record the environment

For each run record: app version/build hash, device/model, Android version, kernel version, ABI, 4 KB or 16 KB pages, Wi-Fi/mobile/VPN, IPv4/IPv6 availability, target, protocol/port, settings, and the exported report. Capture packets on a controlled router/server when validating wire behavior. Do not publish private IP/host information from another user's report without their permission.

## Core transport matrix

| Test | Expected behavior | Evidence status |
| --- | --- | --- |
| ICMP IPv4, echo enabled | Intermediate Time Exceeded replies and endpoint echo replies | Requires physical-device validation |
| ICMP IPv6, echo enabled | IPv6 hop addresses, endpoint reply, correct scope handling | Requires physical-device validation |
| UDP IPv4, closed target port | Time Exceeded hops and terminal Port Unreachable attributed to target | Requires physical-device validation |
| UDP IPv6, closed target port | Corresponding ICMPv6 behavior | Requires physical-device validation |
| TCP IPv4, open port | Hops through error queue and an accepted endpoint connection | Requires physical-device validation |
| TCP IPv6, open port | Corresponding IPv6 behavior | Requires physical-device validation |
| TCP closed port | Refusal is a response; service state is separate from response loss | Requires physical-device validation |
| TCP filtered port | Attempt timeout; no invented endpoint reachability | Requires physical-device validation |
| TCP kernel lacking error-queue support | Explicit unsupported API when known, otherwise inconclusive; no substituted ICMP route | Requires physical-device validation |
| UDP open/silent service | No unsupported “host down” conclusion from silence | Requires physical-device validation |
| Unknown/absent IPv6 route | Clear resolution/local-route failure | Requires physical-device validation |
| IPv6 link-local literal with scope | Correct interface scope or clear local validation failure | Requires physical-device validation |

## Controlled network scenarios

1. Configure a responding intermediate router to limit only its diagnostic replies. A later responding endpoint should not produce a red “faulty router” diagnosis for that intermediate loss.
2. Drop a known proportion of probes/replies after a selected link. Confirm destination response losses and cautious suspected-region language.
3. Combine early ICMP rate limiting with a later actual impairment. The early high-loss hop must not automatically become the suspected impairment start.
4. Add an isolated delay to one router's own replies. It must not become an end-to-end latency conclusion when later replies remain faster.
5. Vary paths with ECMP. Keep multiple responder addresses under each TTL and avoid unsupported per-address loss denominators.
6. Switch Wi-Fi/mobile or remove the selected network during a trace. The session must stop or segment explicitly, with local cancellation excluded from loss.
7. Run through an already active VPN and an IPv6-only/NAT64 network. Record visibility limitations instead of claiming the hidden physical route.
8. Stop during outstanding probes and immediately start another session. No late result may contaminate the new session.

## TCP retransmission measurement

The current engine measures **connection attempts**, not raw single-SYN packet loss. Capture the packets from a controlled Android device and compare the displayed attempt count, timeout count, elapsed time and reported TCP_INFO retransmissions with the observed SYN/retry sequence. Test at least a successful first attempt, success after a dropped initial SYN/reply, final timeout, and explicit refusal. Unknown retransmission counts must stay unknown, not become a claimed zero.

## UI and lifecycle

- Narrow phone, tablet/landscape, system font scaling and TalkBack.
- Light/dark themes and readable contrast for informative versus error statuses.
- Full-length IPv6 and long reverse-DNS names without data truncation in the export.
- Rotation, background/foreground transitions and activity recreation during a trace.
- Pause on Home/screen-off with the keep-screen-on option disabled; no counting of cancelled rounds; resume and Stop while preserving committed rounds. Test rotation, rapid pause/resume, and network changes while paused.
- Repeated Start/Stop, invalid input, continuous mode and finite-round completion.
- Copy, share and document-provider save; cancelled save dialogs; storage errors.
- Save/reopen/delete a local report; inspect report text in a basic editor.
- Run the exact signed release variant with shrinking enabled.
- Validate the installed artifact on a 16 KB page-size system.

## Release evidence

Keep a small table of completed physical-device tests in the release notes. Separate **passed**, **failed**, **not supported** and **not tested**. Do not present screenshots or successful compilation as proof that all six transport/family combinations work on every device.

## 0.2.0 regression checks on controlled routes

- Confirm that a single anomalous endpoint reply does not move the boundary. Change the route length, keep the same Android network and verify the segment after repeated evidence. Check earlier segment summaries in exported text.
- Compare default UDP and fixed-port UDP with a packet capture on the local network. Record any NAT remapping separately.
- Limit intermediate replies without dropping traffic to the destination. Check the response-limiting label and unchanged raw counters. Repeat with correlated and uncorrelated downstream timeouts.
- Compare high-TTL TCP attempts against the service logs and against the separate endpoint row. Check an accepting listener, active refusal and silent filtering.
- Run a silent route for several minutes. Verify that Stop cancels outstanding work and excludes partial rounds.
