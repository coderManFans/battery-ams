"""Extract observed test nodes from Maven Surefire XML; not proof of passing."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET

def nodes(root):
    result = set()
    for report in root.glob("backend/**/target/surefire-reports/TEST-*.xml"):
        module = report.parent.parent.parent
        for case in ET.parse(report).getroot().iter("testcase"):
            cls = case.get("classname", "").split("$")[0]
            name = case.get("name", "").split("[")[0].split("(")[0]
            source = module / "src/test/java" / (cls.replace(".", "/") + ".java")
            if source.is_file() and name:
                result.add(source.relative_to(root).as_posix() + "::" + name)
    return sorted(result)

if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    args = p.parse_args()
    for node in nodes(args.root.resolve()):
        print(node)
