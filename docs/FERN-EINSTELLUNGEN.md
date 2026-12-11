# Fern-Einstellungen (unsichtbare Updates)

Die App lädt beim Start und alle 30 Minuten `config/app.json` aus diesem Repo (Branch `main`).
Änderungen daran kommen ohne neue App-Version bei allen Nutzern an.

Was geht:
- `notice`: Hinweis-Banner auf „Jetzt“. Neue `id` = Banner erscheint wieder (auch wenn vorher weggeklickt). Leerer `text` = kein Banner.
- `forecast`: Regen-Schwelle (mm/h), Niesel-Schwelle, Starkregen-Schwelle, Gewicht der Wettermodelle (Start = jetzt, Ende = in 2 Std.), optional `models` als `{ "modell_id": "Name" }`.
- `radar`: Weichzeichnung (0–6) und Farbstufen `[mm/h, Deckkraft, Rot, Grün, Blau]`.

Was nicht geht: neue Funktionen, Bildschirme oder Fehlerbehebungen im Code. Dafür gibt es eine neue Version, die sich in der App mit einem Tipp installiert (Banner „Update verfügbar“).
