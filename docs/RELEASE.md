# CamNX1 Pro release checklist

**Candidate 0.2.0-beta.1 · version code 2 · internal preparation only**

## Local checks

On Windows with JDK 17, Android SDK 36 and Build Tools 35.0.0, run the following without signing variables. Resolve dependencies online before using the offline signing script.

```powershell
.\gradlew.bat testDebugUnitTest testReleaseUnitTest lintDebug lintRelease assembleDebug assembleRelease bundleRelease
$dir = "app/src/main/java/dev/nmaeda/nx1camera"
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -d build/host "$dir/FilmRecipe.java" "$dir/Nv21Processor.java" tools/ProcessingCheck.java
& "$env:JAVA_HOME/bin/java.exe" -Xmx192m -XX:ActiveProcessorCount=6 -cp build/host dev.nmaeda.nx1camera.ProcessingCheck
```

Expect 100 matching pairs across five presets. This compares full-resolution NV21 before JPEG compression. It does not test the camera, Android memory limits, storage provider or image quality.

## Device acceptance on the NX1

Use a separate test package with no personal data. Keep existing installations and export wanted originals and recipes first. Use a neutral target and consenting subjects. Record firmware, app version, conditions, elapsed save times, free space, peak memory and any errors.

- [ ] Check fresh install, guide skip and replay, denial, granting permission, return from Settings, app switching and screen lock. Check a device with an incompatible rear camera if available.
- [ ] Take 100 shots in batches of 10. Alternate AE and manual, Standard, Flat and NX1 Recipe. Include 20 shots with originals. Pause for heat or low space. Check gallery count, unique names, metadata pairing, dimensions, no crashes or stuck shutter. Repeat 20 background/resume cycles.
- [ ] Compare an evenly lit chart, skin tones, foliage, highlights and a dim scene under fixed exposure, focus and WB. Render all five recipes from the same original. Inspect full-size shadow detail, clipping, skin tone, grain and edge artifacts. Preserve originals. Compare preview with saved output.
- [ ] On disposable samples test ZIP cancellation, export, extraction, metadata and byte equality. Check delete cancellation, then remove only the disposable selection. Verify other originals, JPEGs and metadata remain intact.
- [ ] Test low-space behavior on a constrained test device. Check partial-write errors and retry. Review and clear a dummy log. Never send private diagnostic data for this check.

## Direct APK signing on Windows

Use the existing distribution key. Never commit the keystore or passwords. Keep a verified encrypted backup separately. A debug installation cannot receive a direct update signed by an unrelated release key. Do not uninstall a test or development build to resolve this problem. Preserve the originals and recipes. See [Android signing guidance](https://developer.android.com/studio/publish/app-signing).

Use PowerShell with JDK 17 and Android Build Tools 35.0.0. Run the local checks above first to populate the offline cache. Use the following command with an independently trusted, previously distributed APK. The script checks its application ID, signature and debug flag before prompting for a key.

```powershell
.\tools\Build-Release.ps1 -CheckOnly -PreviousApk "D:\Releases\previous.apk"
```

If there is no previous production APK, run `.\tools\Build-Release.ps1 -CheckOnly` and enter the expected signing **certificate** SHA-256 from a trusted release record. This differs from the APK file hash. If no record exists, verify the intended key with its owner before establishing the first fingerprint. Do not use a developer build as the reference. The script asks for an external keystore path, alias and passwords locally. Check-only mode validates the private key entry, certificate validity and fingerprint without signing an APK. It rejects Android Debug certificates.

Once the check passes and release signing is intended, repeat the same command without `-CheckOnly`. With a previous APK supplied, increase versionCode before building an update. The script checks the resulting APK against the expected package and signer. Only verified output is copied to a fresh directory under `build/direct-apk/` alongside `SHA256SUMS.txt` and `certificate-sha256.txt`. Verify these values again on the distribution copy. The script does not install or publish anything.

Direct APK distribution is the default. `-IncludeBundle` additionally builds and verifies an AAB with the same key. For future Play distribution, confirm the app signing and upload key roles first. An upload-only key is unsuitable for direct updates.

On failure, inspect the error, confirm the alias, certificate and version with the owner, and repeat the check. Never reuse a previous build output after an error. Keep the last working signed APK and its hash. Use a higher version code and the same signing identity when issuing a rollback build.

## Public release gates

- [ ] Confirm developer name, public support channel and rights to release the project under MIT. Review all Git history, contributor addresses, screenshots, guide illustrations and bundled notices before making source public. Verify name and trademark availability in target countries.
- [ ] Update `app/src/main/res/raw/privacy.txt`, `PRIVACY.md` and `docs/privacy.html` together with approved contact information and date. Host the HTML on a [public privacy page](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en) and verify it without signing in. Check every statement against the signed build.
- [ ] Prepare the [store listing](store/listing-en.md), 512 × 512 icon, 1024 × 500 feature graphic and clean, rights-cleared screenshots from the final build. Verify [asset requirements](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en). Keep test scenes and personal photos out of store submissions.
- [ ] Verify [target API](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en), device catalog, app access, ads, audience, content rating, support contact and Data safety responses. Current build has camera access only, local processing, no accounts, analytics, ads or automatic network transfers. Review user-directed file sharing and any future SDKs separately.
- [ ] Confirm [account testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) in Play Console if using Google Play. Test the signed bundle internally before any wider rollout.
- [ ] Obtain release approval before publishing source, tags, APKs, bundles or public pages. Record commit, signer fingerprint, hashes, version, test results and release channel.
