"""Transparent severity explanation to accompany model output."""
from __future__ import annotations

from typing import Any


def explain(body: dict[str, Any]) -> dict[str, Any]:
    factors = []
    people = int(body.get("people_affected", 0))
    hazard = float(body.get("hazard_intensity", 0))
    urgency = int(body.get("urgency", 2))
    blocked = int(body.get("road_blocked", 0))
    dtype = str(body.get("type", "unknown"))

    factors.append({"name": "Disaster category", "value": dtype, "weight": "baseline"})
    if people >= 200:
        factors.append({"name": "People affected", "value": people, "contribution": "high"})
    elif people >= 50:
        factors.append({"name": "People affected", "value": people, "contribution": "moderate"})
    else:
        factors.append({"name": "People affected", "value": people, "contribution": "low"})
    factors.append({"name": "Hazard intensity (0-10)", "value": hazard, "contribution": "high" if hazard >= 7 else "moderate"})
    factors.append({"name": "Urgency level", "value": urgency, "contribution": "high" if urgency >= 3 else "moderate"})
    if blocked:
        factors.append({"name": "Road access", "value": "blocked/restricted", "contribution": "increases response difficulty"})

    missing = []
    if "pop_density" not in body:
        missing.append("population_density")
    if "hours_since_start" not in body:
        missing.append("hours_since_start")

    return {
        "severity": body.get("severity"),
        "score": body.get("score"),
        "confidence": body.get("confidence"),
        "factors": factors,
        "data_completeness": "partial" if missing else "adequate_for_prototype",
        "missing_fields": missing,
        "assessed_at": body.get("assessed_at"),
        "disclaimer": "Severity assistance for administrators — not certified emergency verification.",
    }
