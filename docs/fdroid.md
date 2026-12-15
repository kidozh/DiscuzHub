# Discuz Hub for F-Droid

The F-Droid edition uses the existing application ID `com.kidozh.discuzhub.fdroid`. The Android namespace stays `com.kidozh.discuzhub`. Local notification checks remain available. Google push registration, ML Kit translation, language detection and generative AI are excluded at build time.

Use JDK 17, Android SDK 37 and the included wrapper. Run from the repository root.

```sh
./gradlew -Pfdroid :app:assembleRelease
./gradlew -Pfdroid :app:dependencies --configuration releaseRuntimeClasspath > /tmp/discuzhub-fdroid-dependencies.txt
python3 scripts/verify_fdroid.py app/build/outputs/apk/release/app-release-unsigned.apk /tmp/discuzhub-fdroid-dependencies.txt
```

The CI job builds without `app/src/google` and `app/google-services.json` and checks the package name, runtime dependencies and DEX files. The unsigned APK is for F-Droid to sign. The regular APK and Play bundle use the original application ID and signing configuration.

## Updating fdroiddata

For [com.kidozh.discuzhub.fdroid.yml](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/com.kidozh.discuzhub.fdroid.yml), keep the upstream update check name and use the following fields in the new build entry with the corresponding commit and version. Replace the old source-editing commands and JDK 11 setup. Use the [Gradle property field](https://f-droid.org/en/docs/Build_Metadata_Reference/#buildsgradleprops) to select the edition.

```yaml
    subdir: app
    gradle:
      - yes
    gradleprops:
      - fdroid
    rm:
      - app/src/google
      - app/google-services.json
```
