# ADR-0002: Bluetooth LE Blood Pressure Profile ohne Bonding und mit Offline-Prüftabelle

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

Blutdruckmessgeräte wie Medisana / Transtek (`1490BS`) senden Messwerte über das standardisierte Bluetooth-LE-Blutdruckprofil, oft ohne vorheriges Android-System-Pairing. Außerdem schicken viele Geräte bei einer Verbindung neben der aktuellen Messung auch ältere, offline im Gerät gespeicherte Messungen – teilweise mit verstellter oder fehlender Geräteuhr. Gleichzeitig darf die App sich im Hintergrund niemals ungefragt mit fremden Messgeräten (z. B. von Nachbarn) verbinden.

## Entscheidung

1. **Offizieller BLE-Standard (`BpBleManager` / `BpParser`):** Nutzung des Bluetooth SIG Blood Pressure Profile (Service `0x1810`, Measurement `0x2A35`, optional RACP `0x2A52`) sowie optional Current Time (`0x1805`/`0x2A2B`/`0x2A08`) zum Stellen der Geräteuhr und Battery Service (`0x180F`/`0x2A19`).
2. **Kein erzwungenes Bonding (`createBond()`):** Direkte GATT-Verbindung (`connectGatt(..., autoConnect = false)`), damit Geräte ohne Pairing sofort funktionieren.
3. **Explizite Geräte-Freigabe (`KnownDevices`):** Unbekannte Blutdruckgeräte werden erkannt, aber **nie automatisch verbunden** – Nutzer bestätigen oder ignorieren sie per Benachrichtigung oder Dialog.
4. **Entkoppelte Verarbeitung (`SyncCoordinator` + optionaler `SyncService`):**
   - Ein optionaler Foreground-Service (`connectedDevice`) ermöglicht automatischen Empfang bei geschlossener App (mit Hardware-`ScanFilter` für ausgeschalteten Bildschirm).
   - Die neueste Messung wird direkt mit aktuellem Zeitstempel gespeichert; ältere Offline-Messungen landen in einer Prüftabelle (`pendingOlder`) mit Zeitverschiebung und Auswahl-Checkboxen.
   - Eindeutige Fingerprints (`UNIQUE`-Index in Room) verhindern Doppelimporte.

## Verworfene Alternativen

- **Herstellerspezifische proprietäre GATT-Protokolle (Omron, iHealth, Qardio):** Schlecht dokumentiert, teils verschlüsselt und hoher Pflegeaufwand pro Gerätemodell.
- **Automatisches Verbinden mit jedem `0x1810`-Gerät:** Datenschutz- und Datenintegritätsrisiko in Mehrpersonenhaushalten oder Nachbarschaft.
- **Blindes Importieren aller Offline-Messungen mit Gerätezeit:** Führt bei leerer Batterie / verstellter Geräteuhr zu fehlerhaften Zeitstempeln in Datenbank und Health Connect.

## Konsequenzen

- **Positiv:** Herstellerübergreifende Kompatibilität mit standardkonformen BLE-Messgeräten, keine fremden Daten, verlässliche Zeitstempel, zuverlässiger Hintergrundempfang.
- **Negativ / Trade-offs:** Geräte, die zwingend Bluetooth-Bonding oder ein proprietäres Protokoll verlangen, funktionieren ggf. nicht ohne manuelle Kopplung bzw. zusätzliche Protokoll-Adapter.
