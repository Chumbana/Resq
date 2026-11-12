"""STEP 3: use the trained models inside the app."""
import joblib
import pandas as pd

from generate_data import RESOURCES, SEVERITY_LEVELS
from train import FEATURES, MODEL_DIR

_models = {}
# the score (0-10) we show for each level; final score = probability-weighted average
_SCORE = {"Low": 1.5, "Medium": 4.0, "High": 6.5, "Critical": 9.0}


def _load():
    if not _models:
        try:
            _models["clf"] = joblib.load(MODEL_DIR / "severity.joblib")
            _models["reg"] = joblib.load(MODEL_DIR / "needs.joblib")
        except FileNotFoundError:
            raise RuntimeError("Models not trained yet. Run:  python train.py")
    return _models


def reload():
    _models.clear()


def predict_severity(features: dict):
    """features: dict with the keys in FEATURES. Returns (label, score 0-10, confidence 0-1)."""
    clf = _load()["clf"]
    proba = clf.predict_proba(pd.DataFrame([features])[FEATURES])[0]
    by_label = dict(zip(clf.classes_, proba))
    label = max(by_label, key=by_label.get)
    score = sum(_SCORE[k] * v for k, v in by_label.items())
    return label, round(float(score), 1), round(float(by_label[label]), 2)


def predict_needs(features: dict, severity: str):
    reg = _load()["reg"]
    row = {**features, "severity_rank": SEVERITY_LEVELS.index(severity)}
    out = reg.predict(pd.DataFrame([row])[FEATURES + ["severity_rank"]])[0]
    return {name: max(0, int(round(v))) for name, v in zip(RESOURCES, out)}
