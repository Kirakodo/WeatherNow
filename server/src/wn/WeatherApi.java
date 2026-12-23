package wn;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Öffentliche Wetter-API für eigene Geräte (Jarvis, ThinkKira …):
 * echte Messwerte der nächsten DWD-Station + minutengenaue Regen-Vorhersage + Tageswerte.
 */
final class WeatherApi {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Europe/Berlin"));
    private final Nowcast nowcast;
    private final Log log;
    private final Map<String, Object[]> cache = new ConcurrentHashMap<>(); // key -> [time, value]

    WeatherApi(Nowcast nowcast, Log log) { this.nowcast = nowcast; this.log = log; }

    private static String get(String url) throws Exception {
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
            .header("User-Agent", "WeatherNow-Server").GET().build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException("HTTP " + r.statusCode() + " von " + URI.create(url).getHost());
        return r.body();
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, long maxAgeMs, java.util.concurrent.Callable<T> f) throws Exception {
        Object[] c = cache.get(key);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < maxAgeMs) return (T) c[1];
        T v = f.call();
        cache.put(key, new Object[]{System.currentTimeMillis(), v});
        if (cache.size() > 500) cache.clear();
        return v;
    }

    /** Ortsname -> [lat, lon, name] (Open-Meteo-Geocoding). */
    double[] geocode(String q, StringBuilder name) throws Exception {
        Map<String, Object> j = cached("geo_" + q.toLowerCase(Locale.ROOT), 86_400_000L, () -> Json.obj(Json.parse(get(
            "https://geocoding-api.open-meteo.com/v1/search?count=1&language=de&name=" + URLEncoder.encode(q, StandardCharsets.UTF_8)))));
        List<Object> res = Json.list(j.get("results"));
        if (res.isEmpty()) throw new IllegalArgumentException("Ort nicht gefunden: " + q);
        Map<String, Object> r = Json.obj(res.get(0));
        name.append(Json.str(r.get("name"), q));
        return new double[]{Json.num(r.get("latitude"), Double.NaN), Json.num(r.get("longitude"), Double.NaN)};
    }

    Map<String, Object> weather(double lat, double lon, String placeName) throws Exception {
        String k = String.format(Locale.ROOT, "%.3f_%.3f", lat, lon);
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> ort = new LinkedHashMap<>();
        ort.put("lat", lat); ort.put("lon", lon);
        if (placeName != null && !placeName.isBlank()) ort.put("name", placeName);
        out.put("ort", ort);
        out.put("zeit", Instant.now().toString());

        // 1) Echte Messwerte: nächste DWD-Station (Bright Sky)
        Map<String, Object> aktuell = new LinkedHashMap<>();
        try {
            Map<String, Object> cw = cached("cw_" + k, 5 * 60_000L, () -> Json.obj(Json.parse(get(String.format(Locale.ROOT,
                "https://api.brightsky.dev/current_weather?lat=%.4f&lon=%.4f&tz=Europe/Berlin", lat, lon)))));
            log.ok("Messwerte");
            Map<String, Object> w = Json.obj(cw.get("weather"));
            putNum(aktuell, "temp", w.get("temperature"));
            putNum(aktuell, "feuchte", w.get("relative_humidity"));
            putNum(aktuell, "wind_kmh", w.get("wind_speed_10"));
            putNum(aktuell, "boeen_kmh", w.get("wind_gust_speed_10"));
            putNum(aktuell, "druck_hpa", w.get("pressure_msl"));
            putNum(aktuell, "niederschlag_10min_mm", w.get("precipitation_10"));
            putNum(aktuell, "bewoelkung_prozent", w.get("cloud_cover"));
            String cond = Json.str(w.get("condition"), "");
            String icon = Json.str(w.get("icon"), "");
            aktuell.put("beschreibung", describe(cond, icon));
            aktuell.put("icon", emoji(cond, icon));
            List<Object> src = Json.list(cw.get("sources"));
            if (!src.isEmpty()) {
                Map<String, Object> s = Json.obj(src.get(0));
                aktuell.put("station", Json.str(s.get("station_name"), "DWD-Station"));
                putNum(aktuell, "station_entfernung_km", Json.num(s.get("distance"), Double.NaN) / 1000.0);
            }
            aktuell.put("gemessen", Json.str(w.get("timestamp"), ""));
        } catch (Exception e) { log.sourceError("Messwerte", e); aktuell.put("fehler", e.getMessage()); }
        out.put("aktuell", aktuell);

        // 2) Tageswerte + gefühlte Temperatur (Open-Meteo, Modell)
        Map<String, Object> heute = new LinkedHashMap<>();
        try {
            Map<String, Object> om = cached("om_" + k, 15 * 60_000L, () -> Json.obj(Json.parse(get(String.format(Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&timezone=Europe%%2FBerlin&forecast_days=1"
                    + "&current=apparent_temperature,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset", lat, lon)))));
            log.ok("Tageswerte");
            Map<String, Object> cur = Json.obj(om.get("current"));
            putNum(aktuell, "gefuehlt", cur.get("apparent_temperature"));
            Map<String, Object> d = Json.obj(om.get("daily"));
            putNum(heute, "min", first(d.get("temperature_2m_min")));
            putNum(heute, "max", first(d.get("temperature_2m_max")));
            putNum(heute, "regenrisiko_prozent", first(d.get("precipitation_probability_max")));
            putNum(heute, "regen_mm", first(d.get("precipitation_sum")));
            Object sr = first(d.get("sunrise")), ss = first(d.get("sunset"));
            if (sr != null) heute.put("sonnenaufgang", String.valueOf(sr).replaceAll(".*T", ""));
            if (ss != null) heute.put("sonnenuntergang", String.valueOf(ss).replaceAll(".*T", ""));
        } catch (Exception e) { log.sourceError("Tageswerte", e); heute.put("fehler", e.getMessage()); }
        out.put("heute", heute);

        // 3) Minutengenaue Regen-Vorhersage (DWD-Radar, eigene KI)
        Map<String, Object> regen = new LinkedHashMap<>();
        boolean inRadar = lat >= 44 && lat <= 57 && lon >= 1 && lon <= 19;
        if (inRadar) {
            try {
                Map<String, Object> f = nowcast.forecast(lat, lon);
                float[] m = (float[]) f.get("minutes");
                double thr = 0.2;
                int start = -1, end = -1; float peak = 0; int peakAt = -1;
                for (int i = 0; i < m.length; i++) {
                    if (m[i] >= thr && start < 0) start = i;
                    if (start >= 0 && end < 0 && i > start && m[i] < thr) end = i;
                    if (m[i] > peak) { peak = m[i]; peakAt = i; }
                }
                boolean now = m.length > 0 && m[0] >= thr;
                boolean snow = Json.str(aktuell.get("beschreibung"), "").contains("Schnee");
                String art = snow ? "Schnee" : "Regen";
                Instant t0 = Instant.ofEpochMilli(((Number) f.get("created")).longValue());
                regen.put("jetzt", now);
                regen.put("art", art);
                regen.put("beginnt_in_min", start < 0 ? null : start);
                regen.put("beginnt_um", start < 0 ? null : HM.format(t0.plusSeconds(start * 60L)));
                regen.put("endet_in_min", start < 0 || end < 0 ? null : end);
                regen.put("endet_um", start < 0 || end < 0 ? null : HM.format(t0.plusSeconds(end * 60L)));
                regen.put("staerkste_mm_h", Math.round(peak * 10) / 10.0);
                regen.put("staerkste_um", peakAt < 0 || peak < thr ? null : HM.format(t0.plusSeconds(peakAt * 60L)));
                regen.put("sicherheit_prozent", f.get("confidence"));
                regen.put("text", now ? (end < 0 ? art + " jetzt, hält mindestens 2 Std. an" : art + " jetzt, endet in " + end + " Min")
                    : start < 0 ? "Kein " + art + " in den nächsten 2 Std." : art + " in " + start + " Min");
                regen.put("minuten_mm_h", m);
            } catch (Exception e) { regen.put("fehler", e.getMessage()); }
        } else regen.put("fehler", "Ort ausserhalb des DWD-Radars");
        out.put("regen", regen);

        // 4) Fertig für Jarvis-Widget (gleiche Feldnamen wie dort)
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("temp", round(aktuell.get("temp")));
        j.put("feel", round(aktuell.get("gefuehlt")));
        j.put("desc", aktuell.getOrDefault("beschreibung", "–"));
        j.put("icon", aktuell.getOrDefault("icon", "·"));
        j.put("wind", round(aktuell.get("wind_kmh")));
        j.put("hum", aktuell.get("feuchte"));
        j.put("max", round(heute.get("max")));
        j.put("min", round(heute.get("min")));
        j.put("rain", heute.get("regenrisiko_prozent"));
        j.put("place", placeName == null ? "" : placeName);
        j.put("nowcast", regen.get("text"));
        out.put("jarvis", j);
        return out;
    }

    /** Eine Zeile für kleine Displays. */
    static String text(Map<String, Object> w) {
        Map<String, Object> a = Json.obj(w.get("aktuell")), r = Json.obj(w.get("regen")), o = Json.obj(w.get("ort"));
        StringBuilder b = new StringBuilder();
        if (o.get("name") != null) b.append(o.get("name")).append(": ");
        if (a.get("temp") instanceof Number) b.append(Math.round(((Number) a.get("temp")).doubleValue())).append("°C");
        if (a.get("beschreibung") != null) b.append(", ").append(a.get("beschreibung"));
        if (r.get("text") != null) b.append(". ").append(r.get("text"));
        return b.toString();
    }

    /**
     * Kurzform für LoRa-Geräte (ThinkKira, passt in ein Funkpaket):
     * W1|zeit|ort|temp|gefuehlt|beschreibung|wind|boeen|feuchte|min|max|regenrisiko|regen_mm|aufgang|untergang|regentext|balken
     * Balken: 24 Zeichen, je 5 Min die stärkste Regenmenge als Stufe 0–9 (0 = trocken).
     */
    static String kira(Map<String, Object> w) {
        Map<String, Object> a = Json.obj(w.get("aktuell")), h = Json.obj(w.get("heute")), r = Json.obj(w.get("regen")), o = Json.obj(w.get("ort"));
        StringBuilder b = new StringBuilder("W1|").append(Instant.now().getEpochSecond());
        f(b, o.get("name"), 20); n(b, a.get("temp")); n(b, a.get("gefuehlt")); f(b, a.get("beschreibung"), 20);
        n(b, a.get("wind_kmh")); n(b, a.get("boeen_kmh")); n(b, a.get("feuchte")); n(b, h.get("min")); n(b, h.get("max"));
        n(b, h.get("regenrisiko_prozent")); f(b, h.get("regen_mm"), 6); f(b, h.get("sonnenaufgang"), 5); f(b, h.get("sonnenuntergang"), 5);
        f(b, r.get("text"), 48);
        b.append('|');
        Object mm = r.get("minuten_mm_h");
        if (mm instanceof float[]) {
            float[] m = (float[]) mm;
            double[] lv = {0.1, 0.3, 0.6, 1, 2, 4, 7, 12, 20};
            for (int i = 0; i < 24; i++) {
                float p = 0;
                for (int k = i * 5; k < i * 5 + 5 && k < m.length; k++) p = Math.max(p, m[k]);
                int s = 0;
                while (s < lv.length && p >= lv[s]) s++;
                b.append((char) ('0' + s));
            }
        }
        return b.toString();
    }
    private static void f(StringBuilder b, Object v, int max) {
        String s = v == null ? "" : String.valueOf(v).replace('|', '/').replace('\n', ' ');
        if (s.length() > max) s = s.substring(0, max);
        b.append('|').append(s);
    }
    private static void n(StringBuilder b, Object v) { b.append('|'); if (v instanceof Number) b.append(Math.round(((Number) v).doubleValue())); }

    private static Object first(Object o) { List<Object> l = Json.list(o); return l.isEmpty() ? null : l.get(0); }
    private static Object round(Object o) { return o instanceof Number ? (Object) Math.round(((Number) o).doubleValue()) : null; }
    private static void putNum(Map<String, Object> m, String k, Object v) {
        if (v instanceof Number && !Double.isNaN(((Number) v).doubleValue())) m.put(k, Math.round(((Number) v).doubleValue() * 10) / 10.0);
    }

    private static String describe(String c, String icon) {
        switch (c) {
            case "rain": return "Regen";
            case "snow": return "Schnee";
            case "sleet": return "Schneeregen";
            case "hail": return "Hagel";
            case "thunderstorm": return "Gewitter";
            case "fog": return "Nebel";
            default:
                switch (icon) {
                    case "clear-day": case "clear-night": return "Klar";
                    case "partly-cloudy-day": case "partly-cloudy-night": return "Teilweise bewölkt";
                    case "cloudy": return "Bedeckt";
                    case "wind": return "Windig";
                    default: return c.equals("dry") ? "Trocken" : "–";
                }
        }
    }

    private static String emoji(String c, String icon) {
        switch (c) {
            case "rain": return "🌧";
            case "snow": return "🌨";
            case "sleet": return "🌨";
            case "hail": case "thunderstorm": return "⛈";
            case "fog": return "🌫";
            default:
                switch (icon) {
                    case "clear-day": return "☀";
                    case "clear-night": return "🌙";
                    case "partly-cloudy-day": case "partly-cloudy-night": return "⛅";
                    case "cloudy": return "☁";
                    default: return "·";
                }
        }
    }
}
