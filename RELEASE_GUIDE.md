# PaisaPulse Release & In-App Update Guide

PaisaPulse distributes signed release APKs via GitHub Releases (`PavanKumarKillana/PaisaPulse`).
The app checks `https://api.github.com/repos/PavanKumarKillana/PaisaPulse/releases/latest` and looks for:
1. `app-release.apk` (the signed release APK)
2. `update.json` (version metadata, minimum supported `versionCode`, file size, and SHA-256 checksum)

## Release Checklist

1. **Bump version** in `android/app/build.gradle.kts`:
   - Increment `versionCode` (e.g. `1` -> `2`).
   - Update `versionName` (e.g. `"1.0.1"` -> `"1.0.2"`).

2. **Build signed release APK**:
   ```powershell
   cd android
   .\gradlew.bat :app:assembleRelease --no-daemon
   ```
   Output: `android/app/build/outputs/apk/release/app-release.apk`

3. **Compute SHA-256 and file size**:
   ```powershell
   (Get-FileHash android\app\build\outputs\apk\release\app-release.apk -Algorithm SHA256).Hash.ToLower()
   (Get-Item android\app\build\outputs\apk\release\app-release.apk).Length
   ```

4. **Update `update.json`**:
   - Set `versionCode`, `versionName`, `minSupportedVersionCode`, `apkUrl` (matching the tag), `sha256`, `fileSizeBytes`, and `releaseNotes`.

5. **Publish GitHub Release**:
   - Create tag `v<versionName>` (e.g. `v1.0.2`).
   - Attach **both** `app-release.apk` and `update.json` as release assets.
   - Publish the release.
