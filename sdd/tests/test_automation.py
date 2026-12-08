import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "sdd"))
from scripts.validate import validate
from scripts.evidence import verify
from cli import new_change, archive_readiness

class AutomationTests(unittest.TestCase):
    def test_repository(self):
        result = validate(ROOT)
        self.assertEqual([], result["errors"])
        self.assertTrue(result["warnings"])
        self.assertTrue(validate(ROOT, strict=True)["errors"])

    def test_fixture_mutations(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            shutil.copytree(ROOT / "sdd", root / "sdd")
            idx = json.loads((root / "sdd/specs/index.json").read_text())
            for entry in idx["domains"].values():
                for path in entry["source_paths"] + entry["test_paths"]:
                    (root / path).mkdir(parents=True, exist_ok=True)
            for trace in (root / "sdd/changes").glob("*/*/traceability.json"):
                for item in json.loads(trace.read_text())["rules"].values():
                    for node in item["tests"]:
                        relative = node.partition("::")[0]
                        source = ROOT / relative
                        self.assertTrue(source.is_file(), relative)
                        target = root / relative
                        target.parent.mkdir(parents=True, exist_ok=True)
                        shutil.copy2(source, target)
            with patch("scripts.validate.subprocess.run") as run:
                run.return_value.returncode = 0
                self.assertFalse(validate(root)["errors"])
                p = root / "sdd/specs/domains/workorder/spec.md"
                original = p.read_text()
                p.write_text(original + "\n- WO-BR-001 duplicate\n")
                self.assertTrue(any("Duplicate rule" in e for e in validate(root)["errors"]))
                p.write_text(original)
                meta = root / "sdd/changes/active/CHG-20261203-003/change.json"
                obj = json.loads(meta.read_text())
                obj.update(status="verified", verification="PASS")
                meta.write_text(json.dumps(obj))
                self.assertTrue(any("Observation must remain" in e for e in validate(root)["errors"]))
                obj.update(status="proposed", verification="NOT_RUN")
                meta.write_text(json.dumps(obj))
                with patch("cli.subprocess.check_output", return_value="a"*40):
                    record = new_change(root,"CHG-20261203-999","test",["workorder"],["WO-BR-001"])
                    with self.assertRaisesRegex(ValueError, "Overlapping"):
                        new_change(root,"CHG-20261203-998","test",["workorder"],["WO-BR-001"])
                    self.assertEqual("proposed", record["status"])
                    self.assertFalse(archive_readiness(root,record["id"])["ready"])

    def test_evidence(self):
        for codes, expected in [([0,0,0],"PASS"),([0,1,0],"FAIL")]:
            with tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)/"repo"
                root.mkdir()
                with patch("scripts.evidence.subprocess.check_output", side_effect=lambda args, **kw: "a"*40 if "rev-parse" in args else ""), patch("scripts.evidence.subprocess.run") as run:
                    from subprocess import CompletedProcess
                    run.side_effect = [CompletedProcess([], c) for c in codes]
                    result = verify(root,Path(tmp)/"evidence")
                    self.assertEqual(expected,result["status"])
                    self.assertEqual({"backend","frontend","docker-config"},set(result["steps"]))

    def test_dirty_checkout(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)/"repo"
            root.mkdir()
            with patch("scripts.evidence.subprocess.check_output",return_value="dirty"):
                with self.assertRaisesRegex(ValueError,"clean checkout"):
                    verify(root,Path(tmp)/"evidence")
