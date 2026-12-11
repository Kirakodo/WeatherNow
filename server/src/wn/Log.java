package wn;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class Log {
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final boolean debug;
    public Log(String level) { debug = "debug".equalsIgnoreCase(level); }
    /** Zeilen, die AMP per Regex auswertet, ohne Zeitstempel. */
    public synchronized void raw(String s) { System.out.println(s); System.out.flush(); }
    public synchronized void info(String s) { System.out.println(LocalTime.now().format(F) + " " + s); System.out.flush(); }
    public void debug(String s) { if (debug) info("[debug] " + s); }
}
