#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
rm -rf out && mkdir out
find backend/src -name '*.java' -print0 | xargs -0 javac -encoding UTF-8 -d out
echo "Compilation réussie."
