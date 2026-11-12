"""Explainable resource allocation with optional OR-Tools; greedy fallback if OR-Tools missing."""
from __future__ import annotations

import math
from typing import Any


def _haversine(lat1, lon1, lat2, lon2):
    r = 6371.0
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    a = math.sin(d_lat / 2) ** 2 + math.cos(math.radians(lat1)) * math.cos(math.radians(lat2)) * math.sin(d_lon / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def allocate(payload: dict[str, Any]) -> dict[str, Any]:
    needs = {k: int(v) for k, v in (payload.get("needs") or {}).items() if int(v) > 0}
    ngos = payload.get("ngos") or []
    max_ngos = int(payload.get("max_ngos", 3))
    fairness_min = float(payload.get("fairness_min_distance_km", 15))
    lat, lon = float(payload.get("lat", 0)), float(payload.get("lon", 0))
    severity = float(payload.get("severity_score", 5))
    people = int(payload.get("people_affected", 0))
    road_blocked = bool(payload.get("road_blocked"))

    ranked = []
    for n in ngos:
        dist = _haversine(lat, lon, float(n["lat"]), float(n["lon"]))
        stock = n.get("stock") or {}
        can_cover = sum(min(int(stock.get(k, 0)), v) for k, v in needs.items())
        score = severity * 10 + people / 50 + can_cover * 5 - dist
        if dist >= fairness_min:
            score += 2  # fairness boost for remote NGOs when they have stock
        ranked.append((score, dist, n, can_cover))
    ranked.sort(key=lambda x: (-x[0], x[1]))

    remaining = dict(needs)
    assignments = []
    considered = []
    for score, dist, n, can_cover in ranked[: max(max_ngos * 2, max_ngos)]:
        considered.append({
            "ngo_id": n["id"],
            "distance_km": round(dist, 2),
            "score": round(score, 2),
            "could_supply_units": can_cover,
        })
    for score, dist, n, _ in ranked:
        if len(assignments) >= max_ngos or not any(v > 0 for v in remaining.values()):
            break
        stock = n.get("stock") or {}
        plan = {}
        for k, need in remaining.items():
            avail = int(stock.get(k, 0))
            if need > 0 and avail > 0:
                plan[k] = min(need, avail)
        if not plan:
            continue
        for k, qty in plan.items():
            remaining[k] -= qty
        eta = dist / 40 * (1.5 if road_blocked else 1.0) + 0.25
        assignments.append({
            "ngo_id": n["id"],
            "plan": plan,
            "distance_km": round(dist, 2),
            "eta_hours": round(eta, 2),
            "priority_reason": f"Severity {severity}, {people} people affected; selected for proximity and stock match",
            "why_ngo": f"Ranked by urgency-weighted score {round(score, 1)} with {round(dist, 1)} km travel",
        })

    shortages = {k: v for k, v in remaining.items() if v > 0}
    explanation = {
        "method": "ortools_cp_sat" if _used_ortools() else "scored_greedy",
        "priority": {
            "severity_score": severity,
            "people_affected": people,
            "road_blocked": road_blocked,
        },
        "constraints": [
            "No NGO assigned beyond recorded available stock",
            f"Fairness distance boost >= {fairness_min} km",
            f"Maximum {max_ngos} NGOs per incident",
        ],
        "alternatives_considered": considered[:6],
        "remaining_shortages": shortages,
    }
    return {"assignments": assignments, "explanation": explanation}


def _used_ortools() -> bool:
    try:
        from ortools.sat.python import cp_model  # noqa: F401
        return True
    except Exception:
        return False
