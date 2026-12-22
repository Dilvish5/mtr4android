# Resolved dependency license review

Reviewed: **24 November 2026**. Scope: the project's actual **releaseRuntimeClasspath**, obtained from a successful Gradle dependency-resolution task. This review describes the current source/build configuration; it is not a legal opinion or approval of future dependencies.

## Evidence retained

- `RELEASE_RUNTIME_DEPENDENCIES.txt`: resolved Gradle dependency graph, with selected versions and constraints distinguished.
- `RELEASE_DEPENDENCY_LICENSES.tsv`: every resolved Maven coordinate, primary POM URL/hash, declared license, inherited license-source POM where applicable, cached artifact hash, and embedded license-resource paths/hashes.
- `GRAPHICS_PATH_SOURCE_LICENSES.tsv`: license-header evidence and source hashes for the native Graphics Path files at the release revision linked by AndroidX's official release notes.
- `../LICENSES/SOURCES.tsv`: official upstream sources and hashes for the full retained license texts.
- `../THIRD_PARTY_NOTICES.md`: human-readable attributions for runtime, native, tooling and test components.

The graph contains **107 Maven coordinates**. Of these, **73** have cached AAR/JAR artifacts; the rest are BOMs or platform-variant metadata/coordinators. These counts are not claims about the number of classes or libraries retained after R8 shrinking.

## Findings

All 107 Maven components declare **Apache License 2.0** in their primary POM or inherited parent POM. In particular, `com.google.guava:listenablefuture:1.0` inherits its license from `com.google.guava:guava-parent:26.0-android`; the audit follows and records that parent rather than guessing when the child POM has no license field.

The runtime graph includes AndroidX/Compose and these non-AndroidX families: Kotlin standard library 2.2.21, coroutines 1.10.2, serialization core 1.7.3, JetBrains annotations 23.0.0, Guava ListenableFuture 1.0 and JSpecify 1.0.0. Their exact coordinates are in the TSV. JUnit and Hamcrest are absent from the release runtime graph; they remain test-only dependencies with their own retained EPL-1.0 and BSD-3-Clause terms.

Inspection of the selected archives found **48 embedded license resources**, all byte-identical to the retained AndroidX Apache license (`LICENSES/AndroidX-LICENSE.txt`, SHA-256 `809fa1ed21450f59827d1e9aec720bbc4b687434fa22283c6cb5dd82a47ab9c0`). No additional standalone NOTICE resource was found in those archives. The APK build preserves license resources instead of broadly excluding `META-INF` licensing files, and the About screen separately includes the full reviewed notices.

A POM license field does not by itself cover every bundled code fragment. Kotlin's upstream inventory additionally identifies permissive GWT/Guava, ThreeTen and Boost-derived portions; their attributions and complete applicable notices are retained. The application also links native code built with Android NDK r28c, so the exact installed LLVM toolchain notice is retained alongside the complete libc++ license with LLVM exception and legacy notices.

The only resolved AAR carrying its own native binaries is **AndroidX Graphics Path 1.0.1**, containing `libandroidx.graphics.path.so`. All ten inspected native source/header files, including the Filament-derived math headers, carry Apache-2.0 headers. They were checked at revision `8a05a22af450d589ef911d772a001a49dcb05b71`, the release revision linked by the official 1.0.1 notes, and their hashes/copyright lines are retained. These are AndroidX's packaged native implementation, separate from this project's original MIT probe engine. Source/header inspection supplements the artifact/POM evidence; the Maven artifacts themselves are pinned and hashed in the TSV.

Primary source references for that native review:

- [AndroidX Graphics Path 1.0.1 native sources](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path/src/main/cpp/)
- [Graphics Path 1.0.1 math headers](https://android.googlesource.com/platform/frameworks/support/+/8a05a22af450d589ef911d772a001a49dcb05b71/graphics/graphics-path/src/main/cpp/math/)
- [Graphics Path release notes](https://developer.android.com/jetpack/androidx/releases/graphics#graphics-path-1.0.1)

No GPL MTR/traceroute implementation was incorporated. Original project code remains MIT; upstream code retains its own terms. The current dependency set supports that distribution plan with the retained notices.

## Reproduce after dependency changes

Resolve the release graph using the same pinned Gradle wrapper:

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath --console=plain > release-runtime.txt
```

Then point the offline inventory script at the resulting report and your actual Gradle artifact cache:

```sh
python3 docs/audit_runtime_licenses.py \
  --report release-runtime.txt \
  --cache /absolute/path/to/gradle-home/caches/modules-2/files-2.1 \
  --output docs/RELEASE_DEPENDENCY_LICENSES.tsv
```

The script fails on unresolved dependencies, missing/conflicting POMs or unresolved parent licenses. It records evidence without deciding legal compatibility automatically. Review new license/NOTICE files and bundled/native portions, update the retained texts and attribution document, then run:

```sh
python3 docs/generate_license_bundle.py
```

Recheck the actual final APK/AAB after dependency, shrinker or packaging changes. Build plugins, SDK tools and debug/instrumentation-test graphs are distinct from this production runtime inventory; their declared versions and notices are identified separately.
