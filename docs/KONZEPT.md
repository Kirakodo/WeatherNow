# WeatherNow – Konzept

Eigene Android-App für **minutengenaue Regen- und Schneewarnungen**. Funktional inspiriert von bekannten Nowcasting-Apps, aber mit eigenem Namen, Logo und Design.

Design-Entwürfe: siehe Canvas „WeatherNow Entwürfe“ (Entwurf A Ring, B Zeitstrahl, C Karte zuerst, Live-Icon/Push/Widget).

## Kernversprechen

„Wann beginnt der Regen, wann hört er auf?“ – auf die Minute genau, für den eigenen Standort und für Favoriten, mit Push-Benachrichtigung.

## Features

### 1. Jetzt-Ansicht (Startbildschirm)
- Standort oben (GPS „Mein Standort“ oder Favorit), Auswahl per Dropdown
- 2-Stunden-Vorschau in 5-Minuten-Schritten (Ring oder Zeitstrahl, je nach gewähltem Entwurf)
- Klare Aussage in der Mitte: „Kein Regen in den nächsten 2 Std.“, „Regen beginnt in 14 Min“, „Regen endet in 8 Min“, „Schnee ab 10:31“
- Uhrzeit Beginn, stärkster Niederschlag, Ende; Intensität (leicht/mäßig/stark) und Menge (mm/h bzw. cm Schnee)
- Unterscheidung Regen / Schnee / Schneeregen per Farbe
- Teilen-Knopf (Screenshot/Text der Vorhersage)

### 2. Push-Benachrichtigungen (wichtigstes Feature)
- Warnung X Minuten vor Beginn (einstellbar: 5/10/15/30 Min)
- Meldung „Regen hat begonnen“ und „Regen endet in X Min“
- Pro Ort an/aus (Glocke in der Favoritenliste)
- Mindest-Intensität einstellbar (z. B. Nieselregen ignorieren)
- Ruhezeiten (z. B. 22–7 Uhr)
- Keine doppelten Meldungen für dasselbe Ereignis

### 3. Live-Status-Icon
- Dynamisches Icon mit Ring und Zahl: „0 mm“ / „Regen in 12 Min“ / „endet in 8 Min“ / „Schnee in 20 Min“
- Optional als dauerhafte Benachrichtigung in der Statusleiste, aktualisiert sich jede Minute
- Dasselbe Motiv im Homescreen-Widget

### 4. Regenradar
- Karte mit Radarbildern, Zeitleiste -30 Min bis +2 Std., Play-Animation
- Kartenebenen: Standard, Satellit, Dunkel
- Zu meinem Standort springen, Legende (Info), Teilen

### 5. Orte / Favoriten
- Suche nach Orten, „Mein Standort“ per GPS
- Favoriten-Liste mit Glocke pro Ort, sortieren und löschen (Bearbeiten-Stift)

### 6. Homescreen-Widget
- Klein: Status-Icon. Mittel: Text + 2-Std.-Balken

### 7. Menü / Einstellungen
- Einstellungen (Push, Einheiten, Design hell/dunkel, Sprache)
- Hilfe, Kontakt/Feedback, Update-Informationen, Datenschutz, Impressum

### 8. KI auf dem Handy (maximale Genauigkeit)
Die DWD-Radarvorhersage bleibt die Basis. Eine KI direkt auf dem Handy verfeinert sie für den genauen Standort:
- **Eigene Radar-Hochrechnung:** die letzten Radarbilder laden und die Zugbahn der Regenzellen per Bewegungsanalyse (Optical Flow) selbst fortschreiben, minütlich statt nur alle 5 Min.
- **Korrektur-Modell (TensorFlow Lite, offline):** lernt aus Vergleich „Vorhersage vs. was wirklich kam“ und korrigiert typische Fehler (z. B. Regen verdunstet, bevor er den Boden erreicht; Zellen, die sich auflösen oder verstärken).
- **Handy-Sensoren:** Luftdruck-Sensor (falls vorhanden) als zusätzliches Signal.
- **Rückmeldung vom Nutzer:** Knopf „Regnet es gerade?“ Ja/Nein, damit lernt das Modell für den eigenen Ort dazu.
- **Ergebnis:** Beginn/Ende auf die Minute, mit Sicherheitsangabe (z. B. „Regen in 12 Min, 85 % sicher“).
- Alles läuft lokal, keine Daten verlassen das Handy.

## App-Aufbau (Screens)

1. Start / Jetzt-Ansicht
2. Regenradar
3. Orte suchen & Favoriten
4. Einstellungen (inkl. Push)
5. Menü: Hilfe, Kontakt, Updates, Datenschutz, Impressum
6. Widget + Status-Benachrichtigung (außerhalb der App)

## Technik (Vorschlag)

- **Datenquelle:** DWD-Radarvorhersage (Produkt RV: 5-Minuten-Schritte, 2 Std. voraus, ca. 1 km Raster), kostenlos über die Bright-Sky-API (`/radar`).
- **Präzision:** Wert für den genauen Standort plus kleine Umgebung auswerten, alle 5 Min neu laden.
- **Push:** kleiner Server (z. B. Firebase Cloud Functions + Firebase Cloud Messaging) prüft alle 5 Min jeden abonnierten Ort und schickt Push nur bei Zustandswechsel.
- **App:** Android, Kotlin + Jetpack Compose. Widget mit Glance.
- **Releases:** GitHub Actions baut bei jedem Release die APK und hängt sie als `WeatherNow.apk` an.
  Download: https://github.com/Kirakodo/WeatherNow/releases/latest/download/WeatherNow.apk
