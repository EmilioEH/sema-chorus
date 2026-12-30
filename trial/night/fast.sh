#!/bin/bash
# The same work on a rented computer with a graphics card: all models stay loaded and several jobs share them.
# The models, their files and everything they may do are the same as on the slow computers. Only the waiting is shorter.
#   JOBS='[{...},{...}]' (as plan.py prints them)   MODELS='spark nanbeige'   SLOTS=4   bash trial/night/fast.sh
set -uo pipefail
cd "$(dirname "$0")/../.."
ROOT=$PWD
B=b13729
mkdir -p /tmp/llama /tmp/model /tmp/jobs
curl -fsSL --retry 5 "https://github.com/ggml-org/llama.cpp/releases/download/$B/llama-$B-bin-ubuntu-cuda-12.8-x64.tar.gz" | tar xz -C /tmp/llama
BIN=$(find /tmp/llama -name llama-server -type f | head -1)
export LD_LIBRARY_PATH="$(dirname "$BIN"):$(find / -type d -path '*nvidia*/lib' 2>/dev/null | tr '\n' ':')${LD_LIBRARY_PATH:-}"
PORT=8100; URLS=""
for m in $MODELS; do
  read -r f u b < <(python3 -c "import json,sys; m=json.load(open('trial/night/models.json'))[sys.argv[1]]; print(m['file'], m['url'], m['bytes'])" "$m")
  curl -fsSL --retry 8 --retry-all-errors -C - -o "/tmp/model/$f" "$u"
  [ "$(stat -c %s "/tmp/model/$f")" = "$b" ] || { echo "wrong size for $f"; exit 1; }
  a=$(python3 -c "import json,sys; print(json.load(open('trial/night/models.json'))[sys.argv[1]].get('args',''))" "$m")
  "$BIN" -m "/tmp/model/$f" --host 127.0.0.1 --port $PORT -c $((32768 * SLOTS)) -np "$SLOTS" -ngl 99 --jinja --reasoning-format deepseek --no-mmproj $a > "/tmp/server-$m.log" 2>&1 &
  URLS="$URLS\"$m\": \"http://127.0.0.1:$PORT\","; PORT=$((PORT + 1))
done
export NIGHT_URLS="{${URLS%,}}"
for i in $(seq 300); do ok=1; for ((p = 8100; p < PORT; p++)); do curl -fs "http://127.0.0.1:$p/health" >/dev/null || ok=0; done; [ $ok = 1 ] && break; sleep 2; done
[ $ok = 1 ] || { tail -30 /tmp/server-*.log; exit 1; }
nvidia-smi --query-gpu=name,memory.used,memory.total --format=csv || true
N=$(python3 -c "import json,os; print(len(json.loads(os.environ['JOBS'])))")
for ((i = 0; i < N; i++)); do
  while [ "$(jobs -rp | wc -l)" -ge $((SLOTS + $(echo "$MODELS" | wc -w))) ]; do sleep 5; done
  rm -rf "/tmp/jobs/$i"; mkdir -p "/tmp/jobs/$i"; cp -r trial "/tmp/jobs/$i/"
  (cd "/tmp/jobs/$i/trial" && JOB=$(python3 -c "import json,os; print(json.dumps(json.loads(os.environ['JOBS'])[$i]))") SERVER="$BIN" python3 -m night.shift > ../work.log 2>&1; echo "job $i ended with $?"; tail -25 ../work.log) &
  sleep 20
done
SERVERS=$(pgrep -f llama-server | tr '\n' ' ')
for j in $(jobs -rp); do case " $SERVERS " in *" $j "*) ;; *) wait "$j" ;; esac; done
mkdir -p "$ROOT/out" && cp /tmp/jobs/*/trial/results/*.json "$ROOT/out/" && rm -f "$ROOT"/out/live-*.json
ls -la "$ROOT/out"
grep -hE "tokens per second" /tmp/server-*.log | tail -6
