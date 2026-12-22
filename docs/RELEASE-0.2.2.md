# MTR 0.2.2 — visible activity only

- Application ID: cy.ionescu.mtr
- Version code: 5; version name: 0.2.2; target API 36; min API 29.
- MIT application code; existing third-party license notices retained.

## Changed behavior

No Android foreground service, notification permission or explicit wake lock. Tests run while MainActivity is resumed. Leaving the activity cancels the current visibility epoch, including incomplete sweeps and DNS callbacks. Completed rounds and statistics remain in process memory; once the activity resumes, probing starts again from the next uncommitted round. Time outside the active app is excluded from active elapsed time. Stop ends the session. A change to the selected network ends the session, including while paused. If Android kills the process, an unsaved session cannot resume. User-saved reports are unchanged.

The optional Keep screen on switch in Advanced options defaults to on. It applies the normal activity window flag only during an active test. Disabling it permits automatic screen sleep and therefore a pause. A new UDP socket may use a different source port when a fixed-flow UDP trace resumes; the report records visibility pauses. The usual route-change and multipath detection remains active.

The native engine includes the timestamp correction in 0.2.1, and the parallel scheduler rotates the first TTL of measurement rounds. No artificial latency or loss adjustments are applied.

## Build and verification

Install JDK 17, Android SDK Platform 36, Build Tools 36.0.0, NDK 28.2.13676358, and CMake 3.22.1. From the project root on Linux or macOS:

```sh
./build-release.sh
```

The script compiles/tests/lints the release and checks the merged release manifest for foreground-service declarations. It writes MTR-0.2.2-cy.ionescu.mtr-unsigned.aab in the project root. Sign with your existing Google Play upload key. The included GitHub Actions workflow runs the build and uploads its unsigned bundle as an artifact when the source is pushed to a repository; no external publication has been performed.

## Checks completed in the development workspace

- 67 JVM tests, including four new tests for visibility gating, immediate cancellation, drain-before-resume, no restart after cancellation and active-time accounting. Compiled domain and engine sources against Android API 36 stubs with the locally available Kotlin 2.0.21 compiler and coroutines 1.6.4; ran JUnit 4.13.2 on the host. This is supplementary verification, not the pinned Android Gradle build.
- 69 native loopback checks passed. Direct ICMPv4/v6 host ping sockets were denied by the host; these cases were skipped.
- Synthetic receive-thread delay: approximately 30 ms of deliberately added scheduling delay; measured UDP echo RTT 0.184 ms and UDP ICMP-error RTT 0.024 ms.
- The source manifest declares only INTERNET and ACCESS_NETWORK_STATE, with no service element. Final merged-manifest verification is pending.
- Added a physical/emulator instrumentation test exercising a TCP session, moving the Activity to CREATED, waiting while paused (frozen counters/time), resuming to completion and checking zero artificial loss. The instrumentation test was not run.

## Build blocker

Google Maven and Maven Central timed out from this workspace, and the offline Gradle build could not resolve Android Gradle Plugin 8.13.2. No 0.2.2 AAB was produced, and no UI or real-device test is claimed. A clean Gradle build, merged manifest check, and installation on a real device are required before uploading. Do not patch foreground-service permissions out of the earlier binary; that binary actually starts a foreground service.
