package wn;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** WeatherNow-Server für AMP: rechnet die stärkere KI-Vorhersage für die App. */
public final class Main {
    static final String VERSION = "1.4.0";

    private final Log log;
    private final String appKey;
    private final int port, maxFails, lockMinutes;
    private final String publicHost;
    private final Path data;
    private final Nowcast nowcast;
    private final Learning learning;
    private final Updater updater;
    private final ApiTokens apiTokens;
    private final WeatherApi weatherApi;

    /** tokenHash -> {device, name, created, lastSeen} */
    private final Map<String, Map<String, Object>> tokens = new ConcurrentHashMap<>();
    private final Map<String, Boolean> bans = new ConcurrentHashMap<>();
    /** device -> [lastSeenMillis, ip] */
    private final Map<String, Object[]> online = new ConcurrentHashMap<>();
    private final Map<String, int[]> fails = new ConcurrentHashMap<>(); // ip -> [count]
    private final Map<String, Long> lockedUntil = new ConcurrentHashMap<>();
    private String fingerprint = "?";

    public static void main(String[] args) throws Exception { new Main().run(); }

    private Main() {
        log = new Log(env("WN_LOG_LEVEL", "info"));
        appKey = env("WN_APP_KEY", "");
        port = Integer.parseInt(env("WN_PORT", "8780"));
        maxFails = Integer.parseInt(env("WN_MAX_FAILS", "10"));
        lockMinutes = Integer.parseInt(env("WN_LOCK_MINUTES", "15"));
        publicHost = env("WN_PUBLIC_HOST", "");
        data = Path.of(env("WN_DATA", "data"));
        learning = new Learning(data.resolve("learning.json"));
        nowcast = new Nowcast(learning, log);
        apiTokens = new ApiTokens(data.resolve("api-tokens.json"), log);
        weatherApi = new WeatherApi(nowcast);
        Path root = data.toAbsolutePath().getParent();
        updater = new Updater(log, root == null ? Path.of(".") : root, env("WN_REPO_BRANCH", "main"), !"false".equalsIgnoreCase(env("WN_AUTO_UPDATE", "true")));
    }

    private static String env(String k, String def) { String v = System.getenv(k); return v == null || v.isBlank() ? def : v.trim(); }

    private void run() throws Exception {
        log.info("WeatherNow-Server " + VERSION + " startet");
        Files.createDirectories(data);
        if (appKey.length() < 12) {
            log.info("FEHLER: Zugangsschluessel fehlt oder ist kuerzer als 12 Zeichen. Bitte in AMP unter Configuration > WeatherNow eintragen.");
            System.exit(1);
        }
        loadState();

        SSLContext ssl = sslContext();
        HttpsServer server = HttpsServer.create(new InetSocketAddress("0.0.0.0", port), 64);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl));
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        timer.scheduleAtFixedRate(this::sweep, 1, 1, TimeUnit.MINUTES);
        timer.scheduleAtFixedRate(() -> { learning.save(); apiTokens.save(); log.info(statusLine()); }, 10, 10, TimeUnit.MINUTES);
        timer.scheduleWithFixedDelay(() -> { if (updater.check(false)) restartForUpdate(); }, 2, 30, TimeUnit.MINUTES);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            // Notbremse: haengt das Speichern oder die Konsole (AMP liest nicht mehr), wird hart beendet.
            Thread guard = new Thread(() -> { try { Thread.sleep(8000); } catch (InterruptedException ignored) {} Runtime.getRuntime().halt(0); });
            guard.setDaemon(true); guard.start();
            try { server.stop(0); } catch (Throwable ignored) {}   // Port sofort freigeben
            try { learning.save(); } catch (Throwable ignored) {}
            try { saveState(); } catch (Throwable ignored) {}
            try { apiTokens.save(); } catch (Throwable ignored) {}
            log.info("WeatherNow-Server beendet");
        }));
        watchParent();

        urls = addresses();
        log.raw("WeatherNow-Server bereit: " + urls.get(0)[0]);
        printConnectInfo();
        printApiTokens();
        console();
    }

    // ------------------------------------------------------------------ HTTP
    private void handle(HttpExchange ex) {
        String ip = ex.getRemoteAddress().getAddress().getHostAddress();
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (path.equals("/api/status")) { send(ex, 200, Map.of("ok", true, "name", "WeatherNow-Server", "version", VERSION)); return; }
            if (path.equals("/api/login") && method.equals("POST")) { login(ex, ip); return; }
            if (path.startsWith("/api/v1/")) { publicApi(ex, ip, path); return; }
            Map<String, Object> tok = auth(ex);
            if (tok == null) { send(ex, 401, Map.of("error", "unauthorized", "message", "Bitte neu verbinden.")); return; }
            String device = (String) tok.get("device");
            if (bans.containsKey(device)) { send(ex, 403, Map.of("error", "banned", "message", "Dieses Geraet ist gesperrt.")); return; }
            seen(device, ip);
            switch (path) {
                case "/api/forecast": {
                    Map<String, String> q = query(ex.getRequestURI().getRawQuery());
                    double lat = Double.parseDouble(q.getOrDefault("lat", "nan")), lon = Double.parseDouble(q.getOrDefault("lon", "nan"));
                    if (Double.isNaN(lat) || Double.isNaN(lon) || lat < 44 || lat > 57 || lon < 1 || lon > 19) {
                        send(ex, 422, Map.of("error", "range", "message", "Ort ausserhalb des DWD-Radars.")); return;
                    }
                    log.raw(String.format(java.util.Locale.ROOT, "[WeatherNow] Anfrage von %s: Vorhersage %.2f,%.2f", device, lat, lon));
                    long t0 = System.currentTimeMillis();
                    Map<String, Object> res = nowcast.forecast(lat, lon);
                    log.debug("Vorhersage fuer " + device + " in " + (System.currentTimeMillis() - t0) + " ms, Sicherheit " + res.get("confidence") + " %");
                    send(ex, 200, res);
                    return;
                }
                case "/api/logout": {
                    tokens.remove(hashToken(bearer(ex)));
                    saveState();
                    leave(device, "abgemeldet");
                    send(ex, 200, Map.of("ok", true));
                    return;
                }
                default: send(ex, 404, Map.of("error", "not_found"));
            }
        } catch (Exception e) {
            log.info("Fehler bei Anfrage von " + ip + ": " + e.getMessage());
            try { send(ex, 500, Map.of("error", "server", "message", String.valueOf(e.getMessage()))); } catch (Exception ignored) { }
        }
    }

    /** Wetter-API für eigene Geräte (Jarvis, ThinkKira …), Zugang per API-Token aus der Konsole. */
    private void publicApi(HttpExchange ex, String ip, String path) throws Exception {
        Long until = lockedUntil.get(ip);
        if (until != null && until > System.currentTimeMillis()) { send(ex, 429, Map.of("error", "locked", "message", "Zu viele Fehlversuche.")); return; }
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        String tok = bearer(ex);
        if (tok == null) tok = ex.getRequestHeaders().getFirst("X-Api-Key");
        if (tok == null) tok = q.getOrDefault("token", q.get("key"));
        String who = apiTokens.check(tok == null ? null : tok.trim());
        if (who == null) {
            int n = fails.computeIfAbsent(ip, k -> new int[1])[0] += 1;
            if (n >= maxFails) { lockedUntil.put(ip, System.currentTimeMillis() + lockMinutes * 60_000L); fails.remove(ip); log.info("Adresse " + ip + " fuer " + lockMinutes + " Minuten gesperrt (falsche API-Tokens)"); }
            send(ex, 401, Map.of("error", "unauthorized", "message", "API-Token fehlt oder ist falsch. In der AMP-Konsole: apitoken neu NAME"));
            return;
        }
        fails.remove(ip);
        boolean radar = path.equals("/api/v1/radar");
        if (!radar && !path.equals("/api/v1/weather") && !path.equals("/api/v1/wetter")) {
            send(ex, 404, Map.of("error", "not_found", "message", "Nur /api/v1/weather und /api/v1/radar"));
            return;
        }
        double lat = parse(q.get("lat")), lon = parse(q.get("lon"));
        String name = q.getOrDefault("name", "");
        String ort = q.getOrDefault("ort", q.getOrDefault("q", ""));
        if ((Double.isNaN(lat) || Double.isNaN(lon)) && !ort.isBlank()) {
            StringBuilder nb = new StringBuilder();
            try { double[] g = weatherApi.geocode(ort, nb); lat = g[0]; lon = g[1]; if (name.isBlank()) name = nb.toString(); }
            catch (IllegalArgumentException e) { send(ex, 404, Map.of("error", "place", "message", e.getMessage())); return; }
        }
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
            send(ex, 400, Map.of("error", "location", "message", "Bitte lat und lon angeben (oder ort=Name).")); return;
        }
        if (radar) {
            if (lat < 44 || lat > 57 || lon < 1 || lon > 19) { send(ex, 404, Map.of("error", "radar", "message", "Ort ausserhalb des DWD-Radars")); return; }
            log.debug(String.format(java.util.Locale.ROOT, "[API] %s fragt Radar fuer %.3f,%.3f", who, lat, lon));
            send(ex, 200, nowcast.radarFrames(lat, lon));
            return;
        }
        log.debug(String.format(java.util.Locale.ROOT, "[API] %s fragt Wetter fuer %.3f,%.3f", who, lat, lon));
        Map<String, Object> w = weatherApi.weather(lat, lon, name);
        String fmt = q.getOrDefault("format", "");
        if ("text".equalsIgnoreCase(fmt) || "kira".equalsIgnoreCase(fmt)) {
            byte[] b = ("kira".equalsIgnoreCase(fmt) ? WeatherApi.kira(w) : WeatherApi.text(w)).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream o = ex.getResponseBody()) { o.write(b); }
            return;
        }
        send(ex, 200, "jarvis".equalsIgnoreCase(q.get("format")) ? w.get("jarvis") : w);
    }

    private static double parse(String s) {
        try { return s == null ? Double.NaN : Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return Double.NaN; }
    }

    private void printApiTokens() {
        if (apiTokens.isEmpty()) { log.raw("API-Tokens: keine. Neu anlegen mit: apitoken neu NAME   (z. B. apitoken neu jarvis)"); return; }
        log.raw("API-Tokens (fuer Jarvis, ThinkKira usw.):");
        for (String[] t : apiTokens.list()) log.raw("  " + t[0] + ": " + t[1] + "   (" + t[2] + " Abrufe)");
        String base = urls.isEmpty() ? "https://SERVER:" + port : urls.get(0)[0];
        log.raw("  Abruf: " + base + "/api/v1/weather?lat=52.52&lon=13.40  mit Header 'Authorization: Bearer TOKEN' (oder &token=TOKEN)");
        log.raw("  Varianten: &ort=Berlin statt lat/lon, &format=text (eine Zeile), &format=jarvis (Jarvis-Widget-Felder), &format=kira (ThinkKira-Funkzeile)");
    }

    private void login(HttpExchange ex, String ip) throws Exception {
        Long until = lockedUntil.get(ip);
        if (until != null && until > System.currentTimeMillis()) {
            send(ex, 429, Map.of("error", "locked", "message", "Zu viele Fehlversuche. Bitte spaeter erneut."));
            return;
        }
        Map<String, Object> in = Json.obj(Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        String key = Json.str(in.get("key"), "");
        String name = Json.str(in.get("name"), "Handy").replaceAll("[^A-Za-z0-9_-]", "").replaceAll("^$", "Handy");
        if (name.length() > 24) name = name.substring(0, 24);
        if (!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), appKey.getBytes(StandardCharsets.UTF_8))) {
            int n = fails.computeIfAbsent(ip, k -> new int[1])[0] += 1;
            log.info("Falscher Schluessel von " + ip + " (" + n + "/" + maxFails + ")");
            if (n >= maxFails) {
                lockedUntil.put(ip, System.currentTimeMillis() + lockMinutes * 60_000L);
                fails.remove(ip);
                log.info("Adresse " + ip + " fuer " + lockMinutes + " Minuten gesperrt");
            }
            send(ex, 403, Map.of("error", "wrong_key", "message", "Schluessel falsch."));
            return;
        }
        fails.remove(ip);
        if (bans.containsKey(name)) { send(ex, 403, Map.of("error", "banned", "message", "Dieses Geraet ist gesperrt.")); return; }
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        String token = HexFormat.of().formatHex(raw);
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("device", name);
        t.put("created", System.currentTimeMillis());
        tokens.put(hashToken(token), t);
        saveState();
        log.info("Neues Geraet angemeldet: " + name);
        seen(name, ip);
        send(ex, 200, Map.of("token", token, "device", name, "version", VERSION));
    }

    private Map<String, Object> auth(HttpExchange ex) {
        String b = bearer(ex);
        if (b == null || !b.matches("[a-f0-9]{64}")) return null;
        return tokens.get(hashToken(b));
    }

    private static String bearer(HttpExchange ex) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.startsWith("Bearer ") ? h.substring(7).trim() : null;
    }

    private static String hashToken(String t) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(String.valueOf(t).getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new LinkedHashMap<>();
        if (raw == null) return m;
        for (String p : raw.split("&")) {
            int i = p.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(p.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }

    private static void send(HttpExchange ex, int code, Object body) throws Exception {
        byte[] b = Json.write(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream o = ex.getResponseBody()) { o.write(b); }
    }

    // ------------------------------------------------------------------ Spieler (Geräte)
    private void restartForUpdate() {
        learning.save(); saveState();
        log.raw("[Update] Neustart mit neuer Version");
        Runtime.getRuntime().halt(Updater.RESTART_CODE);
    }

    private void seen(String device, String ip) {
        updater.lastRequest = System.currentTimeMillis();
        Object[] prev = online.put(device, new Object[]{System.currentTimeMillis(), ip});
        if (prev == null) log.raw("[WeatherNow] Geraet verbunden: " + device + " (" + ip + ")");
    }

    private void leave(String device, String why) {
        Object[] o = online.remove(device);
        if (o != null) log.raw("[WeatherNow] Geraet getrennt: " + device + " (" + o[1] + ") " + why);
    }

    private void sweep() {
        long cutoff = System.currentTimeMillis() - 20 * 60_000L;
        for (Map.Entry<String, Object[]> e : new ArrayList<>(online.entrySet()))
            if ((Long) e.getValue()[0] < cutoff) leave(e.getKey(), "(keine Anfrage seit 20 Min)");
        nowcast.cleanup();
    }

    private String statusLine() {
        return "Status: " + online.size() + " Geraete verbunden, " + tokens.size() + " angemeldet, " + nowcast.requests + " Anfragen, "
            + nowcast.radarLoads + " Radar-Ladungen, " + learning.samples + " Lernproben in " + learning.cells() + " Gebieten";
    }

    /** Wird das Start-Skript (AMP) beendet oder abgeschossen, beendet sich der Server mit, statt verwaist den Port zu blockieren. */
    private void watchParent() {
        ProcessHandle parent = ProcessHandle.current().parent().orElse(null);
        if (parent == null || parent.pid() <= 1) return;
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                if (!parent.isAlive()) System.exit(0);
            }
        }, "parent-watch");
        t.setDaemon(true); t.start();
    }

    // ------------------------------------------------------------------ Konsole
    private void console() throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            String[] p = line.trim().split("\\s+", 2);
            String cmd = p[0].toLowerCase(), arg = p.length > 1 ? p[1].trim() : "";
            switch (cmd) {
                case "": break;
                case "status": log.info("Version " + VERSION + " | " + statusLine()); log.info("Fingerabdruck: " + fingerprint);
                    log.info("Auto-Update: " + (updater.enabled ? "an" : "aus") + ", installiert: " + (updater.installed().isEmpty() ? "?" : updater.installed().substring(0, 7))); break;
                case "update": new Thread(() -> { if (updater.check(true)) restartForUpdate(); }).start(); break;
                case "adressen": case "verbinden": case "info": printConnectInfo(); break;
                case "geraete": case "spieler":
                    if (online.isEmpty()) log.info("Keine Geraete verbunden");
                    online.forEach((d, o) -> log.info("  " + d + " (" + o[1] + ")"));
                    break;
                case "kick": leave(arg, "(gekickt)"); break;
                case "ban":
                    if (arg.isEmpty()) { log.info("ban NAME"); break; }
                    bans.put(arg, true);
                    tokens.values().removeIf(t -> arg.equals(t.get("device")));
                    saveState(); leave(arg, "(gebannt)"); log.info(arg + " ist gesperrt");
                    break;
                case "entbannen": case "unban": bans.remove(arg); saveState(); log.info(arg + " ist wieder erlaubt"); break;
                case "apitoken": case "apitokens": case "tokens": {
                    String[] a = arg.split("\\s+", 2);
                    String sub = a[0].toLowerCase(), nm = a.length > 1 ? a[1].trim().replaceAll("[^A-Za-z0-9_-]", "") : "";
                    if (sub.equals("neu") || sub.equals("new")) {
                        if (nm.isEmpty()) { log.info("apitoken neu NAME   (Name nur Buchstaben/Zahlen, z. B. jarvis)"); break; }
                        String t = apiTokens.create(nm);
                        log.raw("[API] Neues Token fuer " + nm + ": " + t);
                        log.raw("[API] Bleibt gespeichert (auch nach Update/Neustart). Loeschen: apitoken loeschen " + nm);
                    } else if (sub.equals("loeschen") || sub.equals("löschen") || sub.equals("delete")) {
                        log.info(apiTokens.remove(nm) ? "Token " + nm + " geloescht" : "Kein Token mit Name " + nm);
                    } else printApiTokens();
                    break;
                }
                case "stop": case "exit": log.info("Beende …"); System.exit(0); break;
                case "hilfe": case "help": log.info("Befehle: status, adressen, update, geraete, kick NAME, ban NAME, entbannen NAME, apitokens, apitoken neu NAME, apitoken loeschen NAME, stop"); break;
                default: log.info("Unbekannter Befehl. 'hilfe' zeigt alle Befehle.");
            }
        }
        Thread.currentThread().join();
    }

    // ------------------------------------------------------------------ Speicher, TLS, Adressen
    private void loadState() {
        try {
            Path f = data.resolve("state.json");
            if (!Files.exists(f)) return;
            Map<String, Object> m = Json.obj(Json.parse(Files.readString(f)));
            Json.obj(m.get("tokens")).forEach((k, v) -> tokens.put(k, Json.obj(v)));
            Json.list(m.get("bans")).forEach(b -> bans.put(String.valueOf(b), true));
        } catch (Exception e) { log.info("state.json nicht lesbar: " + e.getMessage()); }
    }

    private synchronized void saveState() {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tokens", new LinkedHashMap<>(tokens));
            m.put("bans", new ArrayList<>(bans.keySet()));
            Path tmp = data.resolve("state.json.tmp");
            Files.writeString(tmp, Json.write(m));
            Files.move(tmp, data.resolve("state.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) { log.info("state.json nicht speicherbar: " + e.getMessage()); }
    }

    private SSLContext sslContext() throws Exception {
        Path p12 = data.resolve("tls/server.p12");
        char[] pw = Files.readString(data.resolve("tls/pass.txt")).trim().toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(p12.toFile())) { ks.load(in, pw); }
        String alias = ks.aliases().nextElement();
        Certificate c = ks.getCertificate(alias);
        byte[] d = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i++) { if (i > 0) sb.append(':'); sb.append(String.format("%02X", d[i])); }
        fingerprint = sb.toString();
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pw);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    private List<String[]> urls = new ArrayList<>();

    /** Wie bei Jarvis: alle Adressen mit Port, Fingerabdruck und was man in der App eintraegt. */
    private void printConnectInfo() {
        log.raw("Erreichbar unter:");
        for (String[] u : urls) log.raw("  " + u[0] + "   (" + u[1] + ")");
        log.raw("Port (AMP): " + port + " TCP  - fuer unterwegs im Router/Firewall freigeben");
        log.raw("Zertifikat-Fingerabdruck SHA-256: " + fingerprint);
        log.raw("So verbindest du die App:");
        log.raw("  1. WeatherNow oeffnen > 5x schnell aufs Zahnrad tippen > Experten-Menue > AMP-Server");
        log.raw("  2. Adresse eintragen: " + urls.get(0)[0] + (urls.size() > 1 ? "  (im WLAN zu Hause geht auch die Heimnetz-Adresse)" : ""));
        log.raw("  3. App-Schluessel eintragen: der aus AMP > Configuration > WeatherNow > App-Schluessel");
        log.raw("  4. 'Verbinden' tippen. Die App zeigt danach 'Zertifikat: " + fingerprint.substring(0, Math.min(23, fingerprint.length())) + "...' - muss hiermit uebereinstimmen.");
        log.raw("Konsole: 'adressen' zeigt diese Infos erneut, 'hilfe' alle Befehle.");
    }

    private static String fetchText(String url) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
            c.setConnectTimeout(4000); c.setReadTimeout(4000);
            c.setRequestProperty("User-Agent", "WeatherNow-Server");
            try (var in = c.getInputStream()) { return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim(); }
        } catch (Exception e) { return ""; }
    }

    /** [url, art]: eigene Adressen, oeffentliche IP (+ DNS-Name), Heimnetz-IPs. */
    private List<String[]> addresses() {
        Map<String, String> a = new LinkedHashMap<>();
        for (String h : publicHost.split(",")) if (!h.isBlank() && !h.startsWith("{{")) a.putIfAbsent("https://" + h.trim() + ":" + port, "eigene Adresse");
        for (String api : new String[]{"https://api.ipify.org", "https://api6.ipify.org"}) {
            String ip = fetchText(api);
            if (ip.isEmpty() || ip.length() > 45 || !ip.matches("[0-9a-fA-F:.]+")) continue;
            try {
                String name = InetAddress.getByName(ip).getCanonicalHostName();
                if (name != null && !name.equals(ip)) a.putIfAbsent("https://" + name + ":" + port, "oeffentlich, Name");
            } catch (Exception ignored) { }
            a.putIfAbsent("https://" + (ip.contains(":") ? "[" + ip + "]" : ip) + ":" + port, ip.contains(":") ? "oeffentlich, IPv6" : "oeffentlich, IPv4");
        }
        try {
            for (var ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (var ad : java.util.Collections.list(ni.getInetAddresses()))
                    if (ad instanceof java.net.Inet4Address && ad.isSiteLocalAddress())
                        a.putIfAbsent("https://" + ad.getHostAddress() + ":" + port, "Heimnetz");
            }
        } catch (Exception ignored) { }
        List<String[]> out = new ArrayList<>();
        a.forEach((k, v) -> out.add(new String[]{k, v}));
        if (out.isEmpty()) out.add(new String[]{"https://SERVER:" + port, "Adresse nicht ermittelbar"});
        return out;
    }
}
