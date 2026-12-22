# Build verification

## Compilation and automated checks — 2026-11-24

JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2, Kotlin 2.2.21,
Android SDK/Build Tools 36 and NDK r28c were used with the versions pinned in
the project. The complete build succeeded for unit tests, the debug APK,
instrumentation APK, Android lint and the release AAB with R8/resource shrinking.

- **58 JVM tests passed**, with zero failures or errors: statistics, conservative
  loss interpretation, input validation, readable text export, hostile DNS
  response parsing and PTR query encoding. See `JVM_TEST_RESULTS.txt`.
- **Android Lint: zero errors, five warnings.** Four warnings note newer tool or
  dependency versions; one suggests removing the adaptive-icon resource version
  qualifier. Pinned versions and the working adaptive-icon resource layout were
  retained. Release vital lint also passed.
- The C++ host suite passed **57 checks**. Two ICMP loopback cases were explicitly
  skipped because this build host disallowed ping sockets. A separate ASan/UBSan
  run covered the suite and 10,000 malformed ancillary-data buffers; leak
  detection was unavailable in this host sandbox.
- **10 native Android instrumentation tests passed** on the API 36 AOSP ATD
  x86_64 emulator, kernel `6.6.66-android15-8-gb66429556fb8-ab13070261`.
  Real sockets ran in the app UID without root: IPv4/IPv6 ICMP echo, TCP accepted
  and refused ports, and UDP closed and silent ports. Address attribution and
  UDP ICMP type/code were asserted. See `ANDROID_TEST_RESULTS.txt`.

The Android transport tests use loopback. They establish JNI/socket behavior
on that Android kernel, including ICMP cases unavailable on the host; they do
not establish intermediate-router discovery, OEM compatibility, carrier
behavior or Internet packet-loss accuracy.

### Rendered application and session flow

An additional Android instrumentation test passed on the same API 36 emulator.
It launched the real Compose activity, captured a rendered home screen, started
the actual foreground service on the selected Android network, and completed
30 TCP attempts to a local listening socket. The result had one confirmed hop,
30 replies and zero timeouts. The test then saved the actual report, refreshed
and read the private history, checked the target/protocol in the text, deleted
the entry and verified its removal. See `UI_FLOW_TEST_RESULTS.txt`.

The actual screenshots in `images/home.png` and `images/trace.png` were inspected
for legibility and layout. The trace image is a **loopback test**, not an Internet
path or a performance benchmark. Android's documented `HardwareRenderer`
drawing API was enabled only in the instrumented test process because ATD
images normally disable rendering; the production app has no such override.

This integration pass found and prompted a fix to the foreground-service
early-exit path: even invalid configuration is acknowledged with
`startForeground()` before the service removes its notification and stops.
The final artifacts include the correction and passed the valid session flow.

Total automated Android coverage on this emulator: **10 native transport tests
plus one rendered activity/session/history test**. Screen-off behavior on
physical phones, notification-permission UI, export document providers,
different OEM kernels and real intermediate routers still require the device
matrix in `TESTING.md`.

## Native libraries, packaging and signing — 2026-11-24

The generated debug APK and release Android App Bundle were inspected directly.
Both artifacts contain the following six native libraries:

| ABI | Libraries checked | ELF result |
| --- | --- | --- |
| `arm64-v8a` | `libmtrengine.so`, `libandroidx.graphics.path.so` | All `PT_LOAD` segments aligned to 16 KB |
| `armeabi-v7a` | `libmtrengine.so`, `libandroidx.graphics.path.so` | All `PT_LOAD` segments aligned to 16 KB |
| `x86_64` | `libmtrengine.so`, `libandroidx.graphics.path.so` | All `PT_LOAD` segments aligned to 16 KB |

For every library in both artifacts, all `PT_LOAD` segments have
`p_align = 0x4000`, and file offsets and virtual addresses are congruent modulo
16384. This includes the native AndroidX dependency, not only the application's
own engine.

### Debug APK

- Artifact: `app/build/outputs/apk/debug/app-debug.apk`.
- Size: **32,847,084 bytes**.
- SHA-256: `240311b09677c3c0e2b54be263e44154b836acac6671254abc462ca4c838b2aa`.
- All six native ZIP entries are uncompressed and their data starts at offsets
  divisible by 16384.
- Android SDK Build Tools 36.0.0 `zipalign -c -P 16 -v 4` completed successfully
  with **`Verification successful`**.
- `apksigner verify --verbose --print-certs` verified the APK using APK Signature
  Scheme v2. The certificate subject is **`C=US, O=Android, CN=Android Debug`**.
  This is a development/test artifact, not a production-signed release.

### Release Android App Bundle

- Artifact: `app/build/outputs/bundle/release/app-release.aab`.
- Size: **5,205,725 bytes**.
- SHA-256: `1a2f1a7f5027d9b5bf2ba31c8ab7dd2b4fe2ff32b27396900094711324430a6f`.
- Bundletool **1.18.1** `validate --bundle=...` completed with exit status **0**.
- Bundletool `dump config --bundle=...` confirmed:

  ```json
  {
    "uncompressNativeLibraries": {
      "enabled": true,
      "alignment": "PAGE_ALIGNMENT_16K"
    }
  }
  ```

- No JAR signature entries (`META-INF/*.SF`, `*.RSA`, `*.DSA`, `*.EC`) are present.
  JDK `jarsigner -verify` reports **`jar is unsigned`**. The bundle must be signed
  with the publisher's upload key before submission to Google Play.

### Scope of these checks

These are factual ELF, ZIP, bundle-configuration and signing checks. The AAB
requests 16 KB alignment for generated APKs; no claim is made here that a
Play-generated delivery APK has been tested. These checks also do not replace
runtime testing on an Android device configured for 16 KB memory pages, or the
real-router validation required for MTR's intermediate-hop measurements.
