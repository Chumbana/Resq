"""STEP 1 of the ML part: make RANDOM (synthetic) training data.

We have no real disaster data yet, so we invent it with a formula + random noise.
The model will later learn that formula. When you get real data, keep the same
columns and just replace the CSV file."""
from pathlib import Path
import numpy as np
import pandas as pd

TYPES = ["flood", "cyclone", "landslide", "earthquake", "fire"]
TYPE_WEIGHT = {"flood": 0.3, "cyclone": 0.6, "landslide": 0.4, "earthquake": 0.8, "fire": 0.2}
SEVERITY_LEVELS = ["Low", "Medium", "High", "Critical"]
MULTIPLIER = {"Low": 0.5, "Medium": 1.0, "High": 1.6, "Critical": 2.4}
RESOURCES = ["medical_kits", "food_kits", "clothing_kits", "ambulances"]
SEV_CUTS = [4.7, 6.5, 8.0]   # score boundaries: Low | Medium | High | Critical
DATA_FILE = Path(__file__).resolve().parent / "data" / "training_data.csv"


def make_dataset(n=6000, seed=42):
    rng = np.random.default_rng(seed)
    df = pd.DataFrame({
        "type": rng.choice(TYPES, n, p=[0.35, 0.2, 0.15, 0.1, 0.2]),
        "people_affected": rng.integers(1, 1500, n),
        "urgency": rng.integers(1, 4, n),                      # 1=Low 2=Medium 3=High
        "hazard_intensity": rng.uniform(0, 10, n).round(1),    # how strong the hazard is
        "pop_density": rng.integers(50, 20000, n),             # people per km2
        "road_blocked": rng.integers(0, 2, n),
        "hours_since_start": rng.uniform(0, 72, n).round(1),
    })
    score = (3.5 * np.minimum(df.people_affected, 1000) / 1000
             + 0.30 * df.hazard_intensity
             + 1.5 * (df.urgency - 1) / 2
             + 1.0 * np.minimum(df.pop_density, 15000) / 15000
             + 0.6 * df.road_blocked
             + 0.4 * np.minimum(df.hours_since_start, 48) / 48
             + df.type.map(TYPE_WEIGHT)
             + rng.normal(0, 0.4, n))
    df["severity"] = pd.cut(score, [-99, SEV_CUTS[0], SEV_CUTS[1], SEV_CUTS[2], 99],
                            labels=SEVERITY_LEVELS).astype(str)
    mult = df.severity.map(MULTIPLIER)
    p = df.people_affected
    noise = lambda: rng.uniform(0.8, 1.2, n)
    df["medical_kits"] = (p * 0.20 * mult * noise()).round()
    df["food_kits"] = (p * 0.40 * mult * noise()).round()
    df["clothing_kits"] = (p * 0.30 * mult * np.where(df.type.isin(["flood", "cyclone"]), 1.2, 0.8) * noise()).round()
    df["ambulances"] = np.ceil(p / 150 * mult * noise())
    return df


if __name__ == "__main__":
    data = make_dataset()
    DATA_FILE.parent.mkdir(parents=True, exist_ok=True)
    data.to_csv(DATA_FILE, index=False)
    print(f"Saved {len(data)} rows to {DATA_FILE}")
    print(data.severity.value_counts())
