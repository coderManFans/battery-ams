"""Fail CI when a backend service has no executed passing tests."""
from pathlib import Path
import xml.etree.ElementTree as ET

SERVICES = ("asset-service", "warehouse-service", "workorder-service",
            "preservation-service", "telemetry-service", "rental-service", "billing-service")
root = Path(__file__).resolve().parents[2]
for service in SERVICES:
    reports = sorted((root / "backend" / service / "target/surefire-reports").glob("TEST-*.xml"))
    totals = dict.fromkeys(("tests", "failures", "errors", "skipped"), 0)
    for report in reports:
        suite = ET.parse(report).getroot()
        for key in totals:
            totals[key] += int(suite.attrib.get(key, "0"))
    print(service, totals)
    if totals["tests"] - totals["skipped"] <= 0 or totals["failures"] or totals["errors"]:
        raise SystemExit(f"Missing or failing JUnit evidence: {service}")
