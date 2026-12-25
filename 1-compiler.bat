@echo off
cd /d "%~dp0"
if exist out rmdir /s /q out
mkdir out
javac -encoding UTF-8 -d out -sourcepath backend\src backend\src\ma\parknet\server\CentralServer.java backend\src\ma\parknet\agent\ParkingAgent.java backend\src\ma\parknet\client\RmiTestClient.java backend\src\ma\parknet\client\TestConcurrenceReservations.java
if errorlevel 1 (echo. & echo ECHEC de la compilation. Verifiez que le JDK 17 ou plus est installe.) else (echo. & echo Compilation reussie.)
pause
