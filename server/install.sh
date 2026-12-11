#!/usr/bin/env bash
# WeatherNow-Server fuer AMP: installiert bzw. aktualisiert alles im Instanz-Ordner.
# Wird von AMP beim "Update" aufgerufen. Braucht kein root.
#
# Ordner (relativ zu weathernow/):
#   app/    dieses Repo (wird bei jedem Update ersetzt)
#   tools/  Java (nur falls auf dem Server keins da ist)
#   build/  uebersetzter Server (server.jar)
#   data/   Zertifikat, Anmeldungen, Gelerntes (bleibt bei Updates erhalten)
set -euo pipefail

R="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$R"
mkdir -p tools data/tls build

echo "[1/4] Java 17"
JAVA_HOME_LOCAL="$R/tools/jdk"
have_jdk() {  # have_jdk <javac>: 0 wenn javac Version >= 17
  local v
  v="$("$1" -version 2>&1 | grep -E '^javac' | grep -oE '[0-9]+' | head -1 || true)"
  [[ -n "$v" && "$v" -ge 17 ]]
}
JAVAC=""
if [[ -x "$JAVA_HOME_LOCAL/bin/javac" ]] && have_jdk "$JAVA_HOME_LOCAL/bin/javac"; then
  JAVAC="$JAVA_HOME_LOCAL/bin/javac"
elif command -v javac >/dev/null 2>&1 && have_jdk "$(command -v javac)"; then
  JAVAC="$(command -v javac)"
else
  case "$(uname -m)" in
    x86_64|amd64) ARCH=x64 ;;
    aarch64|arm64) ARCH=aarch64 ;;
    *) echo "Nicht unterstuetzte CPU: $(uname -m)"; exit 1 ;;
  esac
  echo "  Lade Java 17 (Temurin) ..."
  URL="https://api.adoptium.net/v3/binary/latest/17/ga/linux/${ARCH}/jdk/hotspot/normal/eclipse"
  for n in 1 2 3 4; do
    if wget -qO jdk.tgz "$URL" || curl -fsSL -o jdk.tgz "$URL"; then break; fi
    [[ $n == 4 ]] && { echo "FEHLER: Java konnte nicht geladen werden. Bitte spaeter erneut 'Update' klicken."; exit 1; }
    echo "  Download fehlgeschlagen, neuer Versuch in $((n * 15)) s ..."; sleep $((n * 15))
  done
  rm -rf "$JAVA_HOME_LOCAL" && mkdir -p "$JAVA_HOME_LOCAL"
  tar -xzf jdk.tgz -C "$JAVA_HOME_LOCAL" --strip-components=1 && rm -f jdk.tgz
  JAVAC="$JAVA_HOME_LOCAL/bin/javac"
fi
JBIN="$(dirname "$JAVAC")"
echo "  $("$JBIN/java" -version 2>&1 | head -1)"
echo "$JBIN" > build/java-bin.txt

echo "[2/4] Server uebersetzen"
rm -rf build/classes && mkdir -p build/classes
"$JAVAC" --release 17 -encoding UTF-8 -d build/classes app/server/src/wn/*.java
printf 'Main-Class: wn.Main\n' > build/manifest.txt
"$JBIN/jar" cfm build/server.jar.new build/manifest.txt -C build/classes .
mv -f build/server.jar.new build/server.jar   # atomar: ein laufender Server liest weiter die alte Datei
# installierten Stand merken (fuer das Selbst-Update), leer wenn GitHub nicht antwortet
SHA="$(curl -fsS -m 20 -H 'User-Agent: WeatherNow-Server' "https://api.github.com/repos/Kirakodo/WeatherNow/commits?sha=${WN_REPO_BRANCH:-main}&path=server&per_page=1" 2>/dev/null \
  | grep -m1 -oE '"sha": *"[0-9a-f]{40}"' | grep -oE '[0-9a-f]{40}' || true)"
[[ -n "$SHA" ]] && echo "$SHA" > build/server-version.txt
[[ -n "$SHA" ]] && echo "  Stand ${SHA:0:7}"
echo "  build/server.jar fertig"

echo "[3/4] Zertifikat"
if [[ -s data/tls/server.p12 && -s data/tls/pass.txt ]]; then
  echo "  vorhandenes Zertifikat bleibt (Fingerabdruck aendert sich nicht)"
else
  PASS="$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  printf '%s' "$PASS" > data/tls/pass.txt
  chmod 600 data/tls/pass.txt
  rm -f data/tls/server.p12
  "$JBIN/keytool" -genkeypair -alias weathernow -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA \
    -validity 3650 -dname "CN=WeatherNow-Server" -keystore data/tls/server.p12 -storetype PKCS12 \
    -storepass "$PASS" -keypass "$PASS" >/dev/null
  chmod 600 data/tls/server.p12
  echo "  neues Zertifikat erstellt (10 Jahre gueltig)"
fi

echo "[4/4] Fertig"
chmod +x app/server/start.sh
echo "WeatherNow-Server installiert. Jetzt 'Start' klicken."
