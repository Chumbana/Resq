"""What-if disaster response simulation (explicitly hypothetical — not verified outcomes)."""
from __future__ import annotations

from typing import Any


def simulate(config: dict[str, Any]) -> dict[str, Any]:
    areas = int(config.get("affected_areas", 3))
    population = int(config.get("population_affected", 5000))
    ambulances = int(config.get("ambulances", 5))
    medical = int(config.get("medical_kits", 200))
    food = int(config.get("food_kits", 400))
    water = int(config.get("water_liters", 10000))
    capacity = int(config.get("delivery_capacity_per_hour", 50))
    travel_min = float(config.get("avg_travel_minutes", 45))
    closures = int(config.get("road_closures", 0))

    demand_med = max(1, population // 25)
    demand_food = max(1, population // 10)
    served_med = min(demand_med, medical + ambulances * 10)
    served_food = min(demand_food, food)
    time_penalty = 1 + closures * 0.15
    effective_hours = max(1.0, 6 / time_penalty)
    requests = areas * 4
    served_in_time = min(requests, int(capacity * effective_hours / (travel_min / 60)))

    return {
        "simulated": True,
        "resource_coverage_pct": round(100 * (served_med + served_food) / (demand_med + demand_food), 1),
        "medical_coverage_pct": round(100 * served_med / demand_med, 1),
        "food_coverage_pct": round(100 * served_food / demand_food, 1),
        "estimated_shortages": {
            "medical_kits": max(0, demand_med - served_med),
            "food_kits": max(0, demand_food - served_food),
            "water_liters": max(0, int(population * 3 - water)),
        },
        "avg_response_travel_min": round(travel_min * time_penalty, 1),
        "requests_served_in_window": served_in_time,
        "unmet_requests": max(0, requests - served_in_time),
        "population_potentially_reached": min(population, served_food * 10 + served_med * 25),
        "limitations": [
            "Simulated metrics only — not verified historical outcomes",
            "Does not estimate fatalities or financial loss",
        ],
    }
