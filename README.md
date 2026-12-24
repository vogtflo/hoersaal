# Hörsaal

Unofficial Android client for the ETH Zürich Video Portal (https://video.ethz.ch).

This project is not affiliated with or endorsed by ETH Zurich. "ETH" is a trademark of ETH Zurich.

**[Download the APK](https://github.com/vogtflo/hoersaal/releases/latest)** and open it on your phone (Android 8.0 or newer).

<p>
  <img src="docs/home.png" width="240" alt="Home screen">
  <img src="docs/course.png" width="240" alt="Course page">
  <img src="docs/settings.png" width="240" alt="Settings">
</p>

## Features

- Stream lectures, or download them and watch offline
- Sign in with your ETH account to see protected lectures
- Open lectures that have their own password
- Browse by department and semester, or search
- My List and playlists
- Watch progress per lecture and per course
- Choose the default quality, or limit downloads to Wi-Fi
- Resume stopped downloads and delete watched ones
- Optionally download new lectures of saved courses when you open the app

## Requirements

Android 8.0 or newer. Signing in is optional and offered on the first open. Without it, you can watch public lectures and your downloads. Your progress and lists stay on the phone.

## Build

You need JDK 17 and the Android SDK (platform 34). Set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=/path/to/sdk`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Privacy

- You sign in on the ETH / Switch edu-ID page inside the app. The app does not read or store your password.
- A lecture password that you enter is sent to `video.ethz.ch` only. It is kept in memory and never saved.
- The session cookie, downloads, lists and progress stay in the app's private storage on your phone.
- The app has no analytics and no server of its own.

## Use of lectures

Lectures belong to their authors and ETH Zurich. Downloads are for your own offline viewing. Do not share them.

## License

[MIT](LICENSE)
