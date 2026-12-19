@echo off
cd /d "%~dp0"
title ParkNet - Serveur central
java -cp out ma.parknet.server.CentralServer config\server.properties
pause
