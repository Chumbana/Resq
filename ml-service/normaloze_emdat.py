import csv
import sys
from pathlib import Path

ALIASES = {
    "event_id": ["DisNo.", "DisNo", "disno", "event_id"],
    "hazard_type": ["Disaster Type", "disaster_type", "hazard_type"],
    "country": ["Country", "country"],
    "admin1": ["Admin1", "admin1", "Region"],
    "start_date": ["Start Year", "start_date", "Year"],
    "deaths": ["Total Deaths", "deaths"],
    "injured": ["No. Injured", "injured"],
    "affected": ["Total Affected", "affected", "people_affected"],
    "economic_loss_usd_thousands": [
        "Total Damage ('000 US$)",
        "Total Damage, Adjusted ('000 US$)",
        "economic_loss_usd_thousands",
    ],
}


def normalize(source: Path, target: Path) -> int:
    with source.open("r", newline="", encoding="utf-8-sig") as file:
        rows = list(csv.DictReader(file))

    if not rows:
        raise ValueError(f"No data rows found in {source}")

    output_fields = list(ALIASES.keys()) + [
        "source_name",
        "source_url",
        "verification_status",
        "license",
        "split",
    ]

    with target.open("w", newline="", encoding="utf-8") as file:
        writer = csv.DictWriter(file, fieldnames=output_fields)
        writer.writeheader()

        for row in rows:
            normalized_source = {
                str(key).strip().lower(): value
                for key, value in row.items()
                if key is not None
            }

            normalized = {}
            for output_name, candidates in ALIASES.items():
                value = ""
                for candidate in candidates:
                    key = candidate.lower()
                    if key in normalized_source:
                        value = normalized_source[key]
                        break
                normalized[output_name] = value

            # These must be reviewed and filled by the person importing the data.
            normalized["source_name"] = "EM-DAT"
            normalized["source_url"] = ""
            normalized["verification_status"] = "needs_review"
            normalized["license"] = "check source terms"
            normalized["split"] = ""

            writer.writerow(normalized)

    return len(rows)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(
            "Usage: python normalize_emdat.py downloaded_emdat.csv normalized.csv"
        )

    input_path = Path(sys.argv[1])
    output_path = Path(sys.argv[2])

    try:
        count = normalize(input_path, output_path)
        print(f"Wrote {count} rows to {output_path}")
        print("Review source fields and verification status before using the data.")
    except (OSError, ValueError) as error:
        raise SystemExit(f"Could not normalize the file: {error}")