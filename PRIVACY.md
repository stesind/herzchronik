# Privacy Policy – HerzChronik

**English** | [Deutsch](PRIVACY.de.md)

Last updated: December 2026

## 1. Overview

**HerzChronik** is a privacy-first, open-source Android application for recording and managing blood pressure measurements. The app is designed so that **no personal or health data is ever transmitted to the developer or any third-party servers**.

- No user account or registration
- No cloud backend operated by the developer
- No analytics, telemetry, crash reporting, or advertising SDKs
- Full source code is publicly available under the GNU AGPL v3.0 or later

## 2. Locally Stored Data

All data you record or configure is stored exclusively on your Android device (in a local SQLite/Room database `herzchronik.db` and Android `SharedPreferences`):

- **Measurements**: systolic/diastolic blood pressure, pulse, irregular pulse indicator, measurement timestamp, optional weight, medication name & intake flag, optional notes, and source device identifier.
- **Optional personal profile**: name, date of birth, gender, default weight, and medication (used locally for ESC/ESH classification and optional PDF doctor reports).
- **Device & app settings**: Bluetooth addresses and names of confirmed blood pressure monitors, background sync preferences, measurement reminder times, language, and theme choice.

**Android System Backup (`android:allowBackup="true"`):** The app supports standard Android Auto Backup so your measurements and settings can be restored when switching devices or reinstalling the app. Whether and where backups are stored (e.g., encrypted in your personal Google account) is controlled solely by your Android system settings (*Settings → System/Google → Backup*). The developer never has access to these backups, and you can disable Android Backup at any time in your device settings.

## 3. Android Health Connect (Optional)

Synchronization with **Android Health Connect** is completely optional and controlled individually by you in Settings.

- **Permissions requested**:
  - `WRITE_BLOOD_PRESSURE`, `WRITE_HEART_RATE`, `WRITE_WEIGHT` – writes blood pressure, pulse (heart rate), and weight entries you explicitly enable
  - `READ_BLOOD_PRESSURE`, `READ_HEART_RATE`, `READ_WEIGHT`, `READ_HEALTH_DATA_HISTORY` – requested **only** when you explicitly tap *Import from Health Connect* to import existing readings into your local HerzChronik database
- Updating a measurement’s time or weight updates the corresponding Health Connect record; deleting a measurement in HerzChronik also removes that record from Health Connect.
- You can disable synchronization in HerzChronik or revoke permissions at any time in Android’s Health Connect settings.

## 4. Device Permissions

HerzChronik only requests Android permissions required for its features:

- **Bluetooth (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`)**: discovers and receives readings from your confirmed Bluetooth LE blood pressure monitor. On Android 9–11, Android technically requires `ACCESS_FINE_LOCATION` to scan for Bluetooth LE devices; HerzChronik **never** accesses, collects, or stores your geographic location.
- **Foreground service & boot (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `RECEIVE_BOOT_COMPLETED`)**: used only if you enable automatic background synchronization or daily measurement reminders.
- **Notifications (`POST_NOTIFICATIONS`)**: used solely to show background service status, confirmation prompts for newly discovered monitors, sync alerts, and your configured measurement reminders.

## 5. Backups, Exports & Sharing (JSON / PDF / CSV)

Versioned JSON backups (optionally password-encrypted using AES-256-GCM and PBKDF2-HMAC-SHA256), PDF doctor reports, and CSV files are generated locally on your device and are only saved or shared when you explicitly initiate an action via Android’s system picker or share sheet. If you enable automatic folder backups, HerzChronik only writes to the specific folder you select via Android’s Storage Access Framework (SAF); an optional auto-backup password is stored encrypted locally via Android Keystore.

## 6. Data Deletion

You can delete individual measurements at any time inside the app. Clearing the app’s storage in Android settings or uninstalling HerzChronik permanently deletes all locally stored app data.

## 7. Contact

HerzChronik is developed and maintained as an open-source project by Steffen Sindzinski. If you have questions about privacy or this application, please contact **herzchronik.app@gmail.com** or reach out via the project’s source repository.
