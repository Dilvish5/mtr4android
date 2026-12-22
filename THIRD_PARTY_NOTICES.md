# Third-party notices

MTR - Multi Trace Route's original source and artwork are MIT-licensed. Dependencies retain the following upstream licenses; they are not represented as MIT-only code.

## Application/runtime components

| Component | Declared version | Upstream license / attribution |
| --- | --- | --- |
| AndroidX Core KTX | 1.17.0 | Apache-2.0; The Android Open Source Project and contributors |
| AndroidX Activity Compose | 1.12.1 | Apache-2.0; The Android Open Source Project and contributors |
| AndroidX Lifecycle runtime KTX/Compose | 2.9.4 | Apache-2.0; The Android Open Source Project and contributors |
| AndroidX Compose UI, Foundation and preview annotations / Material3 | 1.10.0 / 1.4.0, selected by BOM 2025.12.01 | Apache-2.0; The Android Open Source Project and contributors. |
| Other transitive AndroidX components, including native Graphics Path | Exact versions in `docs/RELEASE_DEPENDENCY_LICENSES.tsv`; Graphics Path 1.0.1 | Apache-2.0; The Android Open Source Project and contributors. Graphics Path also incorporates Apache-licensed Filament math code, Copyright 2013 and 2017 The Android Open Source Project. |
| Kotlin standard library | 2.2.21 | Apache-2.0; Copyright 2010–2024 JetBrains s.r.o. and Kotlin Programming Language contributors; additional permissive bundled notices are preserved below. |
| Kotlin coroutines Android/core | 1.10.2 | Apache-2.0; Copyright 2000–2020 JetBrains s.r.o. and Kotlin Programming Language contributors. |
| Kotlin serialization core | 1.7.3, transitive | Apache-2.0; JetBrains s.r.o. and Kotlin contributors. |
| JetBrains annotations | 23.0.0, transitive | Apache-2.0; JetBrains s.r.o. |
| Guava ListenableFuture | 1.0, transitive | Apache-2.0, inherited from Guava parent 26.0-android; The Guava Authors / Google. |
| JSpecify annotations | 1.0.0, transitive | Apache-2.0; JSpecify contributors. |
| LLVM libc++ and compiler runtime portions used by the NDK | NDK 28.2.13676358 | Apache-2.0 WITH LLVM-exception, with the additional legacy notices in the complete upstream libc++ license. |

The resolved release graph was checked on 24 November 2026: 107 Maven coordinates, including BOMs and platform-variant coordinators, with 73 cached AAR/JAR artifacts. All resolved Maven components declare Apache-2.0 in their own or inherited primary POM; additional bundled Kotlin and native-toolchain notices still apply. `docs/DEPENDENCY_LICENSE_AUDIT.md` explains the evidence and scope. No analytics, advertising-network or remote crash-reporting SDK is deliberately included.

### Kotlin bundled permissive components

The upstream Kotlin licensing inventory identifies components used in standard-library code, including:

- GWT-derived collection code: Copyright (C) 2007–08 Google Inc.; Apache-2.0.
- Guava-derived unsigned arithmetic code: Copyright (C) 2011 The Guava Authors; Apache-2.0.
- ThreeTen-derived time code: Copyright (c) 2007–present, Stephen Colebourne & Michael Nascimento Santos; BSD-3-Clause.
- Boost-derived JVM mathematical functions: Copyright Eric Ford & Hubert Holin 2001; Boost Software License 1.0.

The relevant complete notices, Kotlin's copyright header and the upstream inventory are included in `LICENSES/`. These attributions are preserved even if shrinking removes individual unused portions.

## Build, debug and test components

| Component | Version | Scope / license |
| --- | --- | --- |
| Gradle and Gradle wrapper | 8.13 | Build tooling; Apache-2.0; Copyright 2015 the original author or authors, with wrapper notices retained in generated scripts. |
| Android Gradle Plugin | 8.13.2 | Build tooling; Apache-2.0; Android Open Source Project |
| Kotlin Gradle and Compose compiler plugins | 2.2.21 | Build tooling; Apache-2.0; JetBrains/Kotlin contributors and applicable upstream notices |
| Compose UI tooling | BOM-aligned | Debug-only; Apache-2.0 |
| JUnit | 4.13.2 | Unit-test-only; Eclipse Public License 1.0; JUnit contributors |
| Hamcrest Core | 1.3, via JUnit | Unit-test-only; BSD-3-Clause; Copyright (c) 2000–2006 hamcrest.org |
| AndroidX Test runner / JUnit extension | 1.7.0 / 1.3.0 | Instrumentation-test-only; Apache-2.0; Android Open Source Project |

JUnit and Hamcrest are not intended to be packaged in the production application. Their licenses are retained for the source/development distribution.

## Full texts and provenance

Full upstream texts are in `LICENSES/`; `LICENSES/SOURCES.tsv` records official source URLs and SHA-256 hashes. The application exposes its bundled notice/license text through **About → Open-source licenses**.

The notice from the **actual installed NDK r28c LLVM toolchain** is also preserved in full (`Android-NDK-r28c-LLVM-NOTICE.txt`). That toolchain reports Clang 19.0.1 based on Android revision r530567e. Its full notice covers more build-time components than the runtime portions ultimately linked into the APK; preserving it does not imply that the compiler itself is distributed in the app.

No implementation code from the GPL-licensed MTR utility is included. A future dependency update or imported code fragment requires a new license review, even when the application remains free of charge.
