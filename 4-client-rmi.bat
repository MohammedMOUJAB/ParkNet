@echo off
cd /d "%~dp0"
title ParkNet - Client RMI
java -cp out ma.parknet.client.RmiTestClient
pause
