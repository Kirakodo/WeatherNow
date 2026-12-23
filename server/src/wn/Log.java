package wn;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Konsole für AMP. Grundsatz: nur schreiben, was neu ist.
 * Störungen erscheinen einmal, wenn sie länger als 5 Minuten dauern, und einmal, wenn sie vorbei sind.
 * Kurze Aussetzer werden nur gezählt (Stunden-Zeile). Alles Weitere gibt es mit "Konsolen-Ausgabe: Fehlersuche".
 */
public final class Log {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    static final long SHOW_AFTER = 5 * 60_000L, REPEAT_AFTER = 60 * 60_000L;

    private static final class Outage { long since; boolean shown; String reason; }
    /** Immer UTF-8, auch wenn AMP ohne Sprach-Einstellung startet (sonst werden Umlaute zu '?'). */
    private final PrintStream out;
    private final boolean debug;
    private final Map<String, Outage> outages = new LinkedHashMap<>();
    private final Map<String, Integer> shortOutages = new LinkedHashMap<>();
    private final Map<String, long[]> repeated = new HashMap<>(); // key -> [zuletzt gezeigt, seither unterdrückt]

    public Log(String level) { this(level, new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8)); }
    Log(String level, PrintStream out) { debug = "debug".equalsIgnoreCase(level); this.out = out; }

    /** Einige Zeilen wertet AMP per Regex aus (bereit, Gerät verbunden/getrennt, Anfrage): Wortlaut passt zu weathernow.kvp. */
    public synchronized void info(String s) { out.println(s); }
    public void debug(String s) { if (debug) info("[Fehlersuche] " + s); }

    /** Block mit Überschrift; Zeilen als {Name, Wert}. */
    public synchronized void block(String title, Iterable<String[]> rows) {
        String head = "──── " + title + " ";
        out.println(head + "─".repeat(Math.max(4, 60 - head.length())));
        for (String[] r : rows) if (r[0].isEmpty()) out.println(); else out.println("  " + (r[0] + " ".repeat(16)).substring(0, Math.max(16, r[0].length() + 1)) + r[1]);
        out.println("─".repeat(60));
    }

    public void problem(String source, String reason) { problem(source, reason, System.currentTimeMillis()); }
    public void ok(String source) { ok(source, System.currentTimeMillis()); }

    synchronized void problem(String source, String reason, long now) {
        debug(source + ": " + reason);
        Outage o = outages.computeIfAbsent(source, k -> { Outage n = new Outage(); n.since = now; return n; });
        o.reason = reason;
        if (!o.shown && now - o.since >= SHOW_AFTER) {
            o.shown = true;
            info("[Störung] " + source + " seit " + HM.format(Instant.ofEpochMilli(o.since)) + " Uhr gestört (" + reason + "). Neuer Versuch läuft automatisch.");
        }
    }

    synchronized void ok(String source, long now) {
        Outage o = outages.remove(source);
        if (o == null) return;
        if (o.shown) info("[Störung] " + source + " geht wieder (Ausfall " + duration(now - o.since) + ").");
        else shortOutages.merge(source, 1, Integer::sum);
    }

    /** Gleiche Meldung höchstens einmal pro Stunde, danach mit Anzahl der Wiederholungen. */
    public void limited(String key, String s) { limited(key, s, System.currentTimeMillis()); }
    synchronized void limited(String key, String s, long now) {
        long[] r = repeated.get(key);
        if (r != null && now - r[0] < REPEAT_AFTER) { r[1]++; debug(s); return; }
        info(s + (r != null && r[1] > 0 ? " (seit der letzten Meldung noch " + r[1] + "-mal)" : ""));
        if (repeated.size() > 200) repeated.clear();
        repeated.put(key, new long[]{now, 0});
    }

    /** Laufende Störungen für den Statusblock, leer = alles in Ordnung. */
    synchronized String openProblems() {
        StringBuilder b = new StringBuilder();
        outages.forEach((k, o) -> { if (o.shown) b.append(b.length() > 0 ? ", " : "").append(k).append(" (").append(o.reason).append(")"); });
        return b.toString();
    }

    /** Kurze Aussetzer seit dem letzten Aufruf, z. B. "Regenradar 3-mal kurz weg". */
    synchronized String takeShortOutages() {
        StringBuilder b = new StringBuilder();
        shortOutages.forEach((k, n) -> b.append(b.length() > 0 ? ", " : "").append(k).append(" ").append(n).append("-mal kurz weg"));
        shortOutages.clear();
        return b.toString();
    }

    static String duration(long ms) {
        long m = Math.max(1, Math.round(ms / 60_000.0));
        return m < 60 ? m + " Min." : (m / 60) + " Std. " + (m % 60) + " Min.";
    }

    /** Technische Fehler kurz und verständlich. */
    static String reason(Throwable e) {
        if (e instanceof java.net.http.HttpTimeoutException) return "keine Antwort";
        if (e instanceof java.net.ConnectException || e instanceof java.net.UnknownHostException) return "keine Verbindung";
        String m = e.getMessage();
        if (m == null || m.isBlank()) return e.getClass().getSimpleName();
        java.util.regex.Matcher h = java.util.regex.Pattern.compile("HTTP (\\d{3})").matcher(m);
        if (h.find()) return "HTTP-Fehler " + h.group(1);
        return m.length() > 120 ? m.substring(0, 120) + "…" : m;
    }

    /** Fehler, die am angefragten Ort liegen (z. B. keine Station in der Nähe), sind keine Störung der Quelle. */
    void sourceError(String source, Throwable e) {
        String m = String.valueOf(e.getMessage());
        if (m.matches("(?s).*HTTP 4(?!29|0[138])\\d\\d.*")) debug(source + ": " + m);
        else problem(source, reason(e));
    }
}
