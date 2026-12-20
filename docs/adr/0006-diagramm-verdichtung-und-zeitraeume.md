# ADR-0006: Automatische Diagramm-Verdichtung und Zeitraum-Auswahl

- **Status:** Akzeptiert
- **Datum:** 2026-12-20

## Kontext

Bei täglichen Morgen- und Abendmessungen entstehen über Monate und Jahre hunderte bis tausende Einträge. Werden alle Einzelmessungen unverdichtet auf einer begrenzten Smartphone-Breite gezeichnet, überlappen sich Punkte und Linien, die Trendlinie wird unleserlich und die Zeichen-/Touch-Auswahl verliert an Nutzen. Gleichzeitig sollen bei kurzen Zeiträumen (z. B. 7 Tage) weiterhin alle einzelnen Messwerte sichtbar sein, und Nutzer sollen auch langfristige Verläufe (1 Jahr oder gesamter Zeitraum) klar erkennen können.

## Entscheidung

1. **Fünf Zeitraum-Filter (`ChartRange` in `ChartScreen`):** `7 Tage`, `30 Tage`, `90 Tage`, `1 Jahr` (`365` Tage) und `Alle`.
2. **Automatische zeitbasierte Verdichtung (`ChartAggregator`):**
   - Die Granularität (`ChartGranularity`: `INDIVIDUAL`, `DAILY`, `WEEKLY`, `MONTHLY`, `QUARTERLY`) wird automatisch aus dem gewählten Zeitraum **und** der tatsächlich vorhandenen Zeitspanne der Daten abgeleitet:
     - **7 Tage:** Einzelwerte (ab > 35 Messungen Tagesdurchschnitt).
     - **30 Tage:** Tagesdurchschnitt (max. ~30 Punkte; bei ≤ 14 Tagen & ≤ 35 Messungen Einzelwerte).
     - **90 Tage:** Wochendurchschnitt (ISO-Kalenderwochen, max. ~13 Punkte).
     - **1 Jahr:** Monatsdurchschnitt (max. 12–13 Punkte).
     - **Alle:** dynamisch je nach realer Daten-Spanne – von Einzelwerten (≤ 14 Tage) über Tages-, Wochen- und Monatsdurchschnitt bis zum **Quartalsdurchschnitt** bei > 3 Jahren Daten.
   - **Sanfter Fallback bei kurzen Historien:** Wählt ein Nutzer z. B. *1 Jahr*, hat aber erst Daten aus zwei Wochen, fällt `ChartAggregator` automatisch auf feinere Stufen zurück, statt alles zu einem einzelnen Punkt zusammenzufassen.
3. **Trennung von Verlauf und Kennzahlen:**
   - Sowohl das Blutdruck-/Puls- als auch das Gewichtsdiagramm zeichnen dieselben verdichteten `ChartPoint`-Buckets (gemeinsame Auswahl per `key`), inkl. angepasster X-Achsen-Labels (`dd.MM.` bzw. `MM/yy`), Untertitel zur aktiven Verdichtung und Bucket-Detailanzeige (z. B. `KW 51 · Ø aus 14 Messungen`).
   - Die Statistik-Kacheln (*Ø Blutdruck, Min/Max Sys, Ø Puls, Morgen-/Abend- und 7-Tage-Durchschnitt* via `ReportStats.compute` sowie Gewichts-Min/Max/Ø) rechnen weiterhin exakt über alle **unverdichteten** Roh-Messwerte des gewählten Zeitraums.

## Verworfene Alternativen

- **Unverdichtete Darstellung aller Einzelpunkte:** Unleserlich bei langen Verläufen (> 100 Punkte) und unnötige Zeichenlast auf dem Canvas.
- **Horizontales Scrollen/Zoomen der Einzelpunkte:** Erschwert den schnellen Überblick über langfristige Trends (z. B. Jahresverlauf) und verkompliziert Touch-Interaktion und Achsen-Skalierung.
- **LTTB-/Downsampling einzelner Rohpunkte:** Verwirft Zwischenwerte statt medizinisch aussagekräftiger Durchschnitte zu zeigen und lässt Ausreißer zufällig erscheinen oder verschwinden.

## Konsequenzen

- **Positiv:** Konstant aufgeräumte, lesbare Verlaufsdiagramme unabhängig davon, ob 10 oder 5.000 Messungen gespeichert sind; medizinisch sinnvolle Tages-/Wochen-/Monats-/Quartalsdurchschnitte; exakte Min-/Max- und Morgen-/Abend-Kennzahlen bleiben erhalten; vollständig durch JVM-Unit-Tests (`ChartAggregatorTest`) abgesichert.
- **Negativ / Trade-offs:** Einzelne Ausreißer innerhalb eines Monats oder Quartals sind in der verdichteten Kurve geglättet (bleiben aber über die Min-/Max-Kachel, den 7-Tage-Filter und die Messwertliste jederzeit direkt einsehbar).
