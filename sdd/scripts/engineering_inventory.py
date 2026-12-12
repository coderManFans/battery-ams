"""Inventory candidate violations; not a substitute for parser-based architecture checks."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RULES = {
    "jdbc_reference": re.compile(r"\b(?:JdbcTemplate|NamedParameterJdbcTemplate)\b"),
    "select_star": re.compile(r"\bSELECT\s+\*", re.I),
    "weak_map": re.compile(r"\bMap\s*<\s*String\s*,\s*Object\s*>"),
    "long_line": re.compile(r"^.{161,}$"),
}

def inventory(root):
    findings = []
    for file in sorted((root / "backend").glob("*/src/main/java/**/*.java")):
        for number, line in enumerate(file.read_text(encoding="utf-8").splitlines(), 1):
            for rule, pattern in RULES.items():
                if pattern.search(line):
                    findings.append({"rule": rule, "path": file.relative_to(root).as_posix(), "line": number})
    return findings

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    findings = inventory(args.root)
    counts = {rule: sum(f["rule"] == rule for f in findings) for rule in RULES}
    result = json.dumps({"candidate_counts": counts, "findings": findings}, indent=2) + "\n"
    if args.output:
        args.output.write_text(result, encoding="utf-8")
    print(result, end="")

if __name__ == "__main__":
    main()
