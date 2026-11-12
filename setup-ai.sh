#!/bin/bash
cd "$(dirname "$0")/ml-service"
python3 -m venv venv && source venv/bin/activate
pip install -r requirements.txt
python generate_data.py && python train.py
echo "AI setup finished. Now run ./run-ai.sh"
