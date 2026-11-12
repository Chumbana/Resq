#!/bin/bash
cd "$(dirname "$0")/ml-service" && source venv/bin/activate && python server.py
