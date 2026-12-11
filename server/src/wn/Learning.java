package wn;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lernspeicher je Gebiet (ca. 25 x 25 km) und Vorlaufzeit (kurz / mittel / lang):
 * mittlerer Fehler der eigenen Hochrechnung und der DWD-Vorhersage, Trefferquote "Regen ja/nein".
 */
public final class Learning {
    private final Path file;
    private final Map<String, double[]> stats = new LinkedHashMap<>(); // key cell#bucket -> [errOwn, errDwd, hits, n]
    public volatile long samples;

    public Learning(Path file) { this.file = file; load(); }

    public synchronized void record(String cell, int bucket, float own, float dwd, float obs) {
        double[] s = stats.computeIfAbsent(cell + "#" + bucket, k -> new double[]{1, 1, 0.8, 0});
        double a = 0.05;
        s[0] = s[0] * (1 - a) + Math.abs(own - obs) * a;
        s[1] = s[1] * (1 - a) + Math.abs(dwd - obs) * a;
        boolean hit = ((own + dwd) / 2 >= 0.2f) == (obs >= 0.2f);
        s[2] = s[2] * (1 - a) + (hit ? 1 : 0) * a;
        s[3]++;
        samples++;
    }

    /** Gewicht der eigenen Hochrechnung (0,2 bis 0,8). Startwert 0,55. */
    public synchronized double ownWeight(String cell, int bucket) {
        double[] s = stats.get(cell + "#" + bucket);
        if (s == null || s[3] < 5) return 0.55;
        double w = s[1] / Math.max(1e-6, s[0] + s[1]);
        return Math.max(0.2, Math.min(0.8, w));
    }

    /** Trefferquote 0..1 für die Sicherheitsangabe. */
    public synchronized double skill(String cell) {
        double sum = 0; int n = 0;
        for (int b = 0; b < 3; b++) { double[] s = stats.get(cell + "#" + b); if (s != null) { sum += s[2]; n++; } }
        return n == 0 ? 0.8 : sum / n;
    }

    public synchronized int cells() { return stats.size(); }

    public synchronized void save() {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            for (Map.Entry<String, double[]> e : stats.entrySet()) {
                double[] s = e.getValue();
                m.put(e.getKey(), java.util.List.of(s[0], s[1], s[2], s[3]));
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.write(m));
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) { }
    }

    private void load() {
        try {
            if (!Files.exists(file)) return;
            Map<String, Object> m = Json.obj(Json.parse(Files.readString(file)));
            for (Map.Entry<String, Object> e : m.entrySet()) {
                java.util.List<Object> l = Json.list(e.getValue());
                if (l.size() == 4) stats.put(e.getKey(), new double[]{Json.num(l.get(0), 1), Json.num(l.get(1), 1), Json.num(l.get(2), .8), Json.num(l.get(3), 0)});
            }
        } catch (Exception ignored) { }
    }
}
