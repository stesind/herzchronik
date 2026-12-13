# BP Sync – Medisana-Blutdruck → Health Connect

Android-App (Kotlin, Jetpack Compose), die Messungen eines Medisana-Blutdruckmessgeräts per Bluetooth LE
einliest, in einer eigenen Datenbank (Room/SQLite) speichert, mit **Android Health Connect** synchronisiert
und als **CSV** exportieren kann.

## Funktionen

- **Aktuelle Messung**: Datum und Uhrzeit werden automatisch auf den Empfangszeitpunkt (Handyzeit) gesetzt,
  gespeichert und sofort in Health Connect geschrieben.
- **Historie**: Alle im Gerät gespeicherten Messungen werden eingelesen und zuerst in einer Vorschauliste
  angezeigt. Dort lassen sich
  - Datum/Uhrzeit pro Eintrag ändern (optional: Differenz auf alle anderen Einträge übertragen – ideal,
    wenn die Uhr des Geräts falsch geht),
  - alle Zeiten um ±1 Stunde / ±1 Tag verschieben oder auf „jetzt“ setzen,
  - einzelne Einträge abwählen.
  Erst „Importieren“ speichert und synchronisiert.
- **Doppelimporte** werden verhindert (Gerätezeitstempel + Werte als Fingerprint).
- **Nachträgliche Zeitänderung** gespeicherter Messungen aktualisiert auch den Eintrag in Health Connect
  (stabile `clientRecordId`, kein Duplikat). Löschen entfernt den Eintrag ebenfalls aus Health Connect.
- **Health Connect**: Blutdruck (`BloodPressureRecord`) und optional Puls (`HeartRateRecord`).
- **CSV-Export** (Semikolon, UTF-8 mit BOM, für deutsches Excel/LibreOffice): Speicherort wählbar über den
  Android-Dateidialog.

## Bauen

1. Ordner in **Android Studio** (aktuelle Version) öffnen, Gradle-Sync abwarten.
2. Auf ein echtes Android-Gerät (Android 9+) installieren – BLE geht nicht im Emulator.
   Health Connect ist ab Android 14 Teil des Systems, davor aus dem Play Store zu installieren.
3. Die Versionen in `build.gradle.kts` / `app/build.gradle.kts` ggf. auf die aktuellen Stände anheben.

## Benutzung

1. Messgerät ggf. zuerst in den Android-Bluetooth-Einstellungen koppeln (viele Geräte verlangen das).
2. In der App „Gerät suchen“ → Gerät antippen. „Health Connect → Berechtigungen erteilen“.
3. Modus wählen („Aktuelle Messung“ oder „Historie“), „Verbinden“ tippen, dann Messung durchführen bzw.
   Bluetooth am Gerät aktivieren. Die App muss dabei im Vordergrund geöffnet sein.

## Wichtig: Kompatibilität

Die App nutzt das **standardisierte Bluetooth-Blutdruckprofil** (Service `0x1810`, Characteristic `0x2A35`,
optional Record Access Control Point `0x2A52` für die Historie). Viele Medisana-Modelle (z. B. BU 575 connect)
sprechen dieses Profil. Falls dein Modell ein **proprietäres Protokoll** nutzt, zeigt die App unter dem
Gerätestatus die gefundenen Dienst-UUIDs an – mit diesen lässt sich `BpBleManager`/`BpParser` anpassen.

## Bekannte Grenzen / nächste Schritte

- Kein Hintergrunddienst: Die Verbindung läuft nur, solange die App offen ist. Ein Foreground-Service wäre
  der nächste Ausbau.
- Der Code wurde ohne Android-SDK geschrieben und **nicht kompiliert oder auf einem Gerät getestet**.
  Der Parser hat Unit-Tests (`app/src/test`), die beim ersten Lauf in Android Studio geprüft werden sollten.
- Die Health-Connect-API (`Metadata.activelyRecorded`, Version 1.1.0) kann je nach Bibliotheksstand
  leicht abweichen; Compilerfehler dort sind schnell anzupassen.
