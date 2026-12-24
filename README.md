# Mirilla for Android

The app for [Mirilla](https://github.com/loque036/mirilla), a small recorder for home cameras: live pictures, talking to visitors, and an alert when somebody rings the doorbell. For phones and tablets with Android 10 or newer, in English, Spanish and Bulgarian.

**Work in progress.** Recordings and Mirilla's settings still open as web pages inside the app.

## Installing

Download the `.apk` file from the [latest release](https://github.com/loque036/mirilla-android/releases/latest) on your phone or tablet and open it. Android asks once whether your browser may install apps. Newer versions are installed the same way, over the old one. You need Mirilla 0.5.0 or newer.

## Alerts

The app keeps one quiet connection to your Mirilla, so alerts need no Google service and nothing has to be opened to the internet. Away from home it works as far as your phone can reach Mirilla, for example through a VPN. Android shows a permanent, silent notification for this.

## Building

Open the project in Android Studio, or run `gradle assembleDebug` with JDK 21 and the Android SDK.

## Privacy

The app only talks to the Mirilla you enter. It saves the address and a login token, never your password.
