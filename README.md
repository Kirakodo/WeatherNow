# WeatherNow

<img src="docs/icon.png" width="96" alt="WeatherNow Logo">

Android-App für minutengenaue Regen- und Schneewarnungen: **Wann beginnt es, wann hört es auf?**

> Status: v0.3.15 – Testversion.

## Download

Neueste APK:
https://github.com/Kirakodo/WeatherNow/releases/latest/download/WeatherNow.apk

## Features

- **Jetzt:** 2-Stunden-Ring, minutengenau: „Regen beginnt in 14 Min“, Beginn / Stärkste / Ende
- **Zeitstrahl:** Balken in 5-Minuten-Schritten + Liste aller Wechsel (trocken, leicht, mäßig, stark)
- **Radar:** eigenes Radarbild aus den DWD-Daten, -30 Min bis +2 Std., Play-Animation, weiche Regenflächen mit Farbverlauf (Leicht/Mittel/Stark), Karte Dunkel / Satellit (mit Straßen) / Hell, Ortsnamen, Zoom bis auf Ortsebene
- **Orte:** Suche mit Adress-Vorschlägen beim Tippen, Favoriten, Glocke = Push pro Ort
- **Push:** „Regen in X Min“ (Vorwarnzeit 5/10/15/30 Min, Countdown), „Regen endet“, Starkregen-Warnung, Regenpause, Tages-Info am Morgen, Ruhezeit, Niesel ignorieren; sieht auch auf der Smartwatch gut aus
- **Live-Status-Icon** in der Statusleiste (Zahl im Ring) und **6 Homescreen-Widgets**, jedes einzeln einstellbar
- **KI auf dem Handy:** eigene Zugbahn-Hochrechnung der Regenzellen, Umgebungsauswertung, lernt über „Regnet es gerade?“
- **Optionaler AMP-Server:** stärkere KI-Vorhersage vom eigenen Server, App läuft auch ohne ([Anleitung](docs/AMP-SERVER.md))
- **Design:** Hell / Dunkel / Automatisch
- Datenquellen: Deutscher Wetterdienst (Radar RV, 1 km, 5 Min, und Wetterstationen) über die Bright-Sky-API, Wettermodelle ICON-D2, HARMONIE-AROME (KNMI, DMI) und AROME (Météo-France) über Open-Meteo

## Installation

1. Auf dem Handy den Download-Link oben öffnen
2. Installation aus unbekannten Quellen erlauben, wenn gefragt
3. App öffnen, Standort und Benachrichtigungen erlauben

Details: [docs/KONZEPT.md](docs/KONZEPT.md) · AMP-Server: [docs/AMP-SERVER.md](docs/AMP-SERVER.md)

## Änderungen

- v0.3.15 (2026-12-11): Update-Hinweis kommt schneller: bei jedem Öffnen der App (höchstens alle 10 Min.) wird nach einer neuen Version gesehen, statt nur alle 3 Stunden.
- v0.3.14 (2026-12-11): Auswahl-Knöpfe (z. B. „Automatisch“) passen die Schrift an, nichts stößt mehr an den Rand. Orte: Zahnrad und Stift wieder rechts.
- v0.3.13 (2026-12-11): Tuya-Wetterstation wieder entfernt (Experten-Menü, Vorhersage); gespeicherte Tuya-Zugangsdaten werden vom Handy gelöscht. Heimat-Adresse/„Zuhause“ bleibt.
- v0.3.12 (2026-12-11): Orte: „Zuhause festlegen“ direkt in der Liste (Adresse suchen) und im Bearbeiten-Modus jeden Ort per Haus-Symbol zu „Zuhause“ machen. AMP-Server: Neustart/Stopp aus AMP gilt nicht mehr als Absturz.
- v0.3.11 (2026-12-11): Standort auch bei geschlossener App wieder möglich (Einstellungen → Hintergrund & Töne → Standort → „Immer zulassen“), damit Warnungen für „Mein Standort“ unterwegs stimmen.
- v0.3.10 (2026-12-11): App-Update robuster: klappt die direkte Installation nicht, öffnet der nächste Tipp den normalen Android-Installer mit der bereits geladenen Datei; Fehler werden mit Grund angezeigt; nach dem Update kommt „WeatherNow aktualisiert“.
- v0.3.9 (2026-12-11): Einstellungen aufgeräumt: Gruppen mit Überschriften (Darstellung, Zuhause, Benachrichtigungen, Tages-Info, Vorhersage, Hintergrund & Töne, App), Unteroptionen nur wenn eingeschaltet. „Zuhause“ erscheint als fester Ort in Orte und im Ort-Wähler (Haus-Symbol). Radar-Seite: Karte schaut nicht mehr unter dem Panel durch, Ort steht im Kopf. Tuya-Regionen brechen sauber um.
- v0.3.8 (2026-12-11): Akku-Ausnahme wieder da (einmalige Frage „Zulassen“), damit Pushes bei geschlossener App zuverlässig kommen. Test, ob Play Protect damit ruhig bleibt.
- v0.3.7 (2026-12-11): Update direkt in der App wie bei Jarvis (laden, prüfen, „Aktualisieren“ tippen). Damit Play Protect nicht anschlägt, ist alles wie bei Jarvis aufgebaut: gleiche Berechtigungen, gleiches Ziel-Android, kein Nachladen von Fern-Einstellungen mehr.
- Server 1.3.1 (2026-12-11): `&format=kira` liefert eine kurze Funkzeile für ThinkKira-Geräte (Wetter-Seite am ThinkKiraGAT).
- Server 1.4.0 (2026-12-11): Radar-API `/api/v1/radar` (DWD-Radar und -Vorhersage um einen Ort) für Jarvis.
- Server 1.3.0 (2026-12-11): Wetter-API für eigene Geräte (Jarvis, ThinkKira): echte DWD-Stationswerte, Tageswerte und Regen-Vorhersage je Ort. Token per AMP-Konsole `apitoken neu NAME`, siehe docs/AMP-SERVER.md.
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
