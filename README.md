# MTR - Multi Trace Route

**0.2.3** — [Wi-Fi latency fix](docs/RELEASE-0.2.3.md). Tests run [only while the app is visible](docs/RELEASE-0.2.2.md). Includes the 0.2.1 timing corrections and rotating probe order. Historical full Android build evidence refers to earlier versions only.

A small Android route diagnostic app. Original application code is released under the **MIT license**. It is intended for publication from an individual developer's Google Play account.

The app has no accounts, backend, analytics, crash-reporting SDK, advertising SDK or automatic report upload.

## 0.2.0 preview

- The preview installs alongside 0.1.0. Saved reports are private to each installation.
- Staggered probes can overlap up to three rounds. Completed rounds are processed in order. A confirmed change of endpoint TTL starts a new segment. The text export keeps summaries of up to 16 earlier segments.
- TCP includes one independent high-TTL connection attempt per round. Its totals cover the entire session. The route table covers the current segment.
- Expand a row for recent P50, P95, P99 and jitter (mean absolute change between consecutive valid RTTs in the latest 50 attempts). The longest timeout streak spans the current segment.
- Suspected loss regions require overlapping response loss in recent rounds. Different TTLs are probed at different times within each round.
- History keeps up to 100 manually saved reports.

## Features

- IPv4 and IPv6, with Auto / IPv4 / IPv6 selection and numeric or DNS targets.
- Rootless ICMP, UDP and TCP route probing. TCP and UDP support a chosen destination port.
- Repeated per-hop measurements: replies, response loss / unanswered TCP attempts, last, average, best, worst and standard-deviation RTT.
- Local, conservative interpretation that distinguishes likely reply limiting from loss that remains visible at later hops and the destination.
- Copy, share and save a readable UTF-8 `.txt` report. Explicitly saved history stays in private local storage.
- Optional reverse DNS, finite or continuous sessions, configurable timing and hop limit.
- User-started tests run only while the activity is resumed. Leaving the app pauses the trace and cancels unfinished rounds; returning resumes the session. A session ends if its selected network changes. Optional keep-screen-on while tracing (on by default).
- Material 3 interface, light/dark themes, expandable hop details and accessible control labels.

Requires **Android 10 / API 29 or later**. Native libraries are built for ARM64, ARMv7 and x86_64. The release targets API 36.

## What the measurements mean

Intermediate routers may delay, filter or limit their diagnostic replies while forwarding traffic normally. A hop with substantial nonresponse followed by responding downstream hops is marked as possible reply limiting/filtering; it is not automatically blamed for forwarding loss. The raw observations remain visible.

The interpretation is a set of local rules, not a remote AI service. It needs enough observations and treats changing paths, incomplete routes and silent destinations conservatively. It identifies a **suspected region**, not a proven faulty router. Return paths and router control-plane behavior are not observable from this test alone.

TCP uses ordinary nonblocking `connect()` attempts with TTL/hop-limit control and the Linux socket error queue. The kernel may retransmit SYNs. Its percentage therefore describes **unanswered connection attempts**, not single-packet loss. `TCP_INFO` retransmission counts are shown when available. A TCP refusal is a response; a silent UDP port does not prove the destination is down.

Only complete measurement rounds enter the statistics. Discovery probes and an interrupted partial round are excluded. By default each probe uses a separate socket. Optional fixed-port UDP reuses one connected socket and sends probes sequentially. Late replies with incomplete quoted payloads may be misattributed. This is not a Paris-traceroute implementation and does not guarantee a stable ECMP path. Multiple responder addresses at a TTL are retained, without inventing per-address loss denominators.

Rootless socket behavior, especially TCP intermediate-hop error delivery, depends on the Android/OEM kernel and network. An explicit unsupported/local error is kept separate from network loss; silence alone is inconclusive. See [the device test matrix](docs/TESTING.md).

## Build

Install JDK 17 and the following Android SDK packages, then set `ANDROID_HOME` or create an untracked `local.properties` with `sdk.dir=...`:

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" \
  "ndk;28.2.13676358" "cmake;3.22.1"
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew bundleRelease
```

The wrapper pins Gradle 8.13 and verifies its distribution checksum. The build pins Android Gradle Plugin 8.13.2, Kotlin 2.2.21 and the Compose 2025.12.01 BOM. Dependencies come from Google Maven and Maven Central.

Every push also builds the project in GitHub Actions. Open the run under **Actions** and download `MTR-0.2.3-cy.ionescu.mtr-unsigned.aab` from **Artifacts**. Sign it with your upload key before uploading it to Google Play.

Outputs:

| Artifact | Path | Use |
| --- | --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | Installable development preview, package `cy.ionescu.mtr.preview02` |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | Release bundle, package `cy.ionescu.mtr`; unsigned unless upload-key environment variables are supplied |

The debug package is separate from the eventual release package. A debug APK is not a Play production release. `cy.ionescu.mtr` is the release application ID; confirm it before the first Play upload.

Signing variables and personal-account publication steps are documented in [PUBLISHING.md](docs/PUBLISHING.md). No production signing key or credentials are included.

## Verification

```sh
# Pure JVM statistics, interpretation, input and hostile DNS parsing tests
./gradlew testDebugUnitTest

# Android resource/API/static checks
./gradlew lintDebug

# Original C++ engine, including malformed ICMP ancillary data and loopback sockets
sh native-tests/run.sh

# On a connected emulator or real Android device: real app-UID native socket tests
./gradlew connectedDebugAndroidTest
```

The instrumentation suite tests ICMP echo, TCP open/closed ports and UDP silent/closed ports on IPv4 and IPv6 loopback, without root. An additional test renders the real activity, completes a foreground trace and checks the local report save/read/delete flow. These tests do not validate Internet routers, physical-device OEM restrictions, carrier NAT64, background power management or all TCP kernel implementations. Record real-device results before a public production release.

## Project structure

| Area | Responsibility |
| --- | --- |
| `app/src/main/cpp` | Original C++17 socket engine, bounded packet/error parsing, cancellation and JNI |
| `app/src/main/java/cy/ionescu/mtr/engine` | Network-specific DNS, visibility-managed session lifecycle and probe scheduling |
| `app/src/main/java/cy/ionescu/mtr/domain` | Bounded statistics, interpretation and plain-text reporting |
| `app/src/main/java/cy/ionescu/mtr/ui` | Jetpack Compose interface |
| `app/src/main/java/cy/ionescu/mtr/storage` | Explicitly saved, private local reports |
| `app/src/test`, `app/src/androidTest`, `native-tests` | JVM, Android and native test suites |
| `docs`, `LICENSES` | Publication drafts, validation plan and dependency license texts |

No server, VPN service, packet capture of other apps, root helper or downloaded executable is required. DNS and diagnostic packets necessarily go to the selected resolver/targets; the privacy description does not claim these protocol packets are encrypted.

## Publication work still required

Supply the real developer contact details and a public privacy-policy URL, configure the personal Play account, sign with the publisher's upload key and complete applicable testing/review requirements. Verify the final merged manifest has no foreground service permission; 0.2.2 no longer uses Android foreground services.

Useful documents:

- [Personal-account publication and signing](docs/PUBLISHING.md)
- [Privacy and Data safety inventory](docs/PRIVACY_AND_DATA_SAFETY.md)
- [Store listing draft](docs/STORE_LISTING.md)
- [Privacy-policy page template](docs/privacy-policy.html)
- [Physical-device test matrix](docs/TESTING.md)
- [Checks performed on this build](docs/BUILD_VERIFICATION.md)
- [Dependency license inventory](THIRD_PARTY_NOTICES.md)

Source repository: https://github.com/Dilvish5/mtr4android. No Google Play listing has been published yet.

## License

[MIT](LICENSE) applies to the original application code. Third-party components keep their own licenses and notices; they are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and included in the app's Open-source licenses screen. No GPL MTR/traceroute implementation is embedded or ported. The Gradle wrapper and development/test tools retain their upstream terms.
