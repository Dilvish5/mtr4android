# Privacy design and Data safety preparation

Publisher: an independent developer using a **personal Google Play account**. The final public developer identity is supplied by the publisher.

This is an implementation-oriented inventory for the release review. It is not a completed Play Console declaration. Recheck the exact release artifact after dependency or feature changes.

## Data flows

| Flow | Purpose | Destination / retention |
| --- | --- | --- |
| Hostname or IP entered in the form | Select the user's diagnostic target | Processed locally; included in a report only when the user saves or exports it |
| Forward DNS | Resolve a user-entered hostname | Device/network DNS resolution; provider may see the query |
| Optional reverse DNS | Show names for responding hops | Device/network DNS resolution; provider may see the lookup |
| ICMP/UDP/TCP probes and replies | Measure the selected route | Target and intermediate network equipment; source addresses and protocol metadata are visible as part of ordinary network operation |
| Hop addresses, timings, response status | Display statistics and local interpretation | In memory for the current session; saved reports stay in private application storage |
| Copy report | User-requested clipboard action | Android clipboard and any application the user chooses to paste into |
| Share report | User-requested transfer to another app | Chosen share destination; that app's handling applies |
| Save `.txt` | User chooses a storage location | Chosen document provider; a cloud-backed location may synchronize it |

## Included privacy controls

- No developer-operated measurement backend, account system or report upload endpoint.
- No advertising-network SDK, analytics SDK, crash-upload SDK or advertising identifier.
- Interpretation is a local rules engine.
- History has an explicit delete action.
- Application history is excluded from Android backup/device-transfer rules; exports created in other locations follow the user's chosen provider.
- Report generation is explicit and does not automatically email or send anything to the publisher.
- Release logging should be reviewed to ensure it does not expose user targets or measurement contents.

## Retention and deletion

An active trace is held by the running process. Saved reports remain until deleted within the app or removed by clearing the app's data/uninstalling. Sharing may create temporary cache files. Exported files and copies delivered to other apps are controlled through those apps or storage locations; deleting an in-app history entry does not delete independently exported copies.

## Publication checks

1. Supply the real support email and public policy URL; do not publish the placeholder contact field in the HTML template.
2. Confirm the policy text matches the final saved-history/cache behavior.
3. Inspect the merged manifest for unexpected permissions or exported components.
4. Audit the resolved **release runtime** graph, including transitive SDKs.
5. Observe traffic from an idle launch, a numeric-IP test, a hostname test, reverse DNS and exports. Distinguish Android/Play platform traffic from traffic initiated by the app.
6. Answer the current Data safety form from this evidence. “No data collected/shared” must be assessed under Google's definitions and applicable exceptions, not inferred merely from absence of a backend.

Google Play requires a privacy policy and Data safety form even for apps that do not collect user data. A user-initiated sharing exception must not be generalized automatically to every other flow.

Official references, reviewed 24 November 2026:

- [Data safety definitions and declaration](https://support.google.com/googleplay/android-developer/answer/10787469)
- [User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311)
- [Privacy policy and advertising declarations](https://support.google.com/googleplay/android-developer/answer/9859455)
