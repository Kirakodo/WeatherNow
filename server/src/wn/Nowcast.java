package wn;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-KI für die Minuten-Vorhersage (stärker als auf dem Handy):
 *  - größerer Ausschnitt (80 x 80 km) und mehrere Messbilder für die Zugbahn
 *  - Zugbahn mit Sub-Pixel-Genauigkeit, gemittelt über die letzten 3 Bildpaare
 *  - Trend: wachsen oder zerfallen die Regenzellen gerade?
 *  - lernt je Gebiet aus dem Vergleich "Vorhersage gegen echte Messung", wem es mehr trauen soll
 */
public final class Nowcast {
    public static final int MINUTES = 121;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    static final class Frame { final Instant t; final float[][] g; Frame(Instant t, float[][] g) { this.t = t; this.g = g; } }
    static final class Radar {
        final List<Frame> frames; final long loaded; final int cy, cx;
        Radar(List<Frame> f, int cy, int cx) { frames = f; this.cy = cy; this.cx = cx; loaded = System.currentTimeMillis(); }
    }
    static final class Pending { final String cell; final long target; final int bucket; final float own, dwd; Pending(String c, long t, int b, float o, float d) { cell = c; target = t; bucket = b; own = o; dwd = d; } }

    private final Map<String, Radar> cache = new ConcurrentHashMap<>();
    private final List<Pending> pending = new ArrayList<>();
    private final Learning learning;
    private final Log log;
    public volatile int requests, radarLoads;

    public Nowcast(Learning learning, Log log) { this.learning = learning; this.log = log; }

    public static String cellOf(double lat, double lon) {
        return String.format(java.util.Locale.ROOT, "%.2f_%.2f", Math.round(lat * 4) / 4.0, Math.round(lon * 4) / 4.0);
    }

    public Map<String, Object> forecast(double lat, double lon) throws Exception {
        requests++;
        String key = String.format(java.util.Locale.ROOT, "%.2f_%.2f", lat, lon);
        Radar r = cache.get(key);
        if (r == null || System.currentTimeMillis() - r.loaded > 4 * 60_000) r = fetch(key, lat, lon);
        Instant now = Instant.now();
        String cell = cellOf(lat, lon);
        learnFrom(r, cell, now);
        return compute(r, now, cell);
    }

    /**
     * Radarbilder um einen Ort für eigene Geräte (Jarvis): DWD-Radar der letzten 35 Min und DWD-Vorhersage bis +2 Std.
     * Je Bild ein Raster (1 km je Feld, Zeilen von Nord nach Süd) als Bytes: Wert = mm/h * 10 (max. 255).
     */
    public Map<String, Object> radarFrames(double lat, double lon) throws Exception {
        String key = String.format(java.util.Locale.ROOT, "%.2f_%.2f", lat, lon);
        Radar r = cache.get(key);
        if (r == null || System.currentTimeMillis() - r.loaded > 4 * 60_000) r = fetch(key, lat, lon);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        int h = r.frames.isEmpty() ? 0 : r.frames.get(0).g.length, w = h == 0 ? 0 : r.frames.get(0).g[0].length;
        out.put("breite", w); out.put("hoehe", h); out.put("km_je_feld", 1);
        out.put("mitte_x", r.cx); out.put("mitte_y", r.cy);
        out.put("einheit", "Byte = mm/h * 10, Zeilen von Nord nach Sued, Spalten von West nach Ost");
        long now = Instant.now().getEpochSecond();
        List<Object> fr = new ArrayList<>();
        for (Frame f : r.frames) {
            byte[] b = new byte[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) b[y * w + x] = (byte) Math.min(255, Math.round(f.g[y][x] * 10));
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("zeit", f.t.getEpochSecond());
            m.put("vorhersage", f.t.getEpochSecond() > now);
            m.put("daten", java.util.Base64.getEncoder().encodeToString(b));
            fr.add(m);
        }
        out.put("bilder", fr);
        return out;
    }

    public void cleanup() {
        long cutoff = System.currentTimeMillis() - 30 * 60_000;
        cache.entrySet().removeIf(e -> e.getValue().loaded < cutoff);
        synchronized (pending) {
            long old = Instant.now().minus(3, ChronoUnit.HOURS).getEpochSecond();
            pending.removeIf(p -> p.target < old);
        }
    }

    public int cacheSize() { return cache.size(); }

    // ------------------------------------------------------------------------------------------
    /** Radar nicht ladbar; ist schon als Störung gemeldet. */
    static final class RadarException extends Exception {
        RadarException(Exception cause) { super(cause.getMessage(), cause); }
    }

    private Radar fetch(String key, double lat, double lon) throws RadarException {
        long t0 = System.currentTimeMillis();
        try {
            Radar r = load(lat, lon);
            cache.put(key, r);
            radarLoads++;
            log.ok("Regenradar");
            log.debug("Radar geladen für " + key + " (" + r.frames.size() + " Bilder, " + (System.currentTimeMillis() - t0) + " ms)");
            return r;
        } catch (Exception e) {
            log.sourceError("Regenradar", e);
            throw new RadarException(e);
        }
    }

    private Radar load(double lat, double lon) throws Exception {
        Instant now = Instant.now();
        String start = now.minus(35, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES).toString();
        String end = now.plus(125, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES).toString();
        String base = System.getenv().getOrDefault("WN_RADAR_URL", "https://api.brightsky.dev/radar");
        // "compressed" (zlib, 2-Byte-Werte) statt "plain": kleiner und von Bright Sky auch bei grossem Ausschnitt angenommen
        String url = base + "?lat=" + fmt(lat) + "&lon=" + fmt(lon) + "&distance=40000&format=compressed"
            + "&date=" + URLEncoder.encode(start, StandardCharsets.UTF_8) + "&last_date=" + URLEncoder.encode(end, StandardCharsets.UTF_8);
        HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(40))
            .header("User-Agent", "WeatherNow-Server").header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            String body = res.body() == null ? "" : res.body().replaceAll("\\s+", " ");
            throw new IllegalStateException("Bright Sky HTTP " + res.statusCode() + (body.isEmpty() ? "" : ": " + body.substring(0, Math.min(200, body.length()))));
        }
        Map<String, Object> json = Json.obj(Json.parse(res.body()));
        List<Object> bb = Json.list(json.get("bbox"));
        if (bb.size() != 4) throw new IllegalStateException("Bright Sky: kein Ausschnitt (bbox) in der Antwort");
        int top = (int) Json.num(bb.get(0), 0), left = (int) Json.num(bb.get(1), 0), bottom = (int) Json.num(bb.get(2), 0), right = (int) Json.num(bb.get(3), 0);
        int h = bottom - top + 1, w = right - left + 1;
        List<Frame> frames = new ArrayList<>();
        for (Object fo : Json.list(json.get("radar"))) {
            Map<String, Object> f = Json.obj(fo);
            Instant t = OffsetDateTime.parse(Json.str(f.get("timestamp"), "")).toInstant();
            Object pv = f.get("precipitation_5");
            float[][] g = new float[h][w];
            if (pv instanceof String) {
                byte[] raw = inflate(java.util.Base64.getDecoder().decode((String) pv));
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int i = 2 * (y * w + x);
                    if (i + 1 >= raw.length) break;
                    int v = (raw[i] & 0xFF) | ((raw[i + 1] & 0xFF) << 8);
                    g[y][x] = v * 0.12f; // 0,01 mm/5 min -> mm/h
                }
            } else {
                List<Object> rows = Json.list(pv);
                for (int y = 0; y < Math.min(h, rows.size()); y++) {
                    List<Object> row = Json.list(rows.get(y));
                    for (int x = 0; x < Math.min(w, row.size()); x++) g[y][x] = (float) (Json.num(row.get(x), 0) * 0.12);
                }
            }
            frames.add(new Frame(t, g));
        }
        frames.sort((a, b) -> a.t.compareTo(b.t));
        int cy = h / 2, cx = w / 2;
        Map<String, Object> pos = Json.obj(json.get("latlon_position"));
        if (pos != null && pos.get("x") != null && pos.get("y") != null) {
            int px = (int) Math.round(Json.num(pos.get("x"), cx)), py = (int) Math.round(Json.num(pos.get("y"), cy));
            if (px >= 0 && px < w && py >= 0 && py < h) { cx = px; cy = py; }
        }
        return new Radar(frames, cy, cx);
    }

    private static String fmt(double v) { return String.format(java.util.Locale.ROOT, "%.4f", v); }

    private static byte[] inflate(byte[] in) throws Exception {
        java.util.zip.Inflater inf = new java.util.zip.Inflater();
        inf.setInput(in);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(in.length * 4);
        byte[] buf = new byte[65536];
        while (!inf.finished()) {
            int n = inf.inflate(buf);
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
            out.write(buf, 0, n);
        }
        inf.end();
        return out.toByteArray();
    }

    private Map<String, Object> compute(Radar r, Instant now, String cell) {
        List<Frame> fr = r.frames;
        List<Frame> obs = new ArrayList<>();
        for (Frame f : fr) if (!f.t.isAfter(now)) obs.add(f);
        if (fr.isEmpty()) throw new IllegalStateException("keine Radardaten");
        int h = fr.get(0).g.length, w = h > 0 ? fr.get(0).g[0].length : 0;
        int cy = r.cy, cx = r.cx;

        // Zugbahn aus bis zu 3 Bildpaaren (neuere zählen mehr)
        double vy = 0, vx = 0, wsum = 0;
        int pairs = 0;
        for (int k = obs.size() - 1; k >= 1 && pairs < 3; k--, pairs++) {
            double[] m = motion(obs.get(k - 1).g, obs.get(k).g);
            if (m == null) continue;
            double wt = 3 - pairs;
            vy += m[0] * wt; vx += m[1] * wt; wsum += wt;
        }
        boolean hasMotion = wsum > 0;
        if (hasMotion) { vy /= wsum; vx /= wsum; }

        // Trend: Gesamtmenge im Ausschnitt jetzt gegen vor 10 Minuten
        double growth = 1;
        if (obs.size() >= 3) {
            double a = sum(obs.get(obs.size() - 3).g), b = sum(obs.get(obs.size() - 1).g);
            if (a > 2 && b > 2) growth = Math.max(0.75, Math.min(1.3, Math.sqrt(b / a)));
        }

        Frame last = obs.isEmpty() ? null : obs.get(obs.size() - 1);
        float[] out = new float[MINUTES];
        float[] own = new float[MINUTES];
        float[] dwd = new float[MINUTES];
        double disagree = 0;
        for (int m = 0; m < MINUTES; m++) {
            Instant t = now.plusSeconds(m * 60L);
            dwd[m] = sampleTime(fr, t, cy, cx);
            if (hasMotion && last != null) {
                double age = Duration.between(last.t, t).getSeconds() / 60.0;
                double sy = cy - vy * age / 5.0, sx = cx - vx * age / 5.0;
                double trend = Math.pow(growth, Math.min(age, 60) / 5.0 * Math.exp(-age / 60.0));
                own[m] = (float) (smooth(last.g, sy, sx) * trend);
                int bucket = bucket(m);
                double wOwn = learning.ownWeight(cell, bucket) * Math.exp(-age / 35.0);
                out[m] = (float) (wOwn * own[m] + (1 - wOwn) * dwd[m]);
                if (m < 60) disagree += Math.abs((own[m] >= 0.2f ? 1 : 0) - (dwd[m] >= 0.2f ? 1 : 0));
            } else {
                own[m] = dwd[m];
                out[m] = dwd[m];
            }
        }

        // Für das Lernen merken: was haben wir für +15/+30/+60 gesagt?
        synchronized (pending) {
            for (int m : new int[]{15, 30, 60}) {
                long target = (now.getEpochSecond() + m * 60L) / 300 * 300;
                pending.add(new Pending(cell, target, bucket(m), own[m], dwd[m]));
            }
            if (pending.size() > 20000) pending.subList(0, pending.size() - 20000).clear();
        }

        int firstEvent = -1;
        for (int m = 0; m < MINUTES; m++) if (out[m] >= 0.2f) { firstEvent = m; break; }
        double conf = 97 - (firstEvent < 0 ? 15 : firstEvent * 0.2) - disagree * 1.2;
        conf *= 0.8 + 0.2 * learning.skill(cell);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("minutes", out);
        res.put("confidence", (int) Math.max(40, Math.min(99, Math.round(conf))));
        res.put("motionKmh", Math.round(Math.hypot(vx, vy) * 12 * 10) / 10.0);
        res.put("growth", Math.round(growth * 100) / 100.0);
        res.put("frames", fr.size());
        res.put("created", now.toEpochMilli());
        res.put("source", "server");
        return res;
    }

    /** Vergleicht frühere Vorhersagen mit den inzwischen gemessenen Radarbildern. */
    private void learnFrom(Radar r, String cell, Instant now) {
        Map<Long, Float> observed = new LinkedHashMap<>();
        for (Frame f : r.frames) {
            if (f.t.isAfter(now) || f.g.length == 0) continue;
            observed.put(f.t.getEpochSecond() / 300 * 300, f.g[r.cy][r.cx]);
        }
        synchronized (pending) {
            Iterator<Pending> it = pending.iterator();
            while (it.hasNext()) {
                Pending p = it.next();
                if (!p.cell.equals(cell)) continue;
                Float obs = observed.get(p.target);
                if (obs == null) continue;
                learning.record(cell, p.bucket, p.own, p.dwd, obs);
                it.remove();
            }
        }
    }

    static int bucket(int m) { return m < 20 ? 0 : (m < 45 ? 1 : 2); }

    private static double sum(float[][] g) { double s = 0; for (float[] row : g) for (float v : row) s += v; return s; }

    private static float sampleTime(List<Frame> fr, Instant t, int cy, int cx) {
        // Zeitstempel = Ende des 5-Minuten-Intervalls -> Mitte 2,5 Min davor
        Frame first = fr.get(0);
        if (!t.isAfter(first.t.minusSeconds(150))) return hood(first.g, cy, cx);
        for (int i = 0; i < fr.size() - 1; i++) {
            Instant a = fr.get(i).t.minusSeconds(150), b = fr.get(i + 1).t.minusSeconds(150);
            if (!t.isBefore(a) && !t.isAfter(b)) {
                double k = Duration.between(a, t).getSeconds() / (double) Math.max(1, Duration.between(a, b).getSeconds());
                return (float) (hood(fr.get(i).g, cy, cx) * (1 - k) + hood(fr.get(i + 1).g, cy, cx) * k);
            }
        }
        return hood(fr.get(fr.size() - 1).g, cy, cx);
    }

    private static float hood(float[][] g, int cy, int cx) {
        double s = 0, ws = 0;
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            int y = cy + dy, x = cx + dx;
            if (y < 0 || y >= g.length || x < 0 || x >= g[0].length) continue;
            double w = (dy == 0 && dx == 0) ? 10 : (dy == 0 || dx == 0 ? 1 : 0.5);
            s += g[y][x] * w; ws += w;
        }
        return ws == 0 ? 0 : (float) (s / ws);
    }

    /** Bilinear, mit leichter Glättung (Mittel aus 5 Punkten). */
    private static float smooth(float[][] g, double y, double x) {
        return (bil(g, y, x) * 2 + bil(g, y - 0.7, x) + bil(g, y + 0.7, x) + bil(g, y, x - 0.7) + bil(g, y, x + 0.7)) / 6f;
    }

    private static float bil(float[][] g, double y, double x) {
        int h = g.length, w = g[0].length;
        double yy = Math.max(0, Math.min(h - 1, y)), xx = Math.max(0, Math.min(w - 1, x));
        int y0 = (int) Math.floor(yy), x0 = (int) Math.floor(xx);
        int y1 = Math.min(y0 + 1, h - 1), x1 = Math.min(x0 + 1, w - 1);
        double fy = yy - y0, fx = xx - x0;
        double top = g[y0][x0] * (1 - fx) + g[y0][x1] * fx;
        double bot = g[y1][x0] * (1 - fx) + g[y1][x1] * fx;
        return (float) (top * (1 - fy) + bot * fy);
    }

    /** Block-Matching mit Sub-Pixel-Verfeinerung. Ergebnis: (dy, dx) Pixel pro 5 Minuten. */
    static double[] motion(float[][] a, float[][] b) {
        int h = Math.min(a.length, b.length), w = h > 0 ? Math.min(a[0].length, b[0].length) : 0;
        int r = 6;
        if (h < 2 * r + 5 || w < 2 * r + 5) return null;
        if (sum(b) < 3) return null;
        double[][] score = new double[2 * r + 1][2 * r + 1];
        double best = Double.MAX_VALUE; int by = 0, bx = 0;
        for (int dy = -r; dy <= r; dy++) for (int dx = -r; dx <= r; dx++) {
            double sse = 0; int n = 0;
            for (int y = r; y < h - r; y++) for (int x = r; x < w - r; x++) {
                double d = b[y][x] - a[y - dy][x - dx];
                sse += d * d; n++;
            }
            double sc = sse / Math.max(1, n) + 0.0004 * (dy * dy + dx * dx);
            score[dy + r][dx + r] = sc;
            if (sc < best) { best = sc; by = dy; bx = dx; }
        }
        double sy = by, sx = bx;
        if (by > -r && by < r) {
            double l = score[by + r - 1][bx + r], c = score[by + r][bx + r], u = score[by + r + 1][bx + r];
            double den = l - 2 * c + u; if (den > 1e-9) sy += 0.5 * (l - u) / den;
        }
        if (bx > -r && bx < r) {
            double l = score[by + r][bx + r - 1], c = score[by + r][bx + r], u = score[by + r][bx + r + 1];
            double den = l - 2 * c + u; if (den > 1e-9) sx += 0.5 * (l - u) / den;
        }
        return new double[]{sy, sx};
    }
}
