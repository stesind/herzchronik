# HerzChronik

**English** | [Deutsch](README.de.md)

Android app (Kotlin, Jetpack Compose) for automatically importing blood pressure readings via Bluetooth LE (e.g., Medisana / Transtek `1490BS`), storing and analyzing them locally, syncing with **Android Health Connect**, and exporting **PDF doctor reports** and **CSV** files.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="18%" alt="Main screen with latest measurement" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="18%" alt="Blood pressure, pulse and weight charts" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="18%" alt="Measurement details and classification" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="18%" alt="Appearance, language and profile settings" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="18%" alt="Encrypted backup, SAF auto-backup and reminders" />
</p>

## Features

- **Bluetooth LE & Background Service**
  - Supports the standard Bluetooth Blood Pressure Profile (Service `0x1810`, Characteristic `0x2A35`, optional RACP `0x2A52`) without requiring Bluetooth bonding/pairing.
  - Unknown blood pressure monitors are never connected automatically: the app asks for confirmation via notification or dialog before syncing.
  - Optional foreground/background service (`SyncService`) to receive readings even when the app is closed, with a shortcut to Android battery optimization settings.
  - Optionally sets the monitor’s clock (`0x1805`/`0x2A2B` or `0x2A08`) to phone time on every connection and reads the monitor’s battery level (`0x180F`/`0x2A19`).
- **Latest Readings, Offline History & Manual Entry**
  - The latest reading is saved immediately with the current timestamp and synced automatically.
  - Additional older offline readings sent by the monitor are staged in a review table where date/time can be adjusted and entries selected before importing.
  - Add manual measurements via the **+** button and attach custom notes to any measurement.
  - Duplicate prevention via unique fingerprints.
- **Personal Data, Weight, Medication & Blood Pressure Classification**
  - Store optional name, date of birth, gender, weight, and medication in Settings.
  - Automatic classification according to **ESC/ESH guidelines** (7 levels from *Low* and *Optimal* to *Grade 3*) with a color scale and age-adjusted target ranges.
  - Current weight from Settings is attached to each measurement, adjustable in exact **0.1 kg steps** (`−0.1` / `+0.1`), and saved back to Settings.
  - Configured medication is stored with each measurement; toggle *Medication taken* per reading.
- **Charts & Analytics**
  - Interactive blood pressure (systolic/diastolic), pulse, and weight trend charts with time range filters (*7 / 30 / 90 days / All*), reference guidelines (120 / 140 / 90 mmHg), plus **morning/evening and 7-day averages**.
- **Backup & Restore, PDF Doctor Report & CSV Export**
  - Versioned **JSON backup & restore** covering measurements, profile, medication, reminders, and known devices – with optional **AES-256-GCM password encryption** (PBKDF2-HMAC-SHA256) and **automatic folder backups** via Android Storage Access Framework (SAF, ideal for local storage, Syncthing, or Nextcloud).
  - Printable **A4 PDF doctor report** with time range selection, patient info, summary metrics, vector trend chart, and multi-page measurement table – save or share/print directly.
  - **CSV export** (semicolon-separated, UTF-8 with BOM for Excel/LibreOffice).
- **Android Health Connect**
  - Individual toggles to sync **Blood pressure**, **Pulse (Heart rate)**, and **Weight**; later time or weight edits update existing records via stable `clientRecordId`, and deletions remove them from Health Connect as well.
  - On-demand **import from Health Connect** to bring existing blood pressure readings (with matching pulse and weight records) into HerzChronik without duplicates.
- **Measurement Reminders & Multilingual UI**
  - Configurable daily morning and evening measurement reminders (rescheduled automatically after reboot).
  - Available in **English** and **German** (follows Android system language or switchable inside Settings / Android per-app language settings).

## Privacy

All measurements and settings are stored strictly locally on the device (`herzchronik.db` in Room/SQLite and `SharedPreferences`) and optionally written to **Android Health Connect**. No account, no cloud, and no tracking – see [PRIVACY.md](PRIVACY.md) for details.

## Installation

- **F-Droid repository (automatic updates):** Open [stesind.github.io/herzchronik](https://stesind.github.io/herzchronik/) to add HerzChronik’s official F-Droid repository via QR code or one tap in **F-Droid**, **Droid-ify**, or **Neo Store**.
- **Automatic updates via Obtainium:** Add `https://github.com/stesind/herzchronik` in [Obtainium](https://github.com/ImranR98/Obtainium) to install HerzChronik and receive automatic updates directly from GitHub Releases.
- **Direct APK download:** Download the latest `HerzChronik-v*.apk` from [GitHub Releases](https://github.com/stesind/herzchronik/releases).

## Build & Test

### Requirements
- Android Studio (JDK 17–25)
- Physical Android device running Android 9 (API 28) or higher for Bluetooth LE (Health Connect is built into Android 14+ and available via Google Play on earlier versions)

### Gradle Commands
```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run unit tests
./gradlew :app:testDebugUnitTest
```

### Tech Stack
- Kotlin, Jetpack Compose (Material 3, Edge-to-Edge)
- Room (SQLite) with KSP
- Android Health Connect SDK (`androidx.health.connect:connect-client`)
- Gradle 9.9.4 / Android Gradle Plugin 9.5.3 (`minSdk 28`, `targetSdk 35`, `compileSdk 36`)

## Medical Disclaimer

This program is intended solely for personal record-keeping and an overview of your blood pressure readings. It does **not** constitute medical advice, diagnosis, or treatment of any kind. Blood pressure classifications follow general ESC/ESH guidelines for adults. If you have any questions, uncertainties, symptoms, or suspect a medical condition, please always consult a doctor.

## License

Copyright © 2026 Steffen Sindzinski

This project is licensed under the **GNU Affero General Public License v3.0 or later** (`AGPL-3.0-or-later`) – see [LICENSE](LICENSE) for details. Third-party Apache 2.0 library notices are listed in [NOTICE](NOTICE). Contact & legal notice: [IMPRINT.md](IMPRINT.md).
