#!/usr/bin/env bash
# Builds the RQ2 datasets: adaptive attacker spread over k = 1..4 sessions, 3 seeds each.
# The attack rate is divided by k, so every dataset has about the same number of attack sessions.
# One CSV per run in ml/data/ (<prefix>_k<k>_s<seed>.csv, prefix rq2c for CLONED=1, rq2 for CLONED=0). At the end the demo dataset is rebuilt.
#
# Needs running: Kafka, PostgreSQL and the Spring Boot backend (port 8080, restarted after the RQ2 update).
# Run:   bash /home/sandeep/sentinelpay/ml/run_rq2.sh
# Resume after an interruption:   SKIP_EXISTING=1 bash /home/sandeep/sentinelpay/ml/run_rq2.sh

set -u

BASE="${BASE:-http://localhost:8080}"
KAFKA_DIR="${KAFKA_DIR:-$HOME/kafka}"
USERS="${USERS:-2000}"
DAYS="${DAYS:-60}"
OVERLAP="${OVERLAP:-0.5}"
BASE_RATE="${BASE_RATE:-0.004}"
SEEDS="${SEEDS:-42 43 44 45 46}"
CLONED="${CLONED:-1}"      # 1 = attacker uses a known device of the victim (harder), 0 = new device
if [ "$CLONED" = "1" ]; then PREFIX="${PREFIX:-rq2c}"; else PREFIX="${PREFIX:-rq2}"; fi
SPREADS="${SPREADS:-1 2 3 4}"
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

make_dataset() {   # make_dataset <users> <overlap> <seed> <attackRate> <spread> <export name or empty>
  local users="$1" overlap="$2" seed="$3" rate="$4" spread="$5" name="$6"
  say "generate users=$users overlap=$overlap seed=$seed attackRate=$rate spread=$spread"
  curl -fsS "$BASE/generate?users=$users&days=$DAYS&seed=$seed&overlap=$overlap&attackRate=$rate&spread=$spread&cloned=$CLONED" >/dev/null || return 1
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

for k in $SPREADS; do
  rate=$(awk -v r="$BASE_RATE" -v k="$k" 'BEGIN {printf "%.6f", r / k}')
  for seed in $SEEDS; do
    name="${PREFIX}_k${k}_s${seed}"
    if [ "${SKIP_EXISTING:-0}" = "1" ] && [ -f "$DATA/$name.csv" ]; then
      say "skip $name (exists)"; continue
    fi
    make_dataset "$USERS" "$OVERLAP" "$seed" "$rate" "$k" "$name" || { echo "failed at $name"; exit 1; }
  done
done

say "rebuilding the demo dataset (200 users, overlap 0.5, seed 42)"
make_dataset 200 0.5 42 0.02 0 "" || exit 1
if curl -fsS "$BASE/score-sessions"; then echo; else echo "(scoring service not running, sessions left unscored)"; fi

say "done. Customer IDs for the mini-bank demo (any userId below works):"
curl -fsS "$BASE/api/alerts?limit=5" | tr '{' '\n' | grep -o '"userId":[0-9]*' | head -5
