# Licensing and reuse policy

Original application source, original vector artwork and original project documentation are licensed under **MIT**, copyright 2026 MTR - Multi Trace Route contributors. The project-root `LICENSE` is the authoritative text for that original work.

Third-party dependencies are **not relicensed to MIT**. The application links to or packages them under their own licenses and preserves their required license and attribution material. See `THIRD_PARTY_NOTICES.md`, the full texts under `LICENSES/`, and the bundled in-app `assets/licenses.txt`.

## Implementation provenance

The native probe engine, domain/statistics/interpretation code and Compose UI are original implementations for this project. No source implementation from the GPL-licensed MTR/traceroute utilities is copied into the application. Socket APIs, protocol standards and publicly documented kernel behavior inform the implementation; referring to those interfaces is different from importing their implementation source.

The Android SDK/NDK and Linux UAPI headers have their own upstream licensing, including applicable header exceptions. The project does not redistribute the complete SDK/NDK or kernel source. Do not vendor third-party header/source files without carrying their specific notices and checking their terms.

## Before adding or changing a dependency

1. Pin a real release version and record its official repository/POM.
2. Read its license and any NOTICE/copyright files, including bundled code and transitive runtime components.
3. Prefer permissive dependencies consistent with publishing original application code under MIT. Do not introduce GPL/AGPL or other unreviewed copyleft runtime code.
4. Preserve applicable Apache, BSD, MIT, LLVM-exception, Boost and other notices instead of deleting license resources to make a build pass.
5. Distinguish runtime dependencies from debug tooling, build tools and test-only libraries. For example, JUnit 4 is EPL-1.0 and test-only; its license does not become the application license.
6. Regenerate/review the resolved release dependency inventory and the in-app license text after changes.
7. Keep private signing keys and local configuration out of GitHub and source archives.

## Current scope of the review

The declared direct dependencies and the actual resolved release runtime graph were inspected. The graph contains 107 Maven coordinates, including metadata/variant coordinators, and 73 cached AAR/JAR artifacts. Their primary POM declarations are Apache-2.0; full upstream texts and source URLs were retained, including Kotlin's additional permissive bundled components and the native toolchain notices. See `DEPENDENCY_LICENSE_AUDIT.md`, `RELEASE_RUNTIME_DEPENDENCIES.txt` and the per-coordinate evidence in `RELEASE_DEPENDENCY_LICENSES.tsv` for the review's exact scope.

MIT applies to our original work only. Retaining the notices of permissive dependencies supports the proposed distribution approach, but this document is not a legal opinion or a guarantee about future, unreviewed code additions.

## Primary upstream references

- [AndroidX license](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/LICENSE.txt)
- [Kotlin 2.2.21 licensing inventory](https://github.com/JetBrains/kotlin/blob/v2.2.21/license/README.md)
- [Kotlin coroutines 1.10.2 license](https://github.com/Kotlin/kotlinx.coroutines/blob/1.10.2/LICENSE.txt)
- [LLVM libc++ license](https://github.com/llvm/llvm-project/blob/llvmorg-19.1.7/libcxx/LICENSE.TXT)
- [Gradle 8.13 license](https://github.com/gradle/gradle/blob/v8.13.0/LICENSE)
- [JUnit 4.13.2 license](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt)
- [Hamcrest 1.3 license](https://github.com/hamcrest/JavaHamcrest/blob/hamcrest-java-1.3/LICENSE.txt)

The exact downloaded license files and their SHA-256 values are listed in `LICENSES/SOURCES.tsv`. Some repository-level Kotlin inventory entries concern tooling or other targets not packaged in this Android app; including that inventory does not claim every upstream component is in the APK.

After editing the notices or reviewing updated dependency licenses, regenerate the offline license screen with `python3 docs/generate_license_bundle.py`. The script verifies the retained upstream file hashes before writing the asset and performs no network access.
