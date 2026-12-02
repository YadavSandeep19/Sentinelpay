#!/usr/bin/env bash
# Builds the experiment datasets: 3 overlap levels x 3 seeds, one CSV each in ml/data/.
# Then it rebuilds a small demo dataset so the mini-bank has customers again.
#
# Needs running: Kafka, PostgreSQL and the Spring Boot backend (port 8080).
# Run from anywhere:   bash /home/sandeep/sentinelpay/ml/run_batch.sh
#
# Existing files are overwritten. To resume after an interruption without redoing
# finished datasets:   SKIP_EXISTING=1 bash /home/sandeep/sentinelpay/ml/run_batch.sh

set -u

BASE="${BASE:-http://localhost:8080}"
KAFKA_DIR="${KAFKA_DIR:-$HOME/kafka}"
USERS="${USERS:-1000}"
DAYS="${DAYS:-60}"
ATTACK_RATE="${ATTACK_RATE:-0.004}"
SEEDS="${SEEDS:-42 43 44}"
LEVELS="${LEVELS:-0:0.0 50:0.5 100:1.0}"     # tag:overlap
HERE="$(cd "$(dirname "$0")" && pwd)"
DATA="$HERE/data"

say() { echo "[$(date +%H:%M:%S)] $*"; }

# waits until the Spring consumer has stored every event of the last /generate call
wait_for_consumer() {
  local zero=0 waited=0 unknown=0 lag
  while [ "$waited" -lt 900 ]; do
    lag=$("$KAFKA_DIR/bin/kafka-consumer-groups.sh" --bootstrap-server localhost:9092 \
          --describe --group sentinelpay-ingest 2>/dev/null \
          | awk '$1=="sentinelpay-ingest" && $6 ~ /^[0-9]+$/ {s+=$6; n++} END {if (n>0) print s; else print "x"}')
    if [ "$lag" = "x" ]; then
      unknown=$((unknown + 1))
      if [ "$unknown" -ge 5 ]; then
        say "  could not read consumer lag, waiting 90 s instead"
        sleep 90
        return 0
      fi
    elif [ "$lag" = "0" ]; then
      zero=$((zero + 1))
      [ "$zero" -ge 3 ] && return 0
    else
      zero=0
    fi
    sleep 3
    waited=$((waited + 3))
  done
  say "  WARNING: consumer lag did not reach 0 within 15 minutes"
  return 1
}

make_dataset() {   # make_dataset <users> <overlap> <seed> <attackRate> <export name or empty>
  local users="$1" overlap="$2" seed="$3" rate="$4" name="$5"
  say "generate users=$users overlap=$overlap seed=$seed"
  curl -fsS "$BASE/generate?users=$users&days=$DAYS&seed=$seed&overlap=$overlap&attackRate=$rate" >/dev/null || return 1
  wait_for_consumer
  say "sessionize"
  curl -fsS "$BASE/sessionize"; echo
  if [ -n "$name" ]; then
    curl -fsS "$BASE/export-sessions?name=$name"; echo
  fi
}

if ! curl -fsS "$BASE/api/summary" >/dev/null 2>&1; then
  echo "Spring Boot is not answering on $BASE. Start it first."; exit 1
fi
if [ ! -x "$KAFKA_DIR/bin/kafka-consumer-groups.sh" ]; then
  echo "Kafka tools not found in $KAFKA_DIR (set KAFKA_DIR)."; exit 1
fi

for level in $LEVELS; do
  tag="${level%%:*}"; overlap="${level##*:}"
  for seed in $SEEDS; do
    name="sessions_o${tag}_s${seed}"
    if [ "${SKIP_EXISTING:-0}" = "1" ] && [ -f "$DATA/$name.csv" ]; then
      say "skip $name (exists)"; continue
    fi
    make_dataset "$USERS" "$overlap" "$seed" "$ATTACK_RATE" "$name" || { echo "failed at $name"; exit 1; }
  done
done

say "rebuilding the demo dataset (200 users, overlap 0.5, seed 42)"
make_dataset 200 0.5 42 0.02 "" || exit 1
if curl -fsS "$BASE/score-sessions"; then echo; else echo "(scoring service not running, sessions left unscored)"; fi

say "done. Customer IDs for the mini-bank demo (any userId below works):"
curl -fsS "$BASE/api/alerts?limit=5" | tr '{' '\n' | grep -o '"userId":[0-9]*' | head -5
