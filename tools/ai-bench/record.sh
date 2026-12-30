#!/bin/bash
# record.sh [--dry-run] [--append] [today|guarded|small|both]: on pop-os, under the GPU lock, llama-server with the app's exact GGUF
# (as tools/memory-lab/run_pop.sh) answers every case of app/src/test/resources/ai/bench/cases.jsonl.
# small: the smaller model with its adapter (ADAPTER=, default ~/ordo-lora/out/ordo-commands-2b-1.gguf).
# Writes answers-<design>.jsonl next to it; then run the bench (docs/AI-BENCHMARK.md).
set -u
cd "$(dirname "$0")"
DRY=0
[ "${1:-}" = "--dry-run" ] && { DRY=1; shift; }
APPEND=
[ "${1:-}" = "--append" ] && { APPEND=--append; shift; }   # keep the recorded answers, ask only the new cases
WHICH=${1:-both}
case $WHICH in today|guarded|small) DESIGNS=$WHICH ;; both) DESIGNS="today guarded" ;; *) echo "usage: $0 [--dry-run] [--append] [today|guarded|small|both]"; exit 2 ;; esac
M=~/models/gguf/ordo-bench/Qwen3.5-4B-Q4_0.gguf   # sha256 298fcb5f… = CommandModel.SHA256
LORA=
[ "$WHICH" = small ] && { M=~/models/gguf/ordo-bench/Qwen3.5-2B-Q4_0.gguf   # sha256 = CommandModel.SMALL_MODEL, SMALL_ADAPTER
  LORA="--lora ${ADAPTER:-$HOME/ordo-lora/out/ordo-commands-2b-1.gguf}"; }
PORT=8096
SERVER="env LD_LIBRARY_PATH=/usr/local/lib/ollama/cuda_v12:/usr/local/lib/ollama GGML_BACKEND_PATH=/usr/local/lib/ollama/cuda_v12/libggml-cuda.so /usr/local/lib/ollama/llama-server -m $M $LORA -ngl 99 -c 4096 -np 1 --host 127.0.0.1 --port $PORT"

if [ $DRY = 1 ]; then
  echo "would run: flock -w 900 ~/reel/gpu.lock timeout 7200 ..."
  echo "would start: $SERVER > record-server.log"
  [ -f "$M" ] && echo "model found: $M" || echo "model MISSING here: $M (fine off pop-os)"
  for d in $DESIGNS; do python3 record.py --design "$d" --url "http://127.0.0.1:$PORT" --dry-run $APPEND || exit 1; done
  exit 0
fi

exec flock -w 900 ~/reel/gpu.lock timeout 7200 bash -c '
  '"$SERVER"' > record-server.log 2>&1 &
  S=$!; trap "kill $S" EXIT
  for i in $(seq 90); do curl -sf http://127.0.0.1:'"$PORT"'/health >/dev/null && break; sleep 1; done
  for d in '"$DESIGNS"'; do python3 record.py --design $d --url http://127.0.0.1:'"$PORT"' --pid $S '"$APPEND"' || exit 1; done
'
