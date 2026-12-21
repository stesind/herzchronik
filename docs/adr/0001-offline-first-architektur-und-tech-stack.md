# ADR-0001: Offline-First-Architektur und minimaler FOSS-Tech-Stack

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

HerzChronik verwaltet sensible medizinische Daten (Blutdruck, Puls, Gewicht, Medikation, Notizen). Viele kommerzielle Blutdruck-Apps erzwingen Nutzerkonten, Cloud-Anbindung oder enthalten Analyse-/Werbe-SDKs. Gleichzeitig soll HerzChronik als schlankes, wartbares Open-Source-Projekt (`AGPL-3.0-or-later`) vollständig lokal funktionieren und F-Droid-konform bleiben.

## Entscheidung

1. **Strikt lokal / Offline-First:** Keine eigenen Server, kein Nutzerkonto, keine Telemetrie, keine Analytics- oder Werbe-SDKs.
2. **Single-Module-Android-App (`:app`)** in Kotlin mit:
   - **UI:** Jetpack Compose + Material 3 (Edge-to-Edge, eigenes Blau-/Teal-Theme + optionales Material You Dynamic Color).
   - **Persistenz:** Room (SQLite, `herzchronik.db`) für Messwerte mit expliziten Schema-Migrationen (`MIGRATION_1_2` bis `MIGRATION_3_4`) sowie `SharedPreferences` für Profil-, Geräte- und App-Einstellungen.
   - **Zustandsverwaltung & Abhängigkeiten:** Schlankes `AndroidViewModel` (`MainViewModel`) + zentraler `Application`-Container (`HerzChronikApp`) mit `StateFlow`/`SharedFlow` und Kotlin Coroutines – bewusst **ohne** DI-Framework (Hilt/Koin) und ohne schwere Drittanbieter-Bibliotheken (PDF-Export, JSON-Codec, Diagramme und Markdown-Viewer sind direkt im Projekt implementiert).
   - **Unterstützte Plattform:** `minSdk 28` (Android 9), `targetSdk 35`, `compileSdk 36`.
3. **Veröffentlichung & Build:** R8-Minifizierung (`isMinifyEnabled = true`, `isShrinkResources = true`), `dependenciesInfo` deaktiviert, zusätzliche lokale R8-Testvariante `localRelease` mit Debug-Signatur.

## Verworfene Alternativen

- **Multi-Module + Hilt/Dagger + Navigation-Library:** Erhöht Build-Zeiten, Boilerplate und Wartungsaufwand ohne praktischen Nutzen bei der überschaubaren App-Größe (~25 Kotlin-Dateien).
- **Cloud-Backend (Firebase / Supabase):** Widerspricht dem Datenschutz-Leitbild („keine Daten verlassen das Gerät ohne ausdrückliche Nutzeraktion“) und bringt proprietäre Abhängigkeiten mit.
- **Externe Chart-/PDF-/JSON-Libraries:** Vergrößern das APK, erhöhen R8-/Lizenz-Aufwand und sind für die konkreten Anforderungen nicht notwendig.

## Konsequenzen

- **Positiv:** Sehr kleines, schnelles APK; 100 % FOSS-Dependencies (nur AndroidX & Kotlin Coroutines); einfache Wartbarkeit und schnelle lokale Builds; vollständige Funktionsfähigkeit ohne Internet.
- **Negativ / Trade-offs:** Diagramm-, PDF- und JSON-Code werden selbst gepflegt (abgesichert durch JVM-Unit-Tests in `app/src/test/`). Bei starkem Funktionswachstum müsste `MainScreen.kt` ggf. weiter in Teil-Composables zerlegt werden.
