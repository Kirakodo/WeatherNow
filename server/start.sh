#!/usr/bin/env bash
# Startet den WeatherNow-Server (von AMP aufgerufen). Einstellungen kommen als Umgebungsvariablen aus AMP.
# Beendet sich der Server mit Code 42 (Selbst-Update), wird er sofort neu gestartet.
set -uo pipefail
R="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$R"
export WN_DATA="$R/data"
exec 3<&0   # Konsole von AMP an den Server weiterreichen
PID=""
stop() {
  if [[ -n "$PID" ]]; then
    kill -TERM "$PID" 2>/dev/null
    for _ in $(seq 1 20); do kill -0 "$PID" 2>/dev/null || break; sleep 0.5; done
    kill -0 "$PID" 2>/dev/null && kill -KILL "$PID" 2>/dev/null   # haengt er nach 10 s noch: hart beenden
  fi
  exit 0
}
trap stop TERM INT
while true; do
  if [[ ! -s build/server.jar ]]; then
    echo "FEHLER: Server ist noch nicht installiert. Bitte in AMP zuerst 'Update' klicken."
    exit 1
  fi
  JBIN="$(cat build/java-bin.txt 2>/dev/null || true)"
  "${JBIN:+$JBIN/}java" -Xmx256m -Dfile.encoding=UTF-8 -jar build/server.jar <&3 &
  PID=$!
  wait "$PID"
  CODE=$?
  # wait kann durch ein Signal unterbrochen werden, dann laeuft stop()
  if [[ $CODE -eq 42 ]]; then
    echo "WeatherNow-Server wird mit neuer Version neu gestartet ..."
    sleep 1
    continue
  fi
  # Von AMP beendet (Stop/Neustart: SIGTERM/SIGINT/SIGKILL) gilt als sauberes Ende, nicht als Absturz
  if [[ $CODE -eq 130 || $CODE -eq 137 || $CODE -eq 143 ]]; then exit 0; fi
  exit $CODE
done
