# WeatherNow-Server (AMP) – Anleitung

**Optional.** Die App rechnet alles auf dem Handy und läuft ohne Server.
Ist der Server eingerichtet und erreichbar, holt sich die App zusätzlich seine stärkere KI-Vorhersage und mischt sie mit der eigenen.
Push-Warnungen bleiben immer auf dem Handy. Ist der Server weg, merkt man nur „Nicht erreichbar (rechne auf dem Handy)“ in den Einstellungen.

Was der Server rechnet:
- Zugbahn der Regenzellen aus mehreren Radarbildern (genauer als auf dem Handy).
- Trend: wird der Regen stärker oder schwächer?
- Lernt pro Gegend mit: Er merkt sich seine Vorhersagen für +15/+30/+60 Min. und vergleicht sie später mit dem echten Radar. Was besser traf (eigene Rechnung oder DWD), zählt danach mehr. Gelerntes liegt in `data/learning.json` und bleibt bei Updates erhalten.

## Einmalig einrichten

### 1. Vorlage in AMP holen
1. AMP öffnen (Hauptseite mit den Instanzen).
2. **Configuration** (Zahnrad) → **Instance Deployment**.
3. Bei **Configuration Repositories** → **Add** → `Kirakodo/WeatherNow:main` eintragen.
4. **Fetch** klicken. Danach Browser neu laden (F5).

### 2. Instanz anlegen
1. **Instances** → **Create Instance**.
2. Application: **WeatherNow-Server** wählen.
3. Name z. B. `WeatherNow` → **Create Instance**.

### 3. Einstellen
1. Instanz öffnen → **Configuration** → **WeatherNow**.
2. **App-Schluessel**: einen langen Schlüssel ausdenken (mind. 12 Zeichen) und eintragen. Den brauchst du gleich in der App.
3. Optional **Eigene Adressen**: Domain oder öffentliche IP (z. B. `wetter.example.de`).
4. Port: Standard **8780** (TCP). Im Router/Firewall freigeben, wenn das Handy auch unterwegs verbinden soll.

### 4. Installieren und starten
1. Oben **Update** klicken (lädt Server und ggf. Java 17, dauert 1–2 Minuten).
2. **Start** klicken. In der Konsole steht:
   - ein Statusblock (Zustand, Handys, API-Zugänge, Auto-Update)
   - `WeatherNow-Server bereit: https://…:8780`
   - solange noch kein Handy angemeldet ist: Block **App verbinden** mit allen Adressen, Zertifikat und den Schritten. Der Befehl `adressen` zeigt ihn jederzeit erneut.

### 5. In der App verbinden
1. WeatherNow → **5x schnell auf das Zahnrad tippen** → Experten-Menü → **AMP-Server (optional)**.
2. **Adresse**: z. B. `https://1.2.3.4:8780` (steht in der Konsole).
3. **App-Schlüssel**: den aus Schritt 3.
4. **Verbinden** tippen. Es erscheint „Verbunden“ und die ersten Zeichen des Zertifikats. Die müssen mit dem Fingerabdruck in der Konsole übereinstimmen.

Das Zertifikat ist selbst erstellt. Die App merkt es sich beim Verbinden und vertraut danach nur genau diesem Zertifikat.

## Später
- **Automatisch aktualisieren** (Standard an, Configuration → WeatherNow → System): Der Server sieht alle 30 Min bei GitHub nach, installiert Updates im Hintergrund (wartet auf eine ruhige Minute, höchstens 2 Std.) und startet kurz neu. Konsole: `[Update] …`. Befehl `update` prüft sofort. Einmalig nötig: nach diesem Update in AMP **Fetch** (Configuration → Instance Deployment), dann **Update** und **Start**, damit der Schalter erscheint und der Neustart nach Updates klappt.
- **Neue Version**: in AMP nur **Update**, dann **Start**. Kein erneutes Fetch, Instanz nie neu anlegen. Zertifikat, Anmeldungen und Gelerntes bleiben.
- **Spieler**-Liste in AMP: zeigt verbundene Handys (Name = Handymodell). Rechts auf einen Eintrag → **Kick** (muss sich neu verbinden) oder **Ban** (gesperrt bis `entbannen NAME`).
- **Konsole**: zeigt nur Neues.
  - `[Störung] …` erscheint einmal, wenn eine Quelle länger als 5 Min. ausfällt, und einmal, wenn sie wieder geht. Kürzere Aussetzer werden nur gezählt.
  - `[Letzte Stunde] …` fasst einmal pro Stunde zusammen (nur wenn etwas los war).
  - Gleiche Fehler kommen höchstens einmal pro Stunde.
  - Jede einzelne Anfrage sehen: Configuration → WeatherNow → System → **Konsolen-Ausgabe: Fehlersuche**.
  - Befehle: `status`, `adressen`, `update`, `geräte`, `kick NAME`, `ban NAME`, `entbannen NAME`, `apitokens`, `hilfe`, `stop`.
- Falscher Schlüssel: nach 10 Fehlversuchen wird die Adresse 15 Min. gesperrt (einstellbar).
- Neues Zertifikat erzwingen: Ordner `weathernow/data/tls` löschen, **Update**, **Start**, in der App **Trennen** und neu **Verbinden**.

## Technik
- Code: `server/src/wn/*.java` (Java 17, keine Bibliotheken). `server/install.sh` übersetzt nach `weathernow/build/server.jar`, `server/start.sh` startet.
- AMP-Vorlage: `weathernow.kvp`, `weathernowconfig.json`, `weathernowports.json`, `weathernowupdates.json`, `manifest.json` im Repo-Hauptordner.
- Schnittstelle (HTTPS): `GET /api/status`, `POST /api/login {key,name}` → Token (nur als SHA-256-Hash gespeichert), `GET /api/forecast?lat&lon` (Bearer-Token) → `minutes[121]` in mm/h + `confidence`, `POST /api/logout`.
- Datenquelle: DWD-Radar RV über Bright Sky (wie die App).

## Wetter-API für eigene Geräte (Jarvis, ThinkKira …)

Der Server liefert echte Messwerte (nächste DWD-Station), Tageswerte und die minutengenaue Regen-Vorhersage für jeden Ort.

**Token anlegen** (AMP-Konsole):

```
apitoken neu jarvis
apitoken neu thinkkira
apitokens                 (alle anzeigen)
apitoken loeschen jarvis
```

Tokens liegen in `data/api-tokens.json`, bleiben bei Update und Neustart erhalten. Anzeigen: `apitokens` (beim Start stehen aus Sicherheitsgründen nur die Namen in der Konsole).

**Abruf:**

```
GET https://SERVER:8780/api/v1/weather?lat=52.52&lon=13.40
Authorization: Bearer wn_...
```

- Statt Header geht auch `&token=wn_...` (für kleine Geräte).
- Statt `lat`/`lon` geht `&ort=Berlin`.
- `&format=text` liefert eine Zeile, z. B. `Berlin: 6°C, Bedeckt. Regen in 12 Min`.
- `&format=kira` liefert eine kurze Funkzeile für ThinkKira-Geräte: `W1|zeit|ort|temp|gefühlt|beschreibung|wind|böen|feuchte|min|max|regenrisiko|regen_mm|aufgang|untergang|regentext|balken` (Balken: 24 Zeichen, je 5 Min Regenstufe 0–9).
- `&format=jarvis` liefert nur die Felder des Jarvis-Widgets (`temp, feel, desc, icon, wind, hum, max, min, rain, place, nowcast`).

**Radar:** `GET /api/v1/radar?lat=…&lon=…` (gleiches Token, auch `&ort=`) liefert DWD-Radarbilder um den Ort: die letzten 35 Minuten und die DWD-Vorhersage bis +2 Std., je 5 Minuten. Felder: `breite`, `hoehe` (Raster, 1 km je Feld, Zeilen von Nord nach Süd), `mitte_x`/`mitte_y` (Feld des Ortes), `bilder` (je `zeit` als Unix-Sekunden, `vorhersage`, `daten` = Base64, ein Byte je Feld = mm/h × 10). Jarvis zeigt damit das Radar in der Wetter-Kachel.

**Antwort (JSON):** `ort`, `aktuell` (temp, gefuehlt, feuchte, wind_kmh, boeen_kmh, druck_hpa, beschreibung, icon, station, station_entfernung_km), `heute` (min, max, regenrisiko_prozent, regen_mm, sonnenaufgang, sonnenuntergang), `regen` (jetzt, art, beginnt_in_min/um, endet_in_min/um, staerkste_mm_h, sicherheit_prozent, text, minuten_mm_h[121]), `jarvis`.

Der Server nutzt ein eigenes Zertifikat: Im Gerät entweder den Fingerabdruck aus der Konsole prüfen (empfohlen) oder die Zertifikatsprüfung für diese Adresse abschalten (Python: `verify=False`, ESP32: `setInsecure()`).
