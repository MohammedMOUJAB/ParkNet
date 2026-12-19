#!/usr/bin/env bash
cd "$(dirname "$0")"
exec java -cp out ma.parknet.server.CentralServer config/server.properties
