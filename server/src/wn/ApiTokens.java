package wn;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API-Tokens für fremde Geräte (Jarvis, ThinkKira …), erstellt per Konsolenbefehl.
 * Liegen in data/api-tokens.json: bleiben bei Updates und Neustarts erhalten.
 */
final class ApiTokens {
    private final Path file;
    private final Log log;
    /** name -> {token, created, lastUsed, calls} */
    private final Map<String, Map<String, Object>> byName = new LinkedHashMap<>();

    ApiTokens(Path file, Log log) { this.file = file; this.log = log; load(); }

    synchronized String create(String name) {
        byte[] raw = new byte[20];
        new SecureRandom().nextBytes(raw);
        String token = "wn_" + HexFormat.of().formatHex(raw);
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("token", token);
        t.put("created", System.currentTimeMillis());
        t.put("calls", 0);
        byName.put(name, t);
        save();
        return token;
    }

    synchronized boolean remove(String name) { boolean r = byName.remove(name) != null; if (r) save(); return r; }

    /** Name zum Token, oder null. Vergleich in konstanter Zeit. */
    synchronized String check(String token) {
        if (token == null || !token.startsWith("wn_")) return null;
        byte[] in = token.getBytes(StandardCharsets.UTF_8);
        for (Map.Entry<String, Map<String, Object>> e : byName.entrySet()) {
            if (MessageDigest.isEqual(in, String.valueOf(e.getValue().get("token")).getBytes(StandardCharsets.UTF_8))) {
                e.getValue().put("lastUsed", System.currentTimeMillis());
                e.getValue().put("calls", ((Number) e.getValue().getOrDefault("calls", 0)).intValue() + 1);
                return e.getKey();
            }
        }
        return null;
    }

    synchronized List<String[]> list() {
        List<String[]> l = new ArrayList<>();
        byName.forEach((n, t) -> l.add(new String[]{n, String.valueOf(t.get("token")), String.valueOf(t.getOrDefault("calls", 0))}));
        return l;
    }

    synchronized boolean isEmpty() { return byName.isEmpty(); }

    private void load() {
        try {
            if (!Files.exists(file)) return;
            Json.obj(Json.parse(Files.readString(file))).forEach((k, v) -> byName.put(k, new LinkedHashMap<>(Json.obj(v))));
        } catch (Exception e) { log.info("[Fehler] api-tokens.json nicht lesbar: " + e.getMessage()); }
    }

    synchronized void save() {
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.write(byName));
            try { Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------")); } catch (Exception ignored) { }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) { log.limited("api-tokens", "[Fehler] api-tokens.json nicht speicherbar: " + e.getMessage()); }
    }
}
