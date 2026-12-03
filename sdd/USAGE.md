# SDD local usage
Python 3.10+; Git full history. Run from repository root.
```sh
python sdd/cli.py status
python sdd/cli.py validate
python -m unittest discover -s sdd/tests -v
python sdd/cli.py report
```
Pilot warnings are expected; strict validation fails until gaps are resolved.
After Maven tests, extract observed JUnit nodes:
```sh
python sdd/scripts/junit_nodes.py > /tmp/battery-sdd-nodes.txt
python sdd/cli.py validate --collected /tmp/battery-sdd-nodes.txt
```
Reports may be stale; use clean checkout and fresh Maven execution for evidence. Node presence is not a passing test.
For Pi/Codex: read AGENTS.md and sdd/workflows/development.md, then use the relevant skill in sdd/skills. Do not implement before approval.
For verification install frontend dependencies, Java 21/Maven and Docker first, then use python sdd/cli.py verify --output /tmp/battery-evidence-unique from a clean checkout.

Historical observation changes are proposed/NOT_RUN and do not reserve business rules. Real business changes still conflict with each other. Observation is not approval.
