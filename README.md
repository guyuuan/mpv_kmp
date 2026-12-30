# mpv_kmp

Kotlin Multiplatform bindings for [mpv](https://mpv.io/) (libmpv), targeting **Android, iOS, and Desktop (JVM)**.

## Modules

| Module | Description |
| --- | --- |
| `mpv/core` | Reusable multiplatform libmpv interop layer; the Android target packages a Kotlin/Native JNI bridge for `arm64-v8a` and `x86_64` directly in the AAR. |
| `mpv/compose` | Compose player state and platform video rendering controls. |
| `mpv/service` | Application-level playback ownership, platform media sessions, and interruption handling. |
| `mpv/pip` | Picture-in-picture integration. |
| `mpv/loader-coil` | Playback artwork URI resolution with Coil on all platforms. |
| `mpv-gradle-plugin` | Gradle plugin that wires native mpv/FFmpeg libraries into Desktop and iOS consumers. |

Sample apps live in `example/` (shared Compose UI, Android, Desktop) and `iosApp/` (iOS).

## Getting started

- **Android**: `./gradlew :example:androidApp:assembleDebug`
- **Desktop (JVM)**: `./gradlew :example:desktopApp:run`
- **iOS**: open `iosApp` in Xcode and run from there

(On Windows use `.\gradlew.bat …`.)

## Using the library

The current release is **0.1.1**. Release notes are in [CHANGELOG.md](./CHANGELOG.md).

Resolve the Gradle plugin from Maven Central in `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}
```

Also include `mavenCentral()` and `google()` in your dependency repositories.

```kotlin
plugins {
    id("com.guyuuan.kmp.mpv") version "0.1.1"
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("com.guyuuan.kmp.mpv:core:0.1.1")
        }
    }
}
```

Use the same version for the Gradle plugin and the `mpv` modules. The published 0.1.1 plugin resolves native ZIPs from `core`. For the source branch, see [Native dependencies](#native-dependencies).

**Desktop**: the plugin extracts the host's mpv native libraries, passes the directory to `run`, and bundles them into Compose Desktop app resources. Runtime search order: `-Dmpv.kmp.native.dir` → Compose resources (`mpv-kmp/<platform>`) → legacy `mpv` JARs → system mpv. Override with `mpvKmp.desktopNativeDirectoryOverride`.

**iOS**: The iOS ZIP contains both device and simulator libraries. The plugin extracts it, links the framework against `libmpv.dylib`, and embeds/signs the mpv & FFmpeg dylibs. Add to the Kotlin framework Run Script phase:

```sh
./gradlew :shared:mpvKmpEmbedAndSignAppleFrameworkForXcode
```

## Maven Central

Published under group `com.guyuuan.kmp.mpv`:

| Module | Artifact |
| --- | --- |
| Core player bindings | `com.guyuuan.kmp.mpv:core` |
| Compose integration | `com.guyuuan.kmp.mpv:compose` |
| Playback service | `com.guyuuan.kmp.mpv:service` |
| Picture-in-picture | `com.guyuuan.kmp.mpv:pip` |
| Coil artwork loader | `com.guyuuan.kmp.mpv:loader-coil` |
| Gradle plugin | `com.guyuuan.kmp.mpv:mpv-gradle-plugin` |

Kotlin APIs use the `com.guyuuan.kmp.mpv` package; platform artifacts (`core-android`, `core-jvm`, `core-iosarm64`, …) are resolved automatically from the root module metadata.

## Native dependencies

This branch uses [mpv_kmp_native](https://github.com/guyuuan/mpv_kmp_native)
for native builds, patches and release archives. A second checkout is optional.
The SDK plugin [pins the native version and SHA-256 values](mpv-gradle-plugin/src/main/resources/mpv-native.properties).
To upgrade, replace that file with the reviewed manifest from a new native release.
No SDK version change is required to build locally.

- Desktop downloads the host archive. Native v1.0.0 covers macOS ARM64 and x86-64,
  Windows x86-64 and Linux ARM64. Linux x86-64 requires a local override.
- iOS downloads one archive for ARM64 devices and simulators.
- Building the Android AAR downloads both ABIs. Android consumers still receive the
  libraries in the AAR and need no additional plugin or repository.
- Downloads are verified before extraction and cached in
  `GRADLE_USER_HOME/caches/mpv-kmp`. Use `--offline` after warming the cache.
  Set `mpvKmp.nativeBaseUrl` in gradle.properties to a mirror of the releases/download
  directory. Preserve the `v<version>/<asset>.zip` layout and exact bytes.
- To use a local native checkout, point `desktopNativeDirectoryOverride` at
  `mpv_kmp_native/dist/desktop` and `iosNativeDirectoryOverride` at
  `mpv_kmp_native/dist/ios`. Explicit overrides bypass downloads.

## Releasing

The `Publish Maven packages` workflow publishes branch pushes as `dev-SNAPSHOT`.
Pushing a version tag such as `v0.1.1` publishes and releases both the Gradle plugin
and libraries to Maven Central as `0.1.1`. The tag must point to the verified release
commit; creating it locally does not publish packages.

The workflow requires Maven Central credentials and an in-memory signing key in
repository secrets. Before pushing the release tag, verify the release build and
platform samples. After the workflow succeeds, confirm that the plugin, all five
library modules and the Android AAR are available on Maven Central. Verify native archives on GitHub Releases.

## Logging

Diagnostics go through [Kermit](https://kermit.touchlab.co/). The default platform logger works without setup; add Kermit as a direct dependency to configure custom log writers before creating a player.

## Notes

- Release native builds use size optimization, LTO, and symbol stripping; FFmpeg omits debug data, CLI programs, docs, `libavdevice`, and device I/O support.
- The Android AAR ships `arm64-v8a` and `x86_64`; use `splits.abi` (as the example does) so each APK carries only one ABI set.
- iOS native libraries include `iphoneos/arm64` and `iphonesimulator/arm64`; in the native repository rebuild the simulator bundle with `./buildscripts/buildall.sh --platform ios --arch arm64-simulator mpv`.

## License

[Apache License 2.0](./LICENSE)

### Verifying published native artifacts

After publishing a plugin version containing the useLocalNativeLibraries option,
run ./gradlew -PusePublishedMpv=true --refresh-dependencies :example:desktopApp:run.
This switches the example libraries and Gradle plugin to published dependencies
and disables automatic discovery of repository native libraries. The configured
version in the version catalog must refer to that publication.

Consumers can set mpvKmp { useLocalNativeLibraries.set(false) } to disable
automatic local native discovery for Desktop and iOS. It defaults to true;
explicit native directory overrides still take precedence. Desktop native ZIPs
contain root-level libraries and META-INF/ legal resources, which are retained
in application resources. Archives without the platform's main mpv library fail.
