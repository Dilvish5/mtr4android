# MTR 0.2.3 — Wi-Fi latency

- Version code: 6; version name: 0.2.3.
- A running, visible trace now holds a `WIFI_MODE_FULL_LOW_LATENCY` WifiLock. It is released on pause, Stop, completion and errors. This adds the normal `WAKE_LOCK` permission.
- Reason: with Wi-Fi power save active, an access point can hold replies until the phone wakes, which raises measured times on every hop, including the gateway.
- RTT calculation, statistics and probe scheduling are unchanged.

Whether this lowers measured times depends on the phone and access point. It has not been verified on a physical device. Compare the gateway's best and P50 values with 0.2.2 on the same network. Routers may also answer diagnostic probes more slowly than they forward traffic, so a later hop can legitimately show a lower time than an earlier one.
