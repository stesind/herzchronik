# ADR-0003: Versioniertes JSON-Backup mit AES-256-GCM und automatischem SAF-Ordner-Backup

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

Für Gerätewechsel, Neuinstallationen oder lokale Datensicherung reicht ein reiner CSV-Export nicht aus: CSV bildet weder Profildaten, Medikation, Erinnerungen noch bekannte BLE-Geräte ab und ist anfällig für Trennzeichen-, Dezimalkomma- und Zeilenumbruch-Probleme. Gleichzeitig sollen Nutzer ihre Backups auf Wunsch sicher in eigene Sync-Ordner (z. B. lokal, Syncthing oder Nextcloud) ablegen können, ohne dass HerzChronik Cloud-SDKs einbindet.

## Entscheidung

1. **Versioniertes JSON-Backup (`BackupCodec`, `schemaVersion = 1`):**
   - Enthält alle Messwerte (exakte Typen, Epoch-ms, Fingerprints) sowie Profil, Medikation (inkl. letztem Checkbox-Zustand), Erinnerungen, App-Einstellungen und bekannte BLE-Geräte.
   - Implementiert über einen eigenen abhängigkeitsfreien RFC-8259-Parser/Serializer (`SimpleJson`), sodass reine JVM-Unit-Tests ohne Android-Mocks laufen.
   - Wiederherstellung dedupliziert sowohl per Fingerprint als auch semantisch (±60 s bei identischem Blutdruck) und erlaubt optionales Übernehmen von Profil/Einstellungen.
2. **Optionale Passwort-Verschlüsselung (`BackupCrypto`):**
   - Schlüsselableitung via `PBKDF2WithHmacSHA256` (210.000 Iterationen, 16-Byte-Salt, 256-Bit-Key) + `AES/GCM/NoPadding` (12-Byte-IV, 128-Bit-Tag) in einem selbsterklärenden JSON-Umschlag (`encrypted: true`).
3. **Automatisches Ordner-Backup via Android SAF (`AutoBackupManager`):**
   - Nutzer wählen einmalig einen Zielordner per `OpenDocumentTree` (persistierbare URI-Berechtigung, Schreiben über `DocumentsContract` ohne Zusatz-Bibliothek).
   - Bei Daten- oder Einstellungsänderungen wird verzögert (2 s Debounce) nach `herzchronik-auto-backup.json` bzw. `herzchronik-auto-backup.enc.json` gesichert.
   - Ein optionales Auto-Backup-Passwort wird lokal verschlüsselt über `AndroidKeyStore` (AES-256-GCM) gespeichert.
4. **CSV-Export bleibt erhalten** als reiner Tabellen-Export für Excel/LibreOffice; der fehleranfällige CSV-Import wurde im Menü durch Backup-Wiederherstellung ersetzt.

## Verworfene Alternativen

- **Roher SQLite-Datenbank-Export (`.db`):** Eng an die Room-Schema-Version gekoppelt und umfasst keine `SharedPreferences` (Profil, Erinnerungen, Geräte).
- **CSV als primäres Backup-Format:** Verlust von Metadaten/Einstellungen und fragile Formatierung.
- **Direkte Nextcloud-/WebDAV-/Google-Drive-SDKs:** Erhöhen Berechtigungen, Abhängigkeiten und Angriffsfläche; Android SAF deckt alle lokalen und externen Provider standardisiert ab.

## Konsequenzen

- **Positiv:** Vollständige, schemaversionierte, optional stark verschlüsselte Backups; automatisches Offline-/Sync-Ordner-Backup ohne Cloud-SDK; volle Kontrolle beim Nutzer.
- **Negativ / Trade-offs:** Bei Verlust des selbst gewählten Verschlüsselungspassworts ist ein verschlüsseltes Backup nicht wiederherstellbar (bewusstes Sicherheitsmerkmal).
