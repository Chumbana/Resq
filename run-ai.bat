@echo off
cd /d "%~dp0ml-service"
call venv\Scripts\activate
python server.py
pause
