"""Fail CI if a selected class silently disappears from the reactor."""
import argparse
from pathlib import Path
from xml.etree import ElementTree

parser = argparse.ArgumentParser()
parser.add_argument("--since", type=Path, help="Only accept reports written after this build marker")
marker = parser.parse_args().since
start = marker.stat().st_mtime_ns if marker else None
root = Path(__file__).resolve().parents[1]
selected = set((root / "scripts/core-tests.txt").read_text(encoding="utf-8").split())
if not selected:
    raise SystemExit("No core tests selected")
total = 0
for report in root.glob("mianjing-bay-*/target/surefire-reports/TEST-*.xml"):
    name = report.stem.split(".")[-1]
    if name not in selected:
        continue
    if start is not None and report.stat().st_mtime_ns < start:
        raise SystemExit("Stale core report: " + name)
    suite = ElementTree.parse(report).getroot()
    count = int(suite.get("tests", 0))
    if not count or any(int(suite.get(key, 0)) for key in ("failures", "errors", "skipped")):
        raise SystemExit("Incomplete core suite: " + name)
    total += count
    selected.remove(name)
if selected:
    raise SystemExit("Missing reports: " + ", ".join(sorted(selected)))
print("Core tests passed:", total)
