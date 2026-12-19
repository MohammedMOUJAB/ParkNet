@echo off
cd /d "%~dp0"
for %%i in (1 2 3 4) do start "ParkNet - Agent %%i" cmd /k java -cp out ma.parknet.agent.ParkingAgent config\agents\parking0%%i.properties
