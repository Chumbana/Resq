"""STEP 2: train two models from the CSV.
  Model 1 (classifier)  -> severity: Low / Medium / High / Critical
  Model 2 (regressor)   -> how many medical kits / food kits / clothing kits / ambulances are needed
Run:  python train.py"""
from pathlib import Path
import joblib
import pandas as pd
from sklearn.compose import ColumnTransformer
from sklearn.ensemble import RandomForestClassifier, RandomForestRegressor
from sklearn.metrics import accuracy_score, mean_absolute_error
from sklearn.model_selection import train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import OneHotEncoder

from generate_data import DATA_FILE, RESOURCES, SEVERITY_LEVELS, make_dataset

MODEL_DIR = Path(__file__).resolve().parent / "models"
FEATURES = ["type", "people_affected", "urgency", "hazard_intensity",
            "pop_density", "road_blocked", "hours_since_start"]


def _pipeline(model):
    # "type" is text, so convert it to 0/1 columns first (one-hot encoding)
    pre = ColumnTransformer([("type", OneHotEncoder(handle_unknown="ignore"), ["type"])],
                            remainder="passthrough")
    return Pipeline([("pre", pre), ("model", model)])


def main():
    if not DATA_FILE.exists():
        DATA_FILE.parent.mkdir(parents=True, exist_ok=True)
        make_dataset().to_csv(DATA_FILE, index=False)
        print("Generated random training data.")
    df = pd.read_csv(DATA_FILE)
    df["severity_rank"] = df.severity.map({s: i for i, s in enumerate(SEVERITY_LEVELS)})

    # ---- Model 1: severity ----
    X_tr, X_te, y_tr, y_te = train_test_split(df[FEATURES], df.severity, test_size=0.2, random_state=1)
    clf = _pipeline(RandomForestClassifier(n_estimators=200, random_state=42)).fit(X_tr, y_tr)
    acc = accuracy_score(y_te, clf.predict(X_te))
    print(f"Severity model accuracy on unseen data: {acc:.1%}")

    # ---- Model 2: resource needs (uses the severity rank as an extra input) ----
    cols = FEATURES + ["severity_rank"]
    X_tr, X_te, y_tr, y_te = train_test_split(df[cols], df[RESOURCES], test_size=0.2, random_state=1)
    reg = _pipeline(RandomForestRegressor(n_estimators=150, random_state=42, n_jobs=-1)).fit(X_tr, y_tr)
    mae = mean_absolute_error(y_te, reg.predict(X_te), multioutput="raw_values")
    for name, err in zip(RESOURCES, mae):
        print(f"Resource model - {name}: off by {err:.1f} on average")
    metrics = {"severity_accuracy": round(float(acc), 3), "resource_mae": {n: round(float(e), 1) for n, e in zip(RESOURCES, mae)}}

    MODEL_DIR.mkdir(exist_ok=True)
    joblib.dump(clf, MODEL_DIR / "severity.joblib")
    joblib.dump(reg, MODEL_DIR / "needs.joblib")
    print("Models saved in", MODEL_DIR)
    return metrics


if __name__ == "__main__":
    main()
