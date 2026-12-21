# Datenschutzerklärung – HerzChronik

[English](PRIVACY.md) | **Deutsch**

Stand: Dezember 2026

## 1. Überblick

**HerzChronik** ist eine datensparsame Open-Source-Android-App zur Erfassung und Auswertung von Blutdruckmessungen. Die App ist so konzipiert, dass **keinerlei personenbezogene Daten oder Gesundheitsdaten an den Entwickler oder externe Server übertragen werden**.

- Kein Nutzerkonto und keine Registrierung
- Keine Cloud-Server des Entwicklers
- Keine Analyse-, Tracking-, Absturz- oder Werbe-SDKs
- Vollständiger Quellcode öffentlich einsehbar unter GNU AGPL v3.0 oder neuer

## 2. Lokal gespeicherte Daten

Alle erfassten Werte und Einstellungen werden ausschließlich lokal auf Ihrem Android-Gerät gespeichert (in der lokalen SQLite/Room-Datenbank `herzchronik.db` sowie in den Android `SharedPreferences`):

- **Messwerte**: systolischer/diastolischer Blutdruck, Puls, Hinweis auf unregelmäßigen Puls, Zeitstempel, optionales Gewicht, Medikation inkl. Einnahmestatus, optionale Notizen sowie Kennung des Messgeräts.
- **Optionale persönliche Angaben**: Name, Geburtsdatum, Geschlecht, Standardgewicht und Medikation (ausschließlich lokal genutzt für die ESC/ESH-Einordnung und optionale PDF-Arztberichte).
- **Geräte- & App-Einstellungen**: Bluetooth-Adressen und -Namen bestätigter Messgeräte, Hintergrunddienst-Einstellungen, Erinnerungszeiten, Sprache und Farbschema.

**Android-Datensicherung (`android:allowBackup="true"`):** Die App unterstützt das reguläre Android-Systembackup, damit Ihre Messwerte und Einstellungen bei einem Gerätewechsel oder einer Neuinstallation wiederhergestellt werden können. Ob und wohin (z. B. verschlüsselt in Ihr persönliches Google-Konto) gesichert wird, steuern allein Sie über die Android-Systemeinstellungen (*Einstellungen → System/Google → Sicherung*). Der Entwickler hat zu keinem Zeitpunkt Zugriff auf diese Sicherungen. Sie können die Android-Datensicherung jederzeit in Ihren Systemeinstellungen deaktivieren.

## 3. Android Health Connect (optional)

Die Synchronisation mit **Android Health Connect** ist vollständig freiwillig und in den Einstellungen einzeln schaltbar.

- **Angeforderte Berechtigungen**:
  - `WRITE_BLOOD_PRESSURE`, `WRITE_HEART_RATE`, `WRITE_WEIGHT` – schreibt von Ihnen aktivierte Blutdruck-, Puls- (Herzfrequenz-) und Gewichtswerte
  - `READ_BLOOD_PRESSURE`, `READ_HEART_RATE`, `READ_WEIGHT`, `READ_HEALTH_DATA_HISTORY` – werden **ausschließlich** angefordert, wenn Sie aktiv *Aus Health Connect importieren* auslösen, um vorhandene Messungen lokal in HerzChronik zu übernehmen
- Nachträgliche Änderungen an Zeit oder Gewicht aktualisieren den jeweiligen Eintrag in Health Connect; das Löschen einer Messung in HerzChronik entfernt den zugehörigen Eintrag auch aus Health Connect.
- Sie können die Synchronisation jederzeit in HerzChronik deaktivieren oder Berechtigungen in den Android-Einstellungen von Health Connect widerrufen.

## 4. Geräteberechtigungen

HerzChronik fordert nur Berechtigungen an, die unmittelbar für den Funktionsumfang benötigt werden:

- **Bluetooth (`BLUETOOTH_SCAN` mit `neverForLocation`, `BLUETOOTH_CONNECT`)**: zum Suchen und Empfangen von Messwerten Ihres bestätigten Bluetooth-LE-Blutdruckmessgeräts. Auf Android 9–11 verlangt Android für Bluetooth-LE-Scans technisch die Berechtigung `ACCESS_FINE_LOCATION`; HerzChronik erfasst, verarbeitet oder speichert **zu keinem Zeitpunkt** Ihren Standort.
- **Hintergrunddienst & Gerätestart (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `RECEIVE_BOOT_COMPLETED`)**: nur aktiv, wenn Sie den automatischen Hintergrunddienst oder tägliche Mess-Erinnerungen einschalten.
- **Benachrichtigungen (`POST_NOTIFICATIONS`)**: ausschließlich für den Status des Hintergrunddienstes, Rückfragen bei neuen Bluetooth-Geräten, Sync-Hinweise und Ihre eingestellten Mess-Erinnerungen.

## 5. Backups, Export & Teilen (JSON / PDF / CSV)

Versionierte JSON-Backups (optional mit Passwort über AES-256-GCM und PBKDF2-HMAC-SHA256 verschlüsselt), PDF-Arztberichte und CSV-Dateien werden ausschließlich lokal auf dem Gerät erzeugt und nur dann gespeichert oder geteilt, wenn Sie dies ausdrücklich über den Android-Dateiauswahldialog bzw. das Teilen-Menü auslösen. Bei aktiviertem automatischem Ordner-Backup schreibt HerzChronik ausschließlich in den von Ihnen über Androids Storage Access Framework (SAF) gewählten Ordner; ein optionales Passwort hierfür wird lokal verschlüsselt im Android Keystore abgelegt.

## 6. Löschen von Daten

Einzelne Messungen können jederzeit direkt in der App gelöscht werden. Durch Löschen der App-Daten in den Android-Systemeinstellungen oder Deinstallieren von HerzChronik werden sämtliche lokal gespeicherten Daten vollständig entfernt.

## 7. Kontakt

HerzChronik wird als Open-Source-Projekt von Steffen Sindzinski entwickelt. Bei Fragen zum Datenschutz oder zur App erreichen Sie den Entwickler per E-Mail unter **herzchronik.app@gmail.com** oder über das Quellcode-Repository.
