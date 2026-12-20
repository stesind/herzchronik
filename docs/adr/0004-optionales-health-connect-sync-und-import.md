# ADR-0004: Optionale bidirektionale Android-Health-Connect-Integration

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

Nutzer möchten ihre Blutdruck-, Puls- und Gewichtsdaten häufig mit anderen Fitness-/Gesundheits-Apps (z. B. Samsung Health, Google Fit) austauschen oder bestehende Historien beim Wechsel auf HerzChronik übernehmen. Gleichzeitig muss HerzChronik für datenschutzbewusste bzw. Google-freie Geräte (z. B. GrapheneOS / LineageOS ohne Play Services) vollständig ohne Health Connect funktionieren.

## Entscheidung

1. **Streng optional & granular schaltbar (`HealthConnectSync`):**
   - Schreib-Synchronisation ist für Blutdruck (`WRITE_BLOOD_PRESSURE`), Puls (`WRITE_HEART_RATE`) und Gewicht (`WRITE_WEIGHT`) einzeln aktivierbar.
   - Jede Messung verwendet stabile `clientRecordId`s (`herzchronik-bp-<id>`, `herzchronik-hr-<id>`, `herzchronik-wt-<id>`) und `updatedAt` als `clientRecordVersion`, sodass spätere Zeit-/Gewichtsänderungen bestehende Einträge aktualisieren und Löschungen sie auch aus Health Connect entfernen.
2. **On-Demand-Import aus allen verbundenen Apps:**
   - Lese-Berechtigungen (`READ_BLOOD_PRESSURE`, `READ_HEART_RATE`, `READ_WEIGHT`, optional `READ_HEALTH_DATA_HISTORY` bei Feature-Verfügbarkeit) werden **erst** angefordert, wenn der Nutzer aktiv *Aus Health Connect importieren* startet – bestehende Schreib-Setups bleiben davon unberührt.
   - Zeitnahe Puls- (±5 Min.) und Gewichtswerte (±12 Std.) werden den Blutdruckmessungen über `HealthConnectImportMapper` zugeordnet; Duplikate werden per `hc:<recordId>`-Fingerprint und Zeit-/Wertevergleich herausgefiltert.
   - Die Quell-App (`metadata.dataOrigin.packageName`) wird über `HealthConnectOriginLabels` (PackageManager + kuratierte Zuordnung gängiger Gesundheits-Apps wie Samsung Health / Samsung Health Monitor) aufgelöst – bewusst **ohne** `QUERY_ALL_PACKAGES`.

## Verworfene Alternativen

- **Automatischer Hintergrund-Import aus Health Connect:** Erfordert dauerhafte Lese-Berechtigungen und birgt Risiko unerwarteter Fremddaten-Vermischung.
- **`QUERY_ALL_PACKAGES` zur App-Namen-Auflösung:** Unnötig weitreichende Berechtigung, problematisch für Datenschutz und Store-Richtlinien.

## Konsequenzen

- **Positiv:** Nahtloser Datenaustausch mit dem Android-Gesundheitsökosystem ohne Duplikate; 100 % nutzbar auf Geräten ohne Health Connect; transparente Datenschutzerklärung (`PRIVACY.md` / `PRIVACY.de.md`).
- **Negativ / Trade-offs:** Auf Android 9–13 ist Health Connect nur als separate App über den Play Store verfügbar; erst ab Android 14 ist es Teil des Systems.
