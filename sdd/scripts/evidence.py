"""Run fixed verification commands; evidence never implies approval."""
import json
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

def verify(root, output):
    root = Path(root).resolve()
    output = Path(output).resolve()
    if output.is_relative_to(root):
        raise ValueError("Evidence output must be outside repository")
    output.mkdir(parents=True, exist_ok=False)
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=root, text=True).strip()
    commit = git("rev-parse", "HEAD")
    clean = not git("status", "--porcelain")
    if not clean:
        raise ValueError("Verification requires clean checkout")
    steps = [
        ("backend", ["mvn", "-B", "-f", "backend/pom.xml", "-pl", "asset-service,warehouse-service,workorder-service,preservation-service,telemetry-service,rental-service,billing-service", "-am", "test"], root),
        ("frontend", ["npm", "run", "build"], root / "frontend"),
        ("docker-config", ["docker", "compose", "-f", "deploy/docker-compose.yml", "-f", "deploy/docker-compose.full.yml", "config", "--quiet"], root),
    ]
    evidence = {"commit": commit, "started_at": datetime.now(timezone.utc).isoformat(), "steps": {}}
    for name, command, cwd in steps:
        log = output / (name + ".log")
        with log.open("w", encoding="utf-8") as stream:
            try:
                code = subprocess.run(command, cwd=cwd, stdout=stream, stderr=subprocess.STDOUT, timeout=900).returncode
            except (OSError, subprocess.TimeoutExpired) as exc:
                stream.write(type(exc).__name__)
                code = -1
        evidence["steps"][name] = {"command": command, "exit_code": code, "status": "PASS" if code == 0 else "FAIL", "log": log.name}
    evidence["finished_at"] = datetime.now(timezone.utc).isoformat()
    evidence["unchanged"] = git("rev-parse", "HEAD") == commit and not git("status", "--porcelain")
    evidence["status"] = "PASS" if evidence["unchanged"] and all(s["exit_code"] == 0 for s in evidence["steps"].values()) else "FAIL"
    (output / "evidence.json").write_text(json.dumps(evidence, indent=2), encoding="utf-8")
    return evidence
