"""Fail CI if a selected class silently disappears from the reactor."""
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[1]
selected = set((root / "scripts/core-tests.txt").read_text(encoding="utf-8").split())
if not selected:
    raise SystemExit("No core tests selected")
total = 0
for report in root.glob("mianjing-bay-*/target/surefire-reports/TEST-*.xml"):
    name = report.stem.split(".")[-1]
    if name not in selected:
        continue
    suite = ElementTree.parse(report).getroot()
    count = int(suite.get("tests", 0))
    if not count or any(int(suite.get(key, 0)) for key in ("failures", "errors", "skipped")):
        raise SystemExit("Incomplete core suite: " + name)
    total += count
    selected.remove(name)
if selected:
    raise SystemExit("Missing reports: " + ", ".join(sorted(selected)))
print("Core tests passed:", total)
