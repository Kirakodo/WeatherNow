#!/usr/bin/env bash
# Startet den WeatherNow-Server (von AMP aufgerufen). Einstellungen kommen als Umgebungsvariablen aus AMP.
set -euo pipefail
R="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$R"
if [[ ! -s build/server.jar ]]; then
  echo "FEHLER: Server ist noch nicht installiert. Bitte in AMP zuerst 'Update' klicken."
  exit 1
fi
JBIN="$(cat build/java-bin.txt 2>/dev/null || true)"
JAVA="${JBIN:+$JBIN/}java"
export WN_DATA="$R/data"
exec "$JAVA" -Xmx256m -Dfile.encoding=UTF-8 -jar build/server.jar
