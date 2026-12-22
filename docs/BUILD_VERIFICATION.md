> Later change: the Kotlin and JNI namespace is now also `cy.ionescu.mtr`, and the MVPS link was removed. The records below predate that and were not repeated for it.

# Application ID update for 0.2.0

The release application ID is now `cy.ionescu.mtr` (version code 2). The Kotlin and JNI namespace remains `net.mvps.mtr`. The release bundle was repackaged from the original unsigned build by updating the compiled manifest and resource table. All other entries match the original byte for byte. Gradle sources specify the new application ID for subsequent builds.

Bundletool 1.18.2 validated the bundle and generated 78 split APKs with the new application ID. No device test or full rebuild was performed for this change. Sign the new AAB with your upload key before submission.

SHA-256 of MTR-0.2.0-cy.ionescu.mtr-unsigned.aab
`ab45f28227ff7fac3109a4c69a69e8b79ba042eba0e01bd9f13597c93d7be949`

# Original 0.2.0 verification before the application ID change

Build date 2026-12-22. The source distribution contains no Android signing key.
The preview uses a new debug package and a temporary development signature.
Use your own upload key for release builds. The original release application ID was net.mvps.mtr.

## Local checks

- 63 JVM tests passed for route tracking, diagnostic interpretation, export, input validation, latency statistics and DNS parsing.
- The host-native suite passed 69 checks, including stable source ports across two TTLs for both IPv4 and IPv6. Host policy prevented the two ICMP ping-socket tests.
- The native suite also passed with AddressSanitizer and UndefinedBehaviorSanitizer. Leak detection was disabled.

## Scope

Loopback tests cannot validate intermediate routers or cellular paths. Test TCP error queue support, IPv6, UDP source port handling across NAT and the effect of load balancing on real routes before production. No direct comparison with desktop MTR has been made. See TESTING.md.

The 0.1.0 folder contains historical results only.

## APK and dependency checks

- The Android Gradle build repeated all 63 JVM tests with zero failures, errors or skips.
- Android Build Tools 36.0.0 confirmed the preview signature (APK v2), ZIP alignment with 16 KB native pages, version 0.2.0-debug (2), target 36, minimum 29 and three native ABIs.
- SHA-256 checks for the 107 previously audited release dependency POMs and their 73 archived artifacts matched RELEASE_DEPENDENCY_LICENSES.tsv.
- Gradle 8.13 completed testDebugUnitTest, assembleDebug, bundleRelease and lintDebug. Release vital lint passed. Debug lint reported zero errors and three warnings (two screen-width checks for the optional Last column, one redundant v26 icon qualifier).
- The unsigned Android App Bundle contains six native libraries including the engine and AndroidX Graphics Path for all three ABIs. Every ELF LOAD segment has 0x4000 alignment. No real device with 16 KB pages was tested.
- Preview SHA-256 — 2ae07f9a98afc5128e0e5dc0571f4fb69a1f4a4fe9ab86f750fda774d278b120
- Unsigned bundle SHA-256 — 556bc97451457ae02ca86c2896ba1f06616979c1ac0cca6fab4fef9dc9e5c462

## Device tests

The 0.2.0 instrumentation APK compiled. The API 36 x86_64 emulator had no hardware acceleration. Its first boot stalled and the retry reached ADB but did not finish Android startup within the test window. No installation, runtime, ICMP echo or UI test on Android is claimed for this version.
