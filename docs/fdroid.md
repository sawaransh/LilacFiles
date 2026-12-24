# Packaging Lilac Files for F-Droid

[Packaging request #5047](https://gitlab.com/fdroid/rfp/-/work_items/5047) · [Listing and screenshots](../fastlane/metadata/android/en-US) · [Version](../version.properties)

The application ID is `in.sawaransh.lilacfiles`. Use JDK 17, Android SDK 37 and the Gradle version in [gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties). Build from the repository root.

```sh
./gradlew -Pfdroid :app:assembleRelease
```

The unsigned APK is `app/build/outputs/apk/release/app-release-unsigned.apk`. The F-Droid build replaces the GitHub updater with a link handler for user-initiated feedback and project links. F-Droid handles updates. The file manager still lets users open local APK files in Android’s package installer. Internet access supports optional online features such as lyrics lookup.

## Packaging recipe

Use a revision containing these changes. The original v2.4.4 tag predates the packaging work. The following build fields are relative to the repository root. Set the build commit to the reviewed revision and read the version from the root version.properties file.

```yaml
    subdir: app
    gradle:
      - yes
    gradleprops:
      - fdroid=true
```

Version names and integer codes come from `VERSION_NAME` and `VERSION_CODE`. To track releases using the version file, the metadata can use

```yaml
UpdateCheckMode: Tags ^v[0-9]+\.[0-9]+\.[0-9]+$
UpdateCheckData: version.properties|VERSION_CODE=(\d+)|.|VERSION_NAME=([0-9.]+)
```

## Checking the OpenCensus report

Gradle verification metadata includes build and test tools. The Google testing platform core and launcher POMs for 0.0.9-alpha04 reference OpenCensus API 0.31.0 and proto 0.2.0. The release runtime classpath for 2.4.4 contains Kotlin stdlib and JetBrains annotations. To review the runtime graph and check all compiled DEX files, run these commands immediately after the F-Droid build.

```sh
./gradlew -Pfdroid :app:dependencies --configuration releaseRuntimeClasspath
python3 - <<'PY'
from zipfile import ZipFile
with ZipFile("app/build/outputs/apk/release/app-release-unsigned.apk") as apk:
    dex = b"".join(apk.read(name) for name in apk.namelist() if name.endswith(".dex"))
    assert b"Manage updates through F-Droid" in dex
    assert b"api.github.com" not in dex
    assert b"opencensus" not in dex.lower()
PY
```

For regular GitHub builds omit `-Pfdroid`. Run the Android unit tests without the flag to include the GitHub updater tests.
