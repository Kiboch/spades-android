# SPADES for Android

**Your media. Your space.** SPADES is a native Android app for saving media from links and keeping it in a personal offline library.

![SPADES feature preview](docs/images/feature-overview.png)

*Promotional feature artwork; interface panels are illustrative and are not device screenshots.*

## Download

Install [`SPADES-universal-v2.0.0.apk`](release/SPADES-universal-v2.0.0.apk) on a supported Android device. The APK is signed and includes ARM64 and x86_64 native runtimes. Android 8.0 (API 26) or later is required. 32-bit ARM devices are not supported by this build.

SHA-256: see [`SHA256SUMS.txt`](release/SHA256SUMS.txt).

## Features

- Link preview and media extraction powered by yt-dlp.
- Video downloads with selectable MP4 quality; audio downloads with MP3/WAV options; direct image downloads.
- Background download queue with progress notifications.
- Save into the app’s default Downloads/SPADES location or choose a destination.
- Offline library with playback, sharing, deletion, and retry controls.
- Video playback with aspect-ratio handling, audio playback, and picture-in-picture support.
- Appearance controls for system/light/dark themes, accent colors, motion, and liquid-glass effects.
- Completion alerts, vibration, and network status reporting.
- Feedback opens the user’s email app; support links to PayPal.

Downloads depend on the source website, network, Android version, and available formats. Only download and share media when you have the rights and permission to do so, and follow each source service’s terms.

## Build from source

Open the `android` directory in Android Studio, allow Gradle sync, then build the `app` module. The project uses Kotlin, Jetpack Compose, Gradle Kotlin/Groovy build scripts as included, Java 17, Android Gradle Plugin 8.13.2, Gradle 8.13, and Android SDK 36. The app uses yt-dlp through Chaquopy; Python dependencies are declared in `android/app/build.gradle`.

Do not commit signing keys, passwords, `local.properties`, or private signing configuration. The published APK’s signing key is intentionally not included.

## Support the project

[![Donate with PayPal](https://img.shields.io/badge/Donate-PayPal-0070BA?logo=paypal&logoColor=white)](https://www.paypal.com/ncp/payment/QRYSVU699QSMA)

## Project information

Created by **KIBOCH**. See [Terms](TERMS.md) and [Privacy](PRIVACY.md). This repository is public for viewing and distribution; no open-source license is granted by default. All rights reserved unless the author gives written permission.
