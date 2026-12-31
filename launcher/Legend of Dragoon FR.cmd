@echo off
cd /d "%~dp0"
rem Une mise a jour coupee peut laisser le dossier sous un autre nom.
if not exist "launcher\" if exist "launcher.nouveau\" ren "launcher.nouveau" "launcher"
if not exist "launcher\" if exist "launcher.precedent\" ren "launcher.precedent" "launcher"
if exist "launcher\Fenetre.ps1" goto ouvrir
echo Il manque le dossier "launcher" a cote de ce fichier.
echo Decompresse tout le fichier ZIP de LOD-FR dans ce dossier, puis recommence.
pause
exit /b 1
:ouvrir
title Legend of Dragoon FR
echo Ouverture de Legend of Dragoon FR...
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "launcher\Fenetre.ps1" -Relais
if not "%errorlevel%"=="0" pause
