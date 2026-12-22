# Publishing on a personal Google Play account

This project is prepared for publication by **an independent developer using a personal Google Play account**. `cy.ionescu.mtr` is the release application ID; debug installs use `cy.ionescu.mtr.preview02`.

This file describes release work still requiring the publisher's real account, contact details, signing material and device evidence. A compiled artifact alone is not proof of Google Play approval or physical-device compatibility.

## 1. Personal account and production access

Complete any identity, contact and device verification shown in your own Play Console. Do not use an organization/D-U-N-S workflow for this personal-account release.

For personal accounts **created after 13 November 2023**, Google currently requires a closed test with at least **12 testers opted in continuously for 14 days**, followed by an application for production access. This requirement is conditional on the account; do not assume it applies to an older personal account. Actual testing and useful feedback are still needed, and satisfying the minimum numbers does not automatically approve production.

Source, checked 24 November 2026: [Google Play personal-account testing](https://support.google.com/googleplay/android-developer/answer/14151465).

## 2. Complete the publisher information

Before production:

- Confirm the public developer display name and legal identity in the account.
- Supply a real support/developer contact email. No email has been invented in this source tree.
- Replace the clearly marked contact field in `docs/privacy-policy.html`, review the policy against the final build, and host it at a permanent public HTTPS URL.
- Keep the in-app policy in `app/src/main/assets/privacy-policy.txt` consistent with the public page.
- Add the actual privacy URL and support email in Play Console.
- Source repository: https://github.com/Dilvish5/mtr4android

The public privacy page must work without a login, geographic restriction or PDF download. Hosting a static policy through the eventual GitHub repository is an option, provided the resulting page is publicly accessible.

Sources: [App review declarations](https://support.google.com/googleplay/android-developer/answer/9859455), [User Data](https://support.google.com/googleplay/android-developer/answer/10144311).

## 3. Build and signing

The project targets API 36 and includes ARM64, ARMv7 and x86_64 native variants. The minimum supported Android API is 29. The NDK engine uses 16 KB ELF alignment; validate the final delivered APK/AAB, including every native library, on a 16 KB environment.

Run the project's unit, native and lint checks, then assemble the release bundle using the Gradle wrapper. Use the build instructions in the repository README for the pinned SDK, NDK and JDK versions.

Signing is controlled by these environment variables:

| Variable | Purpose |
| --- | --- |
| `MTR_KEYSTORE_PATH` | Absolute path to the publisher's private upload keystore |
| `MTR_KEYSTORE_PASSWORD` | Keystore password |
| `MTR_KEY_ALIAS` | Upload-key alias |
| `MTR_KEY_PASSWORD` | Key password |

Supply credentials through your local secure environment or CI secrets. Do not put them into Gradle files, source control, support reports or release archives. An unsigned release bundle produced without these variables is a build artifact for validation; it cannot be submitted as a signed production release.

Use **Play App Signing** and retain a secure backup of the upload key. A debug APK uses a development signing key and is not the production app. Ensure no `.jks`, `.keystore`, `local.properties`, passwords, generated caches or private test reports are included in the public source archive.

Sources: [Target API](https://developer.android.com/google/play/requirements/target-sdk), [App Bundles](https://developer.android.com/guide/app-bundle), [App signing](https://developer.android.com/studio/publish/app-signing), [64-bit](https://developer.android.com/google/play/requirements/64-bit), [16 KB page sizes](https://developer.android.com/guide/practices/page-sizes).

## 4. Foreground service declaration

Starting with 0.2.2, the diagnostic runs in the app process only while its activity is resumed. There is no Android service, foreground-service type, foreground-service permission, notification request or CPU wake lock. Since 0.2.3 a visible trace holds a low-latency WifiLock, which needs the normal `WAKE_LOCK` permission. A paused trace restarts its pending rounds when the user returns, without counting cancelled rounds as timeouts. The optional keep-screen-on window flag needs no permission.

Confirm this in the final merged manifest and uploaded app bundle. When all active versions/tracks contain no foreground-service permissions, answer the applicable Play Console declaration accordingly. Older active releases (including 0.2.1) may still trigger a declaration.

## 5. Data safety and ads

Complete the Data safety form for the actual release, using `PRIVACY_AND_DATA_SAFETY.md` and a traffic/dependency audit. Lack of a developer backend is not, by itself, a substitute for reviewing every data flow. Diagnostic packets and DNS necessarily leave the phone, while reports are processed locally and exports are user initiated. Do not claim that ICMP, arbitrary UDP or a TCP connection attempt is encrypted by TLS.

The app has no ad network, ad SDK or promotional links, so the **Contains ads** answer is “No”. Recheck this if a promotion is ever added.

Sources: [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469), [Ads declaration examples](https://support.google.com/googleplay/android-developer/answer/9859455).

## 6. Store listing and review

Use `STORE_LISTING.md` as a draft. Complete the content-rating questionnaire and target-audience declaration according to the intended users and actual app. Provide screenshots taken from the built app, not fabricated measurement results. Describe TCP device/kernel dependence and connection-attempt statistics. The app requires no sign-in, so reviewers do not need credentials.

Test the following before production:

- Physical Samsung, Pixel and an older device: ICMP/UDP/TCP × IPv4/IPv6.
- TCP retransmission behavior, terminal replies and ICMP error queue support.
- IPv6-only/NAT64, network changes and an existing user VPN.
- Home/app switching, screen-off, rotation, pause/resume, Stop, and keep-screen-on enabled/disabled.
- Shared text and saved `.txt` reports in multiple viewers.
- Large fonts, narrow devices, landscape, light/dark modes and TalkBack.
- 16 KB compatibility and the final signed release variant, not only a debug APK.

See `TESTING.md` for the evidence matrix. Resolve failed tests or accurately restrict the supported device/features before release.

## 7. Future target SDK 37

With target API 37+, Android 17 local-network protections require the appropriate `ACCESS_LOCAL_NETWORK` flow for broad LAN access. The current target-36 app must not add that permission prematurely; the platform documentation explicitly distinguishes these cases. On migration, handle denial/revocation as a local permission issue rather than network loss, and update the policy/release declarations.

Source: [Android local-network permission](https://developer.android.com/privacy-and-security/local-network-permission).
