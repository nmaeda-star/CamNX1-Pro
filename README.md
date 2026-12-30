# CamNX1 Pro

An independent still camera for the NX1. **0.2.0-beta.1** is a test build. The manufacturer does not sponsor or endorse this project.

[User guide](USER-GUIDE.md) · [Illustrated PDF](docs/CamNX1-Pro-User-Guide.pdf) · [Example recipe](docs/Tokyo-Afternoon.json) · [Privacy](PRIVACY.md) · [Release checklist](docs/RELEASE.md)

## Take a photo

Hold the NX1 upright. Grant Camera permission, tap a subject to focus and press the white shutter. Start in AE or switch to manual exposure. Use the dial to change the selected control. Tap the recipe name for a still preview and choose **Apply** to use that look for future shots.

- Choose Standard, NX1 Recipe or Flat JPEG processing. The live finder does not simulate recipes.
- Adjust brightness, contrast, highlights, shadows, saturation, warmth, grain and vignette. Save and exchange version 1 JSON recipes.
- Enable **Save original YUV** before shooting to reprocess a photo later. Keep around 30 MB per original in addition to the JPEG.
- Use **Camera settings → Original storage** to select and export originals with available capture metadata. Check the ZIP before deleting anything. This beta cannot import ZIP backups.

## Compatibility and files

The project targets the NX1 rear camera in portrait orientation. Android 8.0 or later is necessary. The app also requires Camera2 manual sensor and manual post-processing capabilities, a 90° sensor, compatible preview streams and 5184 × 3888 plus 640 × 480 YUV output. Other models and combinations of streams are unverified.

JPEGs are 3888 × 5184. On Android 10 and later, look in `DCIM/NX1Camera`. Earlier versions use app-specific storage. NV21 originals are uncompressed YUV images, not sensor RAW. The app stores originals and JSON metadata in its external files directory. Clearing app data or uninstalling removes these files, preferences and saved recipes. Export wanted files first.

## Build on Windows

Install JDK 17, Android SDK Platform 36 and Build Tools 35.0.0. Set `JAVA_HOME` and `ANDROID_HOME`. The Gradle wrapper downloads Gradle 8.11.1 on first use. Android Gradle Plugin 8.10.1 targets API 36. There are no external app runtime dependencies.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```

The debug APK is in `app/build/outputs/apk/debug/`. The package ID remains `dev.nmaeda.nx1camera`. An installed build with a different signer cannot be updated with this debug APK. Keep the existing app and its originals intact. For signing, device checks and distribution, see the [maintainer guide](docs/RELEASE.md).

## License

Project source is available under the [MIT License](LICENSE). The [Gradle wrapper notices](gradle/GRADLE-NOTICE.txt) and [Gradle license](gradle/GRADLE-LICENSE.txt) apply to the build tooling. JUnit is a test-only dependency. The illustrations in the guide use a simulated camera scene. Product names and marks belong to their respective owners.
