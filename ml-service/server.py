
"""HTTP API for the Java backend: severity, allocation, simulation, explanations."""
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import predictor
import train
from allocation_engine import allocate
from generate_data import TYPES
from severity_explain import explain
from simulation_engine import simulate

PORT = 5000
REQUIRED = ["type", "people_affected", "urgency", "hazard_intensity", "pop_density",
            "road_blocked", "hours_since_start"]


class Handler(BaseHTTPRequestHandler):
    def _send(self, code, obj):
        data = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _read_json(self):
        length = int(self.headers.get("Content-Length", 0))
        if length <= 0:
            raise ValueError("Empty request body. The Java backend must send JSON data.")
        try:
            data = json.loads(self.rfile.read(length).decode("utf-8"))
        except (json.JSONDecodeError, UnicodeDecodeError) as e:
            raise ValueError(f"Invalid JSON request body: {e}") from e
        if not isinstance(data, dict):
            raise ValueError("Request body must be a JSON object.")
        return data

    def do_GET(self):
        if self.path == "/health":
            self._send(200, {"status": "ok"})
        else:
            self._send(404, {"error": "not found"})

    def do_POST(self):
        try:
            body = self._read_json()
            print(f"[ml-service] received {self.path} keys: {list(body.keys())}", flush=True)
            if self.path == "/predict":
                missing = [key for key in REQUIRED if key not in body]
                if missing:
                    return self._send(400, {"error": f"missing fields: {missing}"})
                if body["type"] not in TYPES:
                    return self._send(400, {"error": f"type must be one of {TYPES}"})
                features = {key: body[key] for key in REQUIRED}
                severity, score, confidence = predictor.predict_severity(features)
                needs = predictor.predict_needs(features, severity)
                self._send(200, {
                    "severity": severity,
                    "score": score,
                    "confidence": confidence,
                    "needs": needs,
                })
            elif self.path == "/explain-severity":
                self._send(200, explain(body))
            elif self.path == "/allocate":
                self._send(200, allocate(body))
            elif self.path == "/simulate":
                self._send(200, simulate(body))
            elif self.path == "/retrain":
                metrics = train.main()
                predictor.reload()
                self._send(200, {"ok": True, **metrics})
            else:
                self._send(404, {"error": "not found"})
        except RuntimeError as e:
            self._send(500, {"error": str(e)})
        except Exception as e:
            self._send(400, {"error": f"bad request: {e}"})

    def log_message(self, fmt, *args):
        print("[ml-service]", fmt % args)


if __name__ == "__main__":
    print(f"ML service running on http://localhost:{PORT}  (Ctrl+C to stop)")
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
