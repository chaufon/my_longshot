# My Longshot

A small Android app for long screenshots. You scroll by hand; the app joins what you see into one image.

1. Swipe down and tap the **Long capture** tile.
2. Approve Android's screen capture prompt.
3. Open the screen you want and tap the floating **Start** button. You can drag it first.
4. Scroll slowly, up or down, then tap **Stop**.
5. In the pop-up, choose **Copy**, **Share**, **Save** or **Delete**.

If the button says "Too fast: scroll back", return to a part you already passed and carry on from there.

## Privacy

| Permission | Why |
|---|---|
| Display over other apps | The floating button. It lets the app draw on the screen, not read it. |
| Foreground service, and its media projection type | Android requires both during a screen capture. |

There is no internet permission, Accessibility access or storage permission. The only code besides this
repository is Kotlin's standard library (JUnit is used for tests only). To check a built APK:

    aapt2 dump badging app-debug.apk | grep uses-permission

The last three captures stay in the app's private storage, so a copied image can still be pasted later.
Nothing goes to the gallery until you tap **Save**.

## Limits

- Apps that block screenshots come out black.
- Android's Settings app hides floating buttons, and other security-minded apps may too, so Start can't be tapped there.
- Small pieces of the scroll bar can show at the right edge.
- Videos and animations can stop frames from being joined.
- Locking or rotating the phone ends the capture and keeps what was joined so far.
- Some apps refuse to open or paste very tall images.

## Build

Needs JDK 17 or later and the Android SDK (`ANDROID_HOME`). Android 10 (API 29) is the minimum version.

    ./gradlew testDebugUnitTest assembleDebug

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

`Stitcher.kt` joins the frames and has no Android code. `CaptureService.kt` runs one capture.
