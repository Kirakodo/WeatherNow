package wn;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Selbst-Update im Hintergrund (AMP-Einstellung "Automatisch aktualisieren", Standard an):
 * schaut alle 30 Min bei GitHub, ob sich am Server etwas geaendert hat. Wenn ja und gerade keine
 * Anfrage laeuft (hoechstens 2 Std. warten): neue Dateien laden, mit install.sh uebersetzen, dann neu starten (start.sh startet
 * den Server sofort wieder). Klappt etwas nicht, bleibt die alte Version.
 */
final class Updater {
    static final int RESTART_CODE = 42;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL).build();

    private final Log log;
    private final Path root;      // weathernow/
    private final String branch;
    final boolean enabled;
    volatile long lastRequest = 0;
    private volatile boolean running;
    private long waitingSince = 0;

    Updater(Log log, Path root, String branch, boolean enabled) {
        this.log = log; this.root = root; this.branch = branch; this.enabled = enabled;
    }

    String installed() {
        try { return Files.readString(root.resolve("build/server-version.txt")).trim(); } catch (Exception e) { return ""; }
    }

    /** Letzter Commit, der den Server oder die AMP-Vorlage betrifft. */
    String latest() throws Exception {
        String url = "https://api.github.com/repos/Kirakodo/WeatherNow/commits?sha=" + branch + "&path=server&per_page=1";
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
            .header("User-Agent", "WeatherNow-Server").header("Accept", "application/vnd.github+json").build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IllegalStateException("GitHub HTTP " + r.statusCode());
        Object first = Json.list(Json.parse(r.body())).stream().findFirst().orElse(null);
        return Json.str(Json.obj(first).get("sha"), "");
    }

    /** Prueft und installiert. force = auch wenn gerade Anfragen laufen bzw. Auto-Update aus ist. Gibt true zurueck, wenn neu gestartet werden soll. */
    synchronized boolean check(boolean force) {
        if (running) return false;
        if (!force && !enabled) return false;
        running = true;
        try {
            String want = latest();
            if (want.isEmpty()) throw new IllegalStateException("GitHub-Antwort ohne Stand");
            String have = installed();
            if (want.equals(have)) {
                log.ok("Auto-Update");
                if (force) log.info("[Update] Server ist aktuell (Stand " + want.substring(0, 7) + ").");
                return false;
            }
            long now = System.currentTimeMillis();
            if (waitingSince == 0) waitingSince = now;
            if (!force && now - lastRequest < 3 * 60_000 && now - waitingSince < 2 * 3_600_000L) {
                log.debug("Neue Version da, warte bis keine Anfragen mehr laufen");
                return false;
            }
            log.info("[Update] Neuer Stand " + want.substring(0, 7) + (have.isEmpty() ? "" : " (bisher " + have.substring(0, Math.min(7, have.length())) + ")") + " wird installiert, danach startet der Server kurz neu.");
            install(want);
            Files.writeString(root.resolve("build/server-version.txt"), want);
            return true;
        } catch (Exception e) {
            if (force) log.info("[Update] Hat nicht geklappt, der bisherige Stand läuft weiter: " + Log.reason(e));
            else log.problem("Auto-Update", Log.reason(e));
            return false;
        } finally { running = false; }
    }

    private void install(String sha) throws Exception {
        Path tgz = root.resolve("app.update.tgz"), neu = root.resolve("app.new"), app = root.resolve("app"), old = root.resolve("app.old");
        HttpResponse<Path> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://codeload.github.com/Kirakodo/WeatherNow/tar.gz/" + sha))
            .timeout(Duration.ofMinutes(5)).header("User-Agent", "WeatherNow-Server").build(), HttpResponse.BodyHandlers.ofFile(tgz));
        if (r.statusCode() != 200) throw new IllegalStateException("Download HTTP " + r.statusCode());
        run("rm", "-rf", neu.toString(), old.toString());
        Files.createDirectories(neu);
        run("tar", "-xzf", tgz.toString(), "-C", neu.toString(), "--strip-components=1");
        Files.deleteIfExists(tgz);
        if (!Files.exists(neu.resolve("server/install.sh"))) throw new IllegalStateException("install.sh fehlt im Download");
        Files.move(app, old);
        Files.move(neu, app);
        try {
            run("bash", app.resolve("server/install.sh").toString());
        } catch (Exception e) {
            run("rm", "-rf", app.toString());
            Files.move(old, app);
            throw e;
        }
        run("rm", "-rf", old.toString());
    }

    private void run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true).start();
        try (var in = p.getInputStream()) {
            for (String line : new String(in.readAllBytes()).split("\n")) if (!line.isBlank() && !line.startsWith("Picked up")) log.debug("  " + line);
        }
        if (!p.waitFor(10, TimeUnit.MINUTES)) { p.destroyForcibly(); throw new IllegalStateException(cmd[0] + ": Zeitueberschreitung"); }
        if (p.exitValue() != 0) throw new IllegalStateException(String.join(" ", cmd).replace(root.toString() + "/", "") + " Fehler " + p.exitValue());
    }
}
