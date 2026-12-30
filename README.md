<p align="center">
  <img src="docs/images/banner.jpg" alt="WeatherNow: minutengenaue Regen- und Schneewarnung" width="100%">
</p>

<h1 align="center">WeatherNow</h1>

<p align="center">
  <b>Wann beginnt es, wann hört es auf?</b><br>
  Android-App für minutengenaue Regen- und Schneewarnungen aus DWD-Radar und Wettermodellen.
</p>

<p align="center">
  <a href="#-testversion-holen-google-play"><img src="https://img.shields.io/badge/Google%20Play-Testversion%20holen-2F6BFF?style=for-the-badge&logo=googleplay&logoColor=white" alt="Für die Testversion anmelden"></a>
  <a href="https://github.com/Kirakodo/WeatherNow/releases/latest"><img src="https://img.shields.io/github/v/release/Kirakodo/WeatherNow?style=for-the-badge&label=Version&color=4FD1FF" alt="Neueste Version"></a>
</p>

> **Stand: v0.3.39** – Testversion.

## 📲 Testversion holen (Google Play)

> [!IMPORTANT]
> **WeatherNow gibt es zurzeit nur als Testversion über Google Play.**
> Du brauchst ein **Android-Handy** und ein **Google-Konto (Gmail)**.
> Nutze bei allen 3 Schritten **dasselbe Google-Konto**, mit dem du auch im Play Store angemeldet bist.

### Schritt 1 von 3: Google-Gruppe beitreten

<a href="https://groups.google.com/g/devsven"><img src="https://img.shields.io/badge/Schritt%201-Gruppe%20beitreten-2F6BFF?style=for-the-badge&logo=google&logoColor=white" alt="Schritt 1: Google-Gruppe beitreten"></a>

Knopf antippen → mit deinem Google-Konto anmelden → **„Gruppe beitreten“** antippen → bestätigen.
Erst dadurch bist du als Tester freigeschaltet. Du bekommst keine Werbung und keine Rundmails.

### Schritt 2 von 3: Tester werden

<a href="https://play.google.com/apps/testing/de.kirakodo.weathernow"><img src="https://img.shields.io/badge/Schritt%202-Tester%20werden-4FD1FF?style=for-the-badge&logo=googleplay&logoColor=white" alt="Schritt 2: Tester werden"></a>

Knopf antippen → **„Tester werden“** antippen. Es erscheint „Du bist jetzt Tester“.
Steht dort „App nicht verfügbar“ oder ein Fehler: 5 Minuten warten und Schritt 2 noch mal öffnen.

### Schritt 3 von 3: App installieren

<a href="https://play.google.com/store/apps/details?id=de.kirakodo.weathernow"><img src="https://img.shields.io/badge/Schritt%203-Im%20Play%20Store%20installieren-34A853?style=for-the-badge&logo=googleplay&logoColor=white" alt="Schritt 3: Im Play Store installieren"></a>

Knopf **auf dem Android-Handy** antippen → im Play Store **„Installieren“**.
Der Link funktioniert erst nach Schritt 1 und 2. Vorher zeigt Google „nicht gefunden“, das ist normal.
Danach die App öffnen und **Standort** und **Benachrichtigungen** erlauben.

> [!NOTE]
> Updates kommen automatisch über den Play Store.
> Bitte die App **mindestens 14 Tage installiert lassen**, das verlangt Google für die Freigabe.
> **Klappt etwas nicht?** Meist war ein anderes Google-Konto aktiv oder Schritt 3 wurde auf einem iPhone geöffnet. Schreib ein [Issue](https://github.com/Kirakodo/WeatherNow/issues).

## Einblick

| Jetzt (hell) | Jetzt (dunkel) | Zeitstrahl | Radar |
|:---:|:---:|:---:|:---:|
| <img src="docs/images/jetzt-hell.png" width="200" alt="Startseite hell"> | <img src="docs/images/jetzt-dunkel.png" width="200" alt="Startseite dunkel"> | <img src="docs/images/zeitstrahl.png" width="200" alt="Zeitstrahl"> | <img src="docs/images/radar.jpg" width="200" alt="Radar"> |
| 2-Stunden-Ring, minutengenau | Design Hell / Dunkel / Automatisch | 5-Minuten-Balken und alle Wechsel | -30 Min bis +2 Std., mit Animation |

<sub>Darstellung mit Beispieldaten.</sub>

## Funktionen

**Vorhersage**
- **Jetzt:** 2-Stunden-Ring: „Regen beginnt in 18 Min“, dazu Beginn, Stärkste und Ende
- **Zeitstrahl:** Balken in 5-Minuten-Schritten und Liste aller Wechsel (trocken, leicht, mäßig, stark)
- **Radar:** eigenes Radarbild aus DWD-Daten. Zeit stufenlos ziehen oder abspielen: der Regen gleitet entlang seiner Zugbahn, statt alle 5 Min zu springen. Zeitleiste zeigt die Meldung für den Ort, die messende Wetterstation steht auf der Karte, Karte Dunkel / Satellit / Hell, Regenfarben Blau oder Klassisch, Zoom bis auf Ortsebene
- **Gewitter-Karte (optional):** Gewitter mit Stärke, Zugrichtung und Tempo, Blitze der letzten 15 Min und DWD-Unwetterwarnungen. „Hinfahren“ öffnet die Route zu einem Punkt neben der Zugbahn (Deutschland und Umgebung)
- **Sonne (optional):** „Sonne kommt gegen 13:15 Uhr raus“, ca. ±15 Min genau
- **Deutschland, Österreich, Schweiz:** in jedem Land mit den amtlichen Daten vor Ort
- **KI auf dem Handy:** Zugbahn-Hochrechnung der Regenzellen, Abgleich mehrerer Wetterdienste, lernt über „Regnet es gerade?“

**Orte**
- Suche mit Adress-Vorschlägen beim Tippen, beliebig viele Orte mit eigenem Namen und Adresse, Push pro Ort, ein „Zuhause“ (auch auf der Karte) und „Mein Standort“ (live)
- Glocke = Push pro Ort

**Benachrichtigungen**

<img src="docs/images/push.jpg" width="320" align="right" alt="Push-Benachrichtigungen">

- „Regen in X Min“ mit Countdown (Vorwarnzeit 5 / 10 / 15 / 30 Min)
- „Regen endet“, Starkregen-Warnung, Regenpause
- Gewitter im Umkreis von 25 / 50 / 100 / 200 km (optional, Standard aus)
- „Sonne kommt raus“ (optional, Standard aus)
- Tages-Info am Morgen, Ruhezeit, Niesel ignorieren
- Live-Status-Icon in der Statusleiste (Zahl im Ring)
- Sieht auch auf der Smartwatch gut aus

<br clear="right">

## Widgets

Sechs Homescreen-Widgets, jedes einzeln einstellbar (Ort, Design, Deckkraft, Farbe, Schriftgröße). Ändern: Widget lange drücken.

| Info | Zeitstrahl |
|:---:|:---:|
| <img src="docs/images/widget-info.png" width="360" alt="Widget Info"> | <img src="docs/images/widget-timeline.png" width="360" alt="Widget Zeitstrahl"> |
| **Orte** | **Leiste** |
| <img src="docs/images/widget-places.png" width="360" alt="Widget Orte"> | <img src="docs/images/widget-bar.png" width="360" alt="Widget Leiste"> |
| **Ring** | **Mini** |
| <img src="docs/images/widget-ring.png" width="180" alt="Widget Ring"> | <img src="docs/images/widget-small.png" width="100" alt="Widget Mini"> |

## Datenquellen

- Deutscher Wetterdienst: Radar RV (1 km, alle 5 Min) und Wetterstationen, über die [Bright-Sky-API](https://brightsky.dev)
- DWD-Warnungen (Gewitter, Starkregen, Schnee), über Bright Sky
- Gewitter, Blitzdichte und Unwetterflächen: [DWD-Geowebdienst](https://maps.dwd.de) (NowCastMIX, alle 5 Min)
- Wettermodelle ICON-D2 (DWD), HARMONIE-AROME (KNMI, DMI), AROME (Météo-France), ICON-CH1 (MeteoSwiss), UKV (UK Met Office), MET Nordic, über [Open-Meteo](https://open-meteo.com)
- **Schweiz und Liechtenstein:** Regenradar (1 km, alle 5 Min) und Messstationen von [MeteoSchweiz](https://www.meteoschweiz.admin.ch) (Quelle: MeteoSchweiz, CC BY 4.0), Hochrechnung bis 2 Std. auf dem Handy
- **Österreich:** Nowcast von [GeoSphere Austria](https://data.hub.geosphere.at/dataset/nowcast-v1-15min-1km) (1 km, 15-Minuten-Schritte, CC BY 4.0), in Radar-Reichweite dazu DWD- oder MeteoSchweiz-Radar. Im Osten (z. B. Wien, Graz) gibt es kein freies 5-Minuten-Radar, dort sind Beginn und Ende etwas gröber.
- Das Bild auf der Radar-Seite kommt nur vom DWD und deckt die Süd- und Westschweiz sowie den Osten und Süden Österreichs nicht ab.
- Regenrisiko aus dem ICON-D2-Ensemble (20 Läufe), über Open-Meteo
- Radar-Nowcast von [MET Norway](https://api.met.no) (nur Skandinavien und Umgebung)
- Karte: Esri

## Optionaler AMP-Server

<img src="assets/amp.png" width="48" align="left" alt="AMP">

Die App läuft komplett ohne Server. Wer will, betreibt einen eigenen AMP-Server für eine stärkere KI-Vorhersage und eine Wetter-API für eigene Geräte (Jarvis, ThinkKira).
Anleitung: [docs/AMP-SERVER.md](docs/AMP-SERVER.md) · Konzept: [docs/KONZEPT.md](docs/KONZEPT.md)

<br clear="left">

## Änderungen

- v0.3.39 (2026-12-31): Niesel wird jetzt auch erkannt, wenn der Regenmesser der Wetterstation noch 0 anzeigt, ihr Wettersensor aber schon Regen meldet. Sehr feiner Regen blieb sonst weiter ohne Meldung.
- v0.3.38 (2026-12-30): Leichter Regen und Niesel werden jetzt erkannt: Misst eine Wetterstation in der Nähe Regen und zeigt das Radar ein schwaches Echo, meldet die App Regen statt „Kein Regen“. Radar-Karte neu gestaltet: Beim Ziehen der Zeit gleitet der Regen, statt zu springen. Die Karte zeigt, was gemeldet wird: Niesel am Ort, die Wetterstation und die Meldung in der neuen Zeitleiste. Größere Ortsnamen, Regenfarben Blau oder Klassisch (Knopf oben rechts).
- v0.3.37 (2026-12-28): Regen-Fehler behoben: Die Radar-Karte zeigte den Regen rund 12 km zu weit südlich, er liegt jetzt an der richtigen Stelle. Leichter Regen wird nicht mehr als „trocken“ gemeldet, nur weil eine weit entfernte Wetterstation nichts misst. Schnell ziehende Schauer werden genauer vorausberechnet.
- v0.3.36 (2026-12-28): Neu: Gewitter-Karte. Unter Radar auf „Gewitter“ tippen: Gewitter mit Stärke, Zugrichtung und Tempo, Blitze und DWD-Unwetterwarnungen. „Hinfahren“ öffnet die Route zu einem Punkt neben der Zugbahn. Alles lässt sich wieder ausblenden. Dazu Gewitter-Meldungen für Orte mit Glocke, Umkreis 25 bis 200 km (Einstellungen → Gewitter, Standard aus). Nur Deutschland und Umgebung.
- v0.3.35 (2026-12-28): Neu: Impressum, Datenschutz und Nutzungsbedingungen stehen direkt in der App (Einstellungen → Rechtliches), ohne Browser und ohne Internet.
- v0.3.34 (2026-12-24): Neu: Knopf ↻ im Widget (oben rechts, neben Temperatur und Uhrzeit). Ein Tipp holt Standort und Vorhersage neu, ohne die App zu öffnen. Im Mini-Widget und in sehr klein gezogenen Widgets fehlt der Knopf aus Platzgründen.
- v0.3.33 (2026-12-24): Regen-Prüfung im Hintergrund läuft jetzt zuverlässiger, auch wenn Android die App beendet hat. Nach einem Ortswechsel zeigt das Widget keine alte Adresse mehr an, wenn die neue nicht ermittelt werden kann. Nur GitHub-Version: Hinweis auf der Startseite, wenn der Standort nur bei offener App erlaubt ist. Mit „Immer zulassen“ wandert „Mein Standort“ in Widget und Warnungen auch bei geschlossener App mit.
- v0.3.32 (2026-12-24): Neu: Genaue Regenmeldungen für die Schweiz und Österreich. Schweiz mit dem Regenradar von MeteoSchweiz (alle 5 Min) und Messstationen, Österreich mit der Kurzfrist-Vorhersage von GeoSphere Austria. Bisher blieben Meldungen z. B. in Wien, Graz, Genf oder Lugano oft aus. Das Bild auf der Radar-Seite und die Unwetterwarnungen kommen weiter vom DWD.
- v0.3.31 (2026-12-20): Play-Store-Version wird jetzt automatisch in den geschlossenen Test hochgeladen. App unverändert zu v0.3.30.

<details>
<summary>Ältere Versionen</summary>

- v0.3.30 (2026-12-16): Neue Start-Animation (Radar-Tropfen, Tippen überspringt). Offline-Modus: ohne Internet öffnet die App mit den zuletzt geladenen Daten und zählt weiter (Ring, Zeitstrahl, Orte, Widgets), Hinweis „Offline“, lädt sofort neu, wenn Internet zurück ist; Radar zeigt das letzte Bild. Dazu: Ring „ab HH:MM Uhr“, „120+ Min“ ohne Umbruch, Widgets passen sich ihrer Größe an.
- v0.3.29 (2026-12-12): Play-Store-Version: kleineres App-Bundle (R8) mit Mapping-Datei und Debug-Symbolen, damit Absturzberichte in der Play Console lesbar sind. Die APK hier ist unverändert.
- v0.3.28 (2026-12-12): Neu: Sonnen-Vorhersage (Einstellungen → Sonne, Standard aus). Zeigt, wann die Sonne rauskommt, und meldet es per Push, etwa 15 Min vorher (Wolken-Vorhersage, ca. ±15 Min genau).
- v0.3.27 (2026-12-12): Vorbereitung für Google Play: eigene Play-Version (App-Bundle, ohne eigenen Updater), Datenschutzerklärung, Link „Datenschutz“ in den Einstellungen. Die APK hier bleibt wie bisher.
- v0.3.26 (2026-12-12): Neuerungen aus v0.3.22 wieder drin (ohne Wecker): Push „Regen jetzt“, Ortsname im Push (Antippen öffnet den Ort), alle Orte mit Glocke parallel geprüft, letzte Hintergrund-Prüfung in den Einstellungen, Zuhause nur noch unter Orte, Karte mit Reißzwecken und Haus.
- v0.3.25 (2026-12-12): Wegen Play-Protect-Warnung App-Code zurück auf den Stand von v0.3.21 (plus Updater-Fix aus v0.3.24). Die Neuerungen aus v0.3.22 (Push „Regen jetzt“, Ortsname im Push, Orte auf der Karte) kommen nach dem Test schrittweise wieder.
- v0.3.24 (2026-12-12): App-Update: eine früher geladene, ältere Update-Datei wird nicht mehr erneut installiert, es wird immer die neueste Version geladen.
- v0.3.23 (2026-12-12): Play-Protect-Warnung behoben: der Extra-Wecker für die Regen-Prüfung aus v0.3.22 ist wieder raus. Alles andere aus v0.3.22 bleibt (Push „Regen jetzt“, Ortsname im Push, Orte auf der Karte).
- v0.3.22 (2026-12-11): Regen-Push zuverlässiger: Regnet es beim Prüfen schon, kommt „Regen jetzt“. Push nennt den Ort und öffnet ihn beim Antippen, alle Orte mit Glocke werden parallel geprüft. Einstellungen zeigen die letzte Hintergrund-Prüfung. Zuhause wird nur noch unter Orte festgelegt. Radar-Karte zeigt gespeicherte Orte als Reißzwecke und Zuhause als Haus.
- v0.3.21 (2026-12-11): Push „Update verfügbar“ kommt auch bei geschlossener App schnell: der Hintergrund sieht alle 15 Minuten nach (vorher alle 3 Stunden).
- v0.3.20 (2026-12-11): Widgets: gewählte Farbe gilt sofort und ist in jedem Widget sichtbar (Ring, Ortsname, Kacheln), jetzt 10 Farben zur Auswahl. Neues App-Logo (Radar-Tropfen).
- v0.3.19 (2026-12-11): Update-Hinweis kommt fast sofort: bei jedem Öffnen und alle 2 Minuten, solange die App offen ist (ohne GitHub-API-Limit).
- v0.3.18 (2026-12-11): Orte-Seite überarbeitet: jeder Ort bekommt einen eigenen Namen (z. B. Arbeit, Oma), die gespeicherte Adresse steht in der Liste, Push pro Ort per Glocke. Neuer Ort öffnet „Ort speichern“ (Name, Push, Zuhause); Stift am Ort zum Umbenennen, Zuhause festlegen oder Löschen. Es gibt nur ein Zuhause, ein altes Zuhause bleibt als normaler Ort gespeichert.
- v0.3.17 (2026-12-11): Mehr Regen-Quellen: DWD-Warnungen (Gewitter, Starkregen, Schnee) auf der Startseite, Regenrisiko der nächsten 2 Std. aus 20 ICON-D2-Läufen, zweite Radar-Hochrechnung von MET Norway (Skandinavien) und 3 weitere Modelle (MeteoSwiss, UK Met Office, MET Nordic). Alle Quellen werden gleichzeitig abgefragt.
- v0.3.16 (2026-12-11): App-Update: bricht Android die direkte Installation ab, öffnet sich sofort der normale Android-Installer mit der schon geladenen Datei (kein zweites Tippen, kein Download im Browser).
- v0.3.15 (2026-12-11): Update-Hinweis kommt schneller: bei jedem Öffnen der App (höchstens alle 10 Min.) wird nach einer neuen Version gesehen, statt nur alle 3 Stunden.
- v0.3.14 (2026-12-11): Auswahl-Knöpfe (z. B. „Automatisch“) passen die Schrift an, nichts stößt mehr an den Rand. Orte: Zahnrad und Stift wieder rechts.
- v0.3.13 (2026-12-11): Tuya-Wetterstation wieder entfernt (Experten-Menü, Vorhersage); gespeicherte Tuya-Zugangsdaten werden vom Handy gelöscht. Heimat-Adresse/„Zuhause“ bleibt.

- v0.3.12 (2026-12-11): Orte: „Zuhause festlegen“ direkt in der Liste (Adresse suchen) und im Bearbeiten-Modus jeden Ort per Haus-Symbol zu „Zuhause“ machen. AMP-Server: Neustart/Stopp aus AMP gilt nicht mehr als Absturz.
- v0.3.11 (2026-12-11): Standort auch bei geschlossener App wieder möglich (Einstellungen → Hintergrund & Töne → Standort → „Immer zulassen“), damit Warnungen für „Mein Standort“ unterwegs stimmen.
- v0.3.10 (2026-12-11): App-Update robuster: klappt die direkte Installation nicht, öffnet der nächste Tipp den normalen Android-Installer mit der bereits geladenen Datei; Fehler werden mit Grund angezeigt; nach dem Update kommt „WeatherNow aktualisiert“.
- v0.3.9 (2026-12-11): Einstellungen aufgeräumt: Gruppen mit Überschriften (Darstellung, Zuhause, Benachrichtigungen, Tages-Info, Vorhersage, Hintergrund & Töne, App), Unteroptionen nur wenn eingeschaltet. „Zuhause“ erscheint als fester Ort in Orte und im Ort-Wähler (Haus-Symbol). Radar-Seite: Karte schaut nicht mehr unter dem Panel durch, Ort steht im Kopf. Tuya-Regionen brechen sauber um.
- v0.3.8 (2026-12-11): Akku-Ausnahme wieder da (einmalige Frage „Zulassen“), damit Pushes bei geschlossener App zuverlässig kommen. Test, ob Play Protect damit ruhig bleibt.
- v0.3.7 (2026-12-11): Update direkt in der App wie bei Jarvis (laden, prüfen, „Aktualisieren“ tippen). Damit Play Protect nicht anschlägt, ist alles wie bei Jarvis aufgebaut: gleiche Berechtigungen, gleiches Ziel-Android, kein Nachladen von Fern-Einstellungen mehr.
- v0.3.6 (2026-12-11): Heimat-Adresse in den Einstellungen (mit Adress-Vorschlägen). Eigene Tuya-Wetterstation im Experten-Menü verbinden: Temperatur und Regen der Station fließen am Heimatort (bis 3 km) in die Vorhersage ein.
- v0.3.5 (2026-12-11): Widget-Auswahl zeigt Beispielbilder statt Ladekreis. Radar: kein blauer Schleier mehr, wo kein Regen ist (Störechos unter 0,2 mm/h ausgeblendet), Regen am Rand des Radarbildes weich ausgeblendet statt hart abgeschnitten, Quellen-Hinweis kleiner und ohne Überlappung.
- v0.3.4 (2026-12-11): Play-Protect-Warnung: Ursache war die Installations-Berechtigung des Updaters (v0.3.0 ohne sie = keine Warnung). Jetzt ohne diese Berechtigung: Die App lädt das Update selbst (kein Browser), installiert wird mit einem Tipp auf die Benachrichtigung „WeatherNow-Update“. Hintergrund-Standort und Akku-Ausnahme sind wieder da.
- v0.3.3 (2026-12-11): Play-Protect-Warnung behoben: Berechtigungen „Standort im Hintergrund“ und „Akku-Ausnahme anfragen“ entfernt (zusammen mit dem App-Updater hat Play Protect das als schädlich eingestuft). Hintergrund-Prüfung nutzt den zuletzt bekannten Standort; Akku-Optimierung lässt sich weiter in den Einstellungen ausschalten.
- v0.3.2 (2026-12-11): App-Update wie bei Jarvis: Datei wird erst komplett geladen und geprüft (nur echte, neuere WeatherNow-Version, nur https), dann installiert.
- v0.3.1 (2026-12-11): Update direkt in der App: Banner „Update verfügbar“ oder Push antippen, die App lädt und installiert die neue Version selbst (einmal „Aktualisieren“ bestätigen, ab Android 12 später ohne Nachfrage). Kein Browser, kein Deinstallieren. Neu: Fern-Einstellungen (`config/app.json`) für Hinweise, Regen-Schwellen, Modell-Gewichtung und Radarfarben ohne neue Version, siehe docs/FERN-EINSTELLUNGEN.md.
- v0.3.0 (2026-12-11): Neue Radarkarte: weiche, blaue Regenflächen statt Pixel (dunkler Kern bei starkem Regen), größerer Ausschnitt, Zoom bis auf Ortsebene, Straßen auf der Satellitenkarte, hellere Ortsnamen auf der dunklen Karte, Legende als Farbverlauf, Uhrzeiten unter dem Zeitstrahl, Quellenangabe hinter dem „i“.
- v0.2.9 (2026-12-11): 6 Widgets: Mini (Ring), Ring, Leiste, Info (Beginn/Stärkste/Ende), Zeitstrahl, Orte. Jedes einzeln einstellbar: Ort (auch Live-Standort), Design hell/dunkel/automatisch, Hintergrund-Deckkraft, Farbe, Schriftgröße, Ortsname/Temperatur/Uhrzeit an/aus. Ändern: Widget lange drücken.
- v0.2.8 (2026-12-11): Ort-Wähler: „Mein Standort“ mit LIVE-Kennzeichen und aktueller Adresse, gespeicherte Orte nur noch als einfache Auswahl. Weniger Technik-Angaben für Nutzer (Quellen jetzt im Experten-Menü, kürzere Danke-Meldung).
- v0.2.7 (2026-12-11): Prüft auch bei geschlossener App zuverlässig im Hintergrund (Regen-Push und Update-Hinweis): fragt einmal nach Ausnahme von der Akku-Optimierung, optional Standort „Immer zulassen“. AMP-Server 1.2.0 aktualisiert sich selbst im Hintergrund (Schalter in AMP, Standard an).
- v0.2.6 (2026-12-11): AMP-Server-Einstellung ins versteckte Experten-Menü verschoben (5x schnell aufs Zahnrad tippen).
- v0.2.5 (2026-12-11): Update-Hinweis in der App (Banner auf „Jetzt“, Einstellungen → App-Update) und Push bei neuer Version. Neue Push-Meldungen, einzeln in den Einstellungen schaltbar: Beginn (mit Countdown), Ende, Starkregen-Warnung, Regenpause, Tages-Info am Morgen (6–9 Uhr). Für Smartwatch optimiert (kurzer Titel, Ring-Bild mit Minuten, verschwinden von selbst). Test-Benachrichtigung und eigene Android-Kanäle für Ton/Vibration.
- v0.2.4 (2026-12-11): Ansage vergleicht mehrere Wetterdienste: DWD-Radar + Wettermodelle (DWD ICON-D2, KNMI, DMI, Météo-France über Open-Meteo) + Wetterstation (+ AMP-Server). Nahe Minuten zählt das Radar, weiter weg die Modelle. Schnee/Regen wird aus den Modellen bestimmt (weniger falscher Schnee). Quellen stehen unter der Vorhersage.
- v0.2.3 (2026-12-11): Ortssuche mit Adress-Vorschlägen beim Tippen (auch Straße + Hausnummer, Orte in der Nähe zuerst), schnellerer Ortswechsel, doppelte Orte werden nicht nochmal angelegt, Symbole auf der Orte-Seite links, Ort-Wähler oben auf „Jetzt“ und „Zeitstrahl“ (Liste zum Aufklappen).
- v0.2.2 (2026-12-11): Einstellungen: Text läuft nicht mehr unter die Schalter.
- v0.2.1 (2026-12-11): Karte ohne „API KEY REQUIRED“ (Esri-Kacheln mit Ortsnamen), Niederschlag immer blau wie in der Legende. Server 1.1.0 zeigt Adressen und Verbindungsanleitung in der AMP-Konsole.
- v0.2.0 (2026-12-11): neues Logo „Radar“, optionaler AMP-Server (Einstellungen → AMP-Server; Vorlage für AMP im Repo, Anleitung in docs/AMP-SERVER.md).
- v0.1.1 (2026-12-11): Radar wieder sichtbar (selbst gezeichnet aus DWD-Daten), Kartenstile Dunkel/Satellit/Hell, weniger Fehlalarme (höhere Schwelle, Abgleich mit Wetterstation, kurze Ausreißer raus), eigener Standort-Punkt, App-Logo als PNG.
- v0.1.0 (2026-12-11): Erste Testversion mit allen Seiten, Push, Live-Icon, Widget und Handy-KI.
- 2026-12-11: Konzept und Design-Entwürfe erstellt.

</details>

<details>
<summary>AMP-Server</summary>

- Server 1.3.1 (2026-12-11): `&format=kira` liefert eine kurze Funkzeile für ThinkKira-Geräte (Wetter-Seite am ThinkKiraGAT).
- Server 1.5.0 (2026-12-23): AMP-Konsole aufgeräumt (Statusblock, Störungen nur einmal), Geräteliste in AMP repariert, Auto-Update wartet höchstens 2 Std.
- Server 1.4.0 (2026-12-11): Radar-API `/api/v1/radar` (DWD-Radar und -Vorhersage um einen Ort) für Jarvis.
- Server 1.3.0 (2026-12-11): Wetter-API für eigene Geräte (Jarvis, ThinkKira): echte DWD-Stationswerte, Tageswerte und Regen-Vorhersage je Ort. Token per AMP-Konsole `apitoken neu NAME`, siehe docs/AMP-SERVER.md.

</details>
