@echo off
cd /d "%~dp0ml-service"
python -m venv venv
call venv\Scripts\activate
pip install -r requirements.txt
python generate_data.py
python train.py
echo.
echo AI setup finished. Now double-click run-ai.bat
pause
