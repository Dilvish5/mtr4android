# Google Play listing draft

Publisher account: **the developer's personal account**. Confirm the final public developer display name in Play Console.

## App name

MTR - Multi Trace Route

## Short description

Trace IPv4/IPv6 routes with ICMP, UDP or TCP and export clear text reports.

## Full description

Understand the route between your Android device and a host on the network.

MTR - Multi Trace Route combines repeated route measurements with readable statistics and on-device explanations. Enter a hostname or IP address, choose IPv4 or IPv6, and trace using ICMP, UDP or a TCP destination port.

Features:

- IPv4 and IPv6 route diagnostics.
- ICMP, UDP and TCP port modes, subject to device and network support.
- Per-hop response statistics and round-trip timing.
- Context for intermediate routers that may limit or deprioritize replies.
- Clear distinctions between unanswered probes, explicit refusals and local errors.
- Local interpretation that explains the evidence and its limits.
- Copy, share or save a plain-text report with complete IPv6 addresses.
- Save reports on your device and reopen them later.
- Light and dark themes.
- User-controlled live tests with a Stop action; measurements pause outside the app and resume on return.

Your reports are processed on your device. The app has no analytics SDK or account requirement and does not upload reports to the developer. Diagnostic probes and DNS queries use your network, and sharing/exporting happens only when you choose it.

Reading results correctly matters. A router that does not answer every diagnostic probe may still forward traffic normally. A trace can indicate a likely problem area, but it cannot prove which device or direction caused every missing reply. UDP services may ignore probes. TCP statistics describe connection attempts, which may include retransmissions; they are not raw single-packet loss measurements. Some devices or networks do not expose all intermediate TCP replies.

Root is not required. Protocol availability and visible hops depend on the Android device, kernel, network and destination.

The app is free and contains no ads.

Original application code is licensed under MIT. Third-party components retain their own licenses, available inside the app and the source distribution.

## Publication-only fields to complete

- Support email: **publisher must supply**.
- Privacy policy URL: **publisher must supply and verify**.
- Source repository URL: https://github.com/Dilvish5/mtr4android.
- Category suggestion: **Tools**.
- Contains ads: **No** (no ad SDK and no promotional links).
- Content rating and target audience: **complete the actual questionnaire**.
- Screenshots: **capture the app on a real device/emulator; label any staged lab measurements clearly**.

Do not add claims such as “all Android devices”, “accurate ISP fault detection”, “guaranteed packet-loss location”, or “no network communication”.
