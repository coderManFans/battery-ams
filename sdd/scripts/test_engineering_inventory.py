import tempfile
import unittest
from pathlib import Path
from engineering_inventory import inventory

class InventoryTest(unittest.TestCase):
    def test_reports_candidates_in_production_sources_only(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "backend/demo/src/main/java/Demo.java"
            source.parent.mkdir(parents=True)
            source.write_text("JdbcTemplate jdbc;\nMap<String, Object> row;\nString q = \"SELECT * FROM t\";\n" + "x" * 161, encoding="utf-8")
            test = root / "backend/demo/src/test/java/Test.java"
            test.parent.mkdir(parents=True)
            test.write_text("JdbcTemplate jdbc;", encoding="utf-8")
            findings = inventory(root)
            self.assertEqual({f["rule"] for f in findings}, {"jdbc_reference", "weak_map", "select_star", "long_line"})
            self.assertEqual(len(findings), 4)
            self.assertTrue(all(f["path"].endswith("Demo.java") for f in findings))

if __name__ == "__main__":
    unittest.main()
