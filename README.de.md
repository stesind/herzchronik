# HerzChronik

[English](README.md) | **Deutsch**

Android-App (Kotlin, Jetpack Compose) zum automatischen Einlesen von Blutdruckmessungen per Bluetooth LE (z. B. Medisana / Transtek `1490BS`), zur lokalen Speicherung, Auswertung, Synchronisation mit **Android Health Connect** sowie zum Export als **PDF-Arztbericht** und **CSV**.

<p align="center">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png" width="18%" alt="Startansicht mit aktueller Messung" />
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png" width="18%" alt="Blutdruck-, Puls- und Gewichtsdiagramm" />
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png" width="18%" alt="Messwert-Details und Einordnung" />
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png" width="18%" alt="Darstellung, Sprache und persönliche Daten" />
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/5.png" width="18%" alt="Verschlüsseltes Backup, SAF-Auto-Backup und Erinnerungen" />
</p>

## Funktionen

- **Bluetooth LE & Hintergrunddienst**
  - Unterstützt das standardisierte Bluetooth-Blutdruckprofil (Service `0x1810`, Characteristic `0x2A35`, optional RACP `0x2A52`) – ohne vorherige Bluetooth-Kopplung.
  - Neue Blutdruckgeräte werden nie ungefragt verbunden: Die App fragt per Benachrichtigung oder Dialog, ob das Gerät hinzugefügt werden soll.
  - Optionaler Vordergrund-/Hintergrunddienst (`SyncService`) zum automatischen Empfangen auch bei geschlossener App, inkl. Direktlink zu den Android-Akku-Einstellungen.
  - Stellt auf Wunsch bei jeder Verbindung automatisch die Uhr des Messgeräts (`0x1805`/`0x2A2B` bzw. `0x2A08`) auf Handyzeit und liest den Akkustand (`0x180F`/`0x2A19`) aus.
- **Aktuelle Messung, ältere Offline-Messungen & manuelle Eingabe**
  - Die neueste Messung wird direkt mit aktuellem Zeitstempel gespeichert und synchronisiert.
  - Überträgt das Gerät zusätzlich ältere (offline gespeicherte) Messungen, landen diese automatisch in einer Prüftabelle mit änderbarem Datum/Uhrzeit und Auswahl-Checkboxen.
  - Über den **+**-Button lassen sich Messungen auch manuell eintragen; zu jeder Messung kann eine Notiz hinterlegt werden.
  - Duplikatschutz über eindeutige Fingerprints.
- **Persönliche Daten, Gewicht, Medikation & Blutdruck-Einordnung**
  - In den Einstellungen können Name, Geburtsdatum, Geschlecht, Gewicht und Medikation gespeichert werden.
  - Einordnung jeder Messung nach **ESC/ESH-Leitlinie** (7 Stufen von *Niedrig* über *Optimal* / *Normal* bis *Grad 3*) mit Farbskala und altersangepasstem Zielbereich.
  - Das Gewicht aus den Einstellungen wird zu jeder Messung gespeichert, lässt sich in exakten **0,1-kg-Schritten** (`−0,1` / `+0,1`) anpassen und wird wieder in die Einstellungen übernommen.
  - Die in den Einstellungen hinterlegte Medikation wird zu jeder Messung gespeichert; per Checkbox lässt sich pro Messung markieren, ob das Medikament eingenommen wurde.
- **Diagramm & Statistiken**
  - Interaktives Verlaufsdiagramm für Blutdruck (Systole/Diastole), Puls und Gewicht mit Zeitraumfilter (*7 / 30 / 90 Tage / Alle*), Richtlinien (120 / 140 / 90 mmHg) sowie **Morgen-/Abend- und 7-Tage-Durchschnitt**.
- **Backup & Wiederherstellung, Arztbericht (PDF) & CSV-Export**
  - Versioniertes **JSON-Backup & Wiederherstellung** für Messungen, Profil, Medikation, Erinnerungen und bekannte Geräte – mit optionaler **AES-256-GCM-Passwortverschlüsselung** (PBKDF2-HMAC-SHA256) sowie **automatischem Ordner-Backup** über Android Storage Access Framework (SAF, ideal für lokalen Speicher, Syncthing oder Nextcloud).
  - Druckfertiger **A4-Arztbericht (PDF)** mit Zeitraumauswahl, Patientendaten, Kennwerten, Vektor-Verlaufsdiagramm und mehrseitiger Messwert-Tabelle – zum Speichern oder direkten Teilen/Drucken.
  - **CSV-Export** (Semikolon-getrennt, UTF-8 mit BOM für Excel/LibreOffice).
- **Android Health Connect**
  - Einzeln schaltbare Synchronisation für **Blutdruck**, **Puls (Herzfrequenz)** und **Gewicht**; nachträgliche Zeit- und Gewichtsänderungen aktualisieren bestehende Einträge (stabile `clientRecordId`), Löschen entfernt sie auch aus Health Connect.
  - **Import aus Health Connect** auf Knopfdruck, um vorhandene Blutdruckwerte (inkl. zeitnaher Puls- und Gewichtsdaten) ohne Duplikate in HerzChronik zu übernehmen.
- **Mess-Erinnerungen & Mehrsprachigkeit**
  - Konfigurierbare tägliche Morgen- und Abend-Erinnerungen (inkl. Neuplanung nach Geräteneustart).
  - Verfügbar auf **Deutsch** und **Englisch** (automatisch nach Android-Systemsprache oder direkt in den App-Einstellungen umschaltbar).

## Datenschutz

Alle Messungen und Einstellungen werden ausschließlich lokal auf dem Gerät gespeichert (`herzchronik.db` in Room/SQLite und `SharedPreferences`) und nur auf Wunsch an **Android Health Connect** übertragen. Es gibt kein Nutzerkonto, keine Cloud und kein Tracking – Details siehe [PRIVACY.de.md](PRIVACY.de.md).

## Installation

- **F-Droid-Repository (automatische Updates):** Öffne [stesind.github.io/herzchronik](https://stesind.github.io/herzchronik/), um das offizielle HerzChronik-F-Droid-Repository per QR-Code oder einem Tipp in **F-Droid**, **Droid-ify** oder **Neo Store** hinzuzufügen.
- **Automatische Updates mit Obtainium:** Füge in [Obtainium](https://github.com/ImranR98/Obtainium) einfach `https://github.com/stesind/herzchronik` als neue App hinzu, um HerzChronik direkt aus den GitHub Releases zu installieren und automatisch aktuell zu halten.
- **Direkter APK-Download:** Lade die aktuelle `HerzChronik-v*.apk` unter [GitHub Releases](https://github.com/stesind/herzchronik/releases) herunter.

## Projekt bauen & testen

### Voraussetzungen
- Android Studio (mit JDK 17–25)
- Android-Gerät ab Android 9 (API 28) für Bluetooth LE (Health Connect ist ab Android 14 integriert, darunter über den Play Store verfügbar)

### Gradle-Befehle
```bash
# Debug-APK bauen
./gradlew :app:assembleDebug

# Unit-Tests ausführen
./gradlew :app:testDebugUnitTest
```

### Tech-Stack
- Kotlin, Jetpack Compose (Material 3, Edge-to-Edge)
- Room (SQLite) mit KSP
- Android Health Connect SDK (`androidx.health.connect:connect-client`)
- Gradle 9.9.4 / Android Gradle Plugin 9.5.3 (`minSdk 28`, `targetSdk 35`, `compileSdk 36`)

## Medizinischer Hinweis

Dieses Programm dient ausschließlich der persönlichen Dokumentation und Übersicht der eigenen Blutdruckwerte und stellt **keinerlei medizinische Beratung, Diagnose oder Behandlung** dar. Die Blutdruck-Einordnung orientiert sich an allgemeinen ESC/ESH-Leitlinien für Erwachsene. Bitte konsultieren Sie bei Fragen, Unklarheiten, Symptomen oder dem Verdacht auf eine Erkrankung stets eine Ärztin oder einen Arzt.

## Lizenz

Copyright © 2026 Steffen Sindzinski

Dieses Projekt steht unter der **GNU Affero General Public License v3.0 or later** (`AGPL-3.0-or-later`) – Details siehe [LICENSE](LICENSE). Hinweise zu genutzten Drittanbieter-Bibliotheken (Apache 2.0) finden sich in [NOTICE](NOTICE). Kontakt & Impressum: [IMPRINT.de.md](IMPRINT.de.md).
