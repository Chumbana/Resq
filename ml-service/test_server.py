import json
import threading
import unittest
from http.server import ThreadingHTTPServer
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import server


class ServerApiTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()
        cls.base_url = f"http://127.0.0.1:{cls.httpd.server_port}"

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()
        cls.thread.join()

    def request_json(self, path, method="GET", body=None):
        data = None if body is None else json.dumps(body).encode()
        request = Request(
            self.base_url + path,
            data=data,
            method=method,
            headers={"Content-Type": "application/json"} if data is not None else {},
        )
        try:
            response = urlopen(request)
        except HTTPError as error:
            response = error
        with response:
            return response.status, json.loads(response.read())

    def test_health_endpoint(self):
        status, body = self.request_json("/health")

        self.assertEqual(status, 200)
        self.assertEqual(body, {"status": "ok"})

    def test_prediction_endpoint_returns_model_output(self):
        features = {
            "type": "flood",
            "people_affected": 25,
            "urgency": 3,
            "hazard_intensity": 6,
            "pop_density": 500,
            "road_blocked": 0,
            "hours_since_start": 0,
        }
        needs = {"water": 10}
        with (
            patch.object(server.predictor, "predict_severity", return_value=("High", 6.5, 0.9)),
            patch.object(server.predictor, "predict_needs", return_value=needs) as predict_needs,
        ):
            status, body = self.request_json("/predict", "POST", features)

        self.assertEqual(status, 200)
        self.assertEqual(body, {
            "severity": "High",
            "score": 6.5,
            "confidence": 0.9,
            "needs": needs,
        })
        predict_needs.assert_called_once_with(features, "High")

    def test_prediction_rejects_missing_features(self):
        status, body = self.request_json("/predict", "POST", {"type": "flood"})

        self.assertEqual(status, 400)
        self.assertIn("missing fields", body["error"])


if __name__ == "__main__":
    unittest.main()
