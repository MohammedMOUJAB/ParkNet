#!/usr/bin/env bash
# Lance les 4 agents en arrière-plan (journaux dans logs/). Ctrl+C les arrête tous.
# Pour utiliser la console d'un agent, lancez-le seul dans son terminal (voir README).
cd "$(dirname "$0")"
mkdir -p logs
pids=()
for i in 1 2 3 4; do
  java -cp out ma.parknet.agent.ParkingAgent "config/agents/parking0$i.properties" < /dev/null > "logs/agent0$i.log" 2>&1 &
  pids+=($!)
  echo "Agent $i démarré (logs/agent0$i.log)"
done
trap 'kill "${pids[@]}" 2>/dev/null' EXIT
wait
