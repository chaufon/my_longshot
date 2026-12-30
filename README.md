# My Longshot

A small Android app for long screenshots. You scroll by hand; the app joins what you see into one image.

1. Swipe down and tap the **Long capture** tile.
2. Approve Android's screen capture prompt.
3. Open the screen you want and tap the floating **Start** button. You can drag it first.
4. Scroll slowly, up or down, then tap **Stop**. The capture also stops by itself at the size limit.
5. In the pop-up, choose **Copy**, **Share**, **Crop** or **Delete**. The picture is already saved.

If the button says "Too fast: scroll back", return to a part you already passed and carry on from there.

Opening the app shows every capture so far. The gear opens the settings: the size limit (6,000 pixels at first),
the folder, the floating button permission and the tile.

**Crop** cuts rows off the top and bottom. Keep the name to replace the picture, or change it to save a new one.

## Where pictures are saved

In `Pictures/Long captures`, until you delete them in the app or anywhere else. They show in the gallery, and
apps that you allow to see your photos can see them. Uninstalling the app keeps them, but a new install
doesn't list the old ones, because Android no longer counts them as the app's own.

## Privacy

| Permission | Why |
|---|---|
| Display over other apps | The floating button. It lets the app draw on the screen, not read it. |
| Foreground service, and its media projection type | Android requires both during a screen capture. |

There is no internet permission, Accessibility access or storage permission. The only code besides this
repository is Kotlin's standard library (JUnit is used for tests only). To check a built APK:

    aapt2 dump badging app-debug.apk | grep uses-permission

## Limits

- Apps that block screenshots come out black.
- Android's Settings app hides floating buttons, and other security-minded apps may too, so Start can't be tapped there.
- A piece of the scroll bar can remain at the right edge, where no frame showed that spot without it.
- Videos and animations can stop frames from being joined.
- Locking or rotating the phone ends the capture and keeps what was joined so far.
- Some apps refuse to open or paste very tall images.

## Build

Needs JDK 17 or later and the Android SDK (`ANDROID_HOME`). Android 10 (API 29) is the minimum version.

    ./gradlew testDebugUnitTest assembleDebug

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

`Stitcher.kt` joins the frames and has no Android code. `CaptureService.kt` runs one capture. `Captures.kt` stores,
lists and crops the pictures.

## Release

Pushing a tag like `v1.0.0` runs `.github/workflows/release.yml`: it runs the unit tests, builds the APK signed with the
release key and publishes it as a GitHub Release, which [Obtainium](https://github.com/ImranR98/Obtainium) can install
and update from. The tag sets the version, so every release needs a higher tag.

The workflow reads the key from the repository secrets `KEYSTORE_BASE64` (the keystore file in base64) and
`KEYSTORE_PASSWORD`; the key alias is `mylongshot`, and the certificate name must contain `CN=chaufon, O=My Longshot`.
Keep a copy of the keystore outside GitHub and outside your computer: without it, no update can install over the app.
