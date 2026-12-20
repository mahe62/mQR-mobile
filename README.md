# mQR - Mobile QR Code Scanner

A **100% offline** Android **QR Code & Barcode scanner and generator** — no ads, no tracking, and no internet permission.

Built with **Kotlin**, **Jetpack Compose (Material 3)**, **CameraX**, **ML Kit Barcode Scanning (bundled/offline)**, and **ZXing**.

---

## Features

- **Offline Scanning**: Scan QR codes and barcodes with the camera (CameraX + bundled ML Kit model) without an internet connection.
- **Share Image to mQR**: Supports sharing images directly from other apps to scan QR codes inside them.
- **Quick Settings Tile**: Launch the scanner directly from the Android Quick Settings panel via the `mQR Scan` tile.
- **Smart Content Detection**:
  - Plain text
  - URLs / Links (with a warning when not using HTTPS)
  - Wi-Fi networks (with show/copy password options)
  - Product barcodes
  - Email, Phone, and more
- **Digital Wallet Shortcuts (QRIS)**: Detects common Indonesian digital wallet apps (GoPay, Gojek, DANA, ShopeePay, Shopee, OVO, LinkAja, Flip) via `<queries>` in the manifest.
- **QR Code Generator**: Generate QR codes offline using ZXing Core.
- **SVG Export**: Supports generating QR output in SVG format.
- **Local History**: Stored locally using **Room Database**, with preferences saved via **DataStore**.
- **Bilingual**: Supports Indonesian and English.
- **Privacy First**: `allowBackup="false"` and **no `INTERNET` permission**.

---

## Tech Stack & Dependencies

| Component | Technology |
| --- | --- |
| Language | Kotlin (JVM target 17) |
| UI | Jetpack Compose + Material 3 |
| Camera | CameraX `1.4.1` |
| Barcode Scanner | Google ML Kit Barcode Scanning `17.3.0` (bundled offline model) |
| QR Generator | ZXing Core `3.5.3` |
| Local Database | Room `2.6.1` (with KSP) |
| Preferences | DataStore Preferences `1.1.1` |
| Min SDK / Target SDK | API 24 (Android 7.0) / API 35 (Android 15) |

---

## Permissions

The app only requests the permissions it actually needs:
- `CAMERA` — to scan QR codes and barcodes.
- `VIBRATE` — for haptic feedback when a scan succeeds.
- `WRITE_EXTERNAL_STORAGE` (max Android 9 / API 28) — to save generated images on older devices.

---

## Project Structure

```text
mQR/
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/id/pindai/app/
│       │   ├── MainActivity.kt
│       │   ├── Scan.kt
│       │   ├── Screens.kt
│       │   ├── Logic.kt
│       │   └── Ui.kt
│       └── res/
├── build.gradle.kts
├── gradle.properties
├── settings.gradle.kts
└── .gitignore
```

---

## Build Prerequisites

- **JDK 17**
- **Android Studio** (latest) or **Android SDK Command-line Tools** (API 35)
- **Gradle** (via Android Studio or a locally installed `gradle` command)

---

## Signing Configuration (For Release Builds)

This repository does **not** include a keystore or signing passwords. Both `keystore.properties` and `*.jks` are ignored in `.gitignore`.

To create a signed **release** build:

1. Generate a new keystore (if you don't already have one):
   ```bash
   keytool -genkey -v -keystore app/release.jks \
     -keyalg RSA -keysize 2048 -validity 10000 -alias mqr
   ```

2. Create a `keystore.properties` file in the project root:
   ```properties
   storeFile=release.jks
   storePassword=YOUR_KEYSTORE_PASSWORD
   keyAlias=mqr
   keyPassword=YOUR_KEY_PASSWORD
   ```

> Without `keystore.properties`, the project can still be synced and built for the **debug** variant.

---

## How to Build

### 1. Clone the Repository
```bash
git clone https://github.com/mahe62/mQR-mobile
cd mQR
```

### 2. Build Debug APK
```bash
gradle assembleDebug
```
Output location:
```text
app/build/outputs/apk/debug/
```

### 3. Build Release APK
Make sure `keystore.properties` and `app/release.jks` are set up, then run:
```bash
gradle assembleRelease
```
Because **ABI splits** are enabled, release APKs are generated per architecture along with a universal APK:
- `app-arm64-v8a-release.apk` (recommended for most modern devices)
- `app-armeabi-v7a-release.apk`
- `app-x86_64-release.apk`
- `app-universal-release.apk`

Output location:
```text
app/build/outputs/apk/release/
```

---

## How to Install

### Using ADB
Connect your Android device (with *USB Debugging* enabled), then run:
```bash
adb install app/build/outputs/apk/release/app-arm64-v8a-release.apk
```
*(Adjust the APK path for your device architecture, or use `app-debug.apk` for the debug build.)*

### Manual Installation
1. Copy the `.apk` file to your Android device.
2. Open it with a file manager.
3. Allow installation from unknown sources if prompted.
4. Tap **Install**.

---

## License

This project is licensed under the [MIT License](LICENSE).
