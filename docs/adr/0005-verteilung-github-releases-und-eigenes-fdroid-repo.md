# ADR-0005: Distribution über GitHub Releases und eigenes F-Droid-Repository via GitHub Pages

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

HerzChronik soll frei zugänglich, nachvollziehbar gebaut und für Nutzer mit automatischen Updates installierbar sein. Das offizielle F-Droid-Repository (`fdroid/fdroiddata`) verlangt für neue Apps mindestens 6 Monate öffentliche Projekthistorie. Nutzer benötigen dennoch sofort einen vertrauenswürdigen Update-Kanal.

## Entscheidung

1. **Automatisierte signierte GitHub Releases (`.github/workflows/release.yml`):**
   - Jeder Tag-Push `v*` führt Unit-Tests aus, baut das R8-optimierte Release-APK (`:app:assembleRelease`) mit dem in GitHub Secrets hinterlegten Release-Keystore und veröffentlicht APK + SHA-256-Prüfsumme unter GitHub Releases (direkt nutzbar per manuellem Download und **Obtainium**).
2. **Eigenes automatisiertes F-Droid-Repository auf GitHub Pages (`.github/workflows/fdroid-repo.yml`):**
   - Nach jedem erfolgreichen Release-Workflow lädt `Publish F-Droid Repo` alle signierten Release-APKs herunter, übernimmt die deutschen und englischen Fastlane-Metadaten (`fastlane/metadata/android/` inkl. Icon, Feature-Grafiken, Screenshots und Changelogs), erzeugt und signiert den F-Droid-Index mit `fdroidserver` und deployt ihn samt Landingpage (`index.html`, QR-Code, `fdroidrepos://`-Link, SHA-256-Fingerabdruck) auf `https://stesind.github.io/herzchronik/`.
3. **F-Droid-Kompatibilität von Anfang an:**
   - `dependenciesInfo` in `app/build.gradle.kts` deaktiviert (`includeInApk = false`, `includeInBundle = false`).
   - Keine automatische Foojay-/JetBrains-JDK-Toolchain-Sperre (`gradle-daemon-jvm.properties` entfernt), sodass spätere Builds im offiziellen F-Droid-Buildserver (ab ca. 6 Monaten Projekthistorie) direkt möglich sind.

## Verworfene Alternativen

- **Nur manuelle APK-Uploads:** Fehleranfällig und ohne automatische Update-Prüfung für Nutzer.
- **Eigener dauerhaft betriebener F-Droid-Server:** Unnötiger Betriebs- und Wartungsaufwand gegenüber statischem Hosting auf GitHub Pages.
- **Google Play Store als einziger Kanal:** Kostenpflichtig, geschlossenes Ökosystem, 12-Tester/14-Tage-Hürde und schlechter Zugang für Google-freie Android-Nutzer.

## Konsequenzen

- **Positiv:** Einheitliche Entwickler-Signatur über alle Kanäle (GitHub Releases, Obtainium und eigenes F-Droid-Repo sind direkt untereinander updatebar); null Server-Betriebskosten; volle Vorbereitung für eine spätere Aufnahme in das offizielle F-Droid-Repository.
- **Negativ / Trade-offs:** Nutzer müssen das eigene F-Droid-Repository einmalig (per QR-Code oder Ein-Klick-Link) hinzufügen, bis HerzChronik im offiziellen F-Droid-Hauptindex gelistet ist.
