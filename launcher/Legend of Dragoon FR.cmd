@echo off
cd /d "%~dp0"
if not exist "launcher\Fenetre.ps1" (
  echo Decompresse d'abord tout le fichier ZIP, puis ouvre ce fichier dans le dossier obtenu.
  pause
  exit /b 1
)
start "" /min "%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "launcher\Fenetre.ps1" -Relais
