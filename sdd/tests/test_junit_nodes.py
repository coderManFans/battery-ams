import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from scripts.junit_nodes import nodes

class JUnitNodesTests(unittest.TestCase):
    def test_reports(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            module=root/"backend/asset-service"
            source=module/"src/test/java/example/AssetTest.java"
            source.parent.mkdir(parents=True)
            source.touch()
            report=module/"target/surefire-reports/TEST-example.AssetTest.xml"
            report.parent.mkdir(parents=True)
            report.write_text('<testsuite><testcase classname="example.AssetTest" name="check[1]"/><testcase classname="example.AssetTest" name="check[2]"><failure/></testcase><testcase classname="example.Missing" name="other"/></testsuite>')
            self.assertEqual(["backend/asset-service/src/test/java/example/AssetTest.java::check"],nodes(root))
    def test_empty(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual([],nodes(Path(tmp)))
