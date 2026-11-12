import sys
from pathlib import Path

import joblib
import pandas as pd
from sklearn.compose import ColumnTransformer
from sklearn.ensemble import RandomForestClassifier
from sklearn.impute import SimpleImputer
from sklearn.model_selection import GroupShuffleSplit
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import OneHotEncoder, StandardScaler
from sklearn.metrics import classification_report, confusion_matrix

FEATURES = [
    "hazard_type",
    "admin_code",
    "population_exposed",
    "hazard_measure",
    "vulnerability_index",
    "event_count_10y",
]
CATEGORICAL = ["hazard_type", "admin_code"]
NUMERIC = [
    "population_exposed",
    "hazard_measure",
    "vulnerability_index",
    "event_count_10y",
]
TARGET = "impact_class"
GROUP = "event_id"


def train(csv_path: Path, model_path: Path) -> None:
    data = pd.read_csv(csv_path)

    required = FEATURES + [
        TARGET,
        GROUP,
        "verification_status",
    ]
    missing = [column for column in required if column not in data.columns]

    if missing:
        raise ValueError(
            "Dataset is missing required columns: " + ", ".join(missing)
        )

    # Synthetic/demo rows are excluded because they are not verified evidence.
    data = data[
        data["verification_status"]
        .astype(str)
        .str.strip()
        .str.lower()
        .eq("verified")
    ].copy()

    data = data.dropna(subset=[TARGET, GROUP])

    if data[GROUP].nunique() < 4:
        raise ValueError(
            "At least four distinct verified disaster events are required "
            "for an event-grouped train/test split."
        )

    splitter = GroupShuffleSplit(
        n_splits=1,
        test_size=0.25,
        random_state=41,
    )

    train_indexes, test_indexes = next(
        splitter.split(
            data[FEATURES],
            data[TARGET],
            groups=data[GROUP],
        )
    )

    preprocessing = ColumnTransformer(
        transformers=[
            (
                "categorical",
                Pipeline(
                    steps=[
                        (
                            "impute",
                            SimpleImputer(strategy="most_frequent"),
                        ),
                        (
                            "encode",
                            OneHotEncoder(handle_unknown="ignore"),
                        ),
                    ]
                ),
                CATEGORICAL,
            ),
            (
                "numeric",
                Pipeline(
                    steps=[
                        ("impute", SimpleImputer(strategy="median")),
                        ("scale", StandardScaler()),
                    ]
                ),
                NUMERIC,
            ),
        ]
    )

    model = Pipeline(
        steps=[
            ("preprocessing", preprocessing),
            (
                "classifier",
                RandomForestClassifier(
                    n_estimators=300,
                    class_weight="balanced",
                    min_samples_leaf=2,
                    random_state=41,
                ),
            ),
        ]
    )

    train_data = data.iloc[train_indexes]
    test_data = data.iloc[test_indexes]

    model.fit(train_data[FEATURES], train_data[TARGET])
    predictions = model.predict(test_data[FEATURES])

    print(classification_report(
        test_data[TARGET],
        predictions,
        zero_division=0,
    ))
    print("Confusion matrix:")
    print(confusion_matrix(test_data[TARGET], predictions))
    print(
        "Test disaster events:",
        sorted(test_data[GROUP].astype(str).unique()),
    )

    model_path.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump(
        {
            "pipeline": model,
            "features": FEATURES,
            "warning": (
                "Research baseline only. Not validated for emergency dispatch, "
                "official warnings, or public safety decisions."
            ),
        },
        model_path,
    )

    print(f"Saved research model to {model_path}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(
            "Usage: python train_impact_baseline.py "
            "verified_risk_training.csv models/impact_baseline.joblib"
        )

    try:
        train(Path(sys.argv[1]), Path(sys.argv[2]))
    except (OSError, ValueError) as error:
        raise SystemExit(f"Training stopped: {error}")