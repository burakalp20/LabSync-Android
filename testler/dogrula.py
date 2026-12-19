from pathlib import Path
import json
import os
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
runner = [str(root / "calistir.bat")] if os.name == "nt" else ["sh", str(root / "calistir.sh")]
cases = sorted((root / "testler").glob("*/komutlar.jsonl"))
if len(sys.argv) == 2:
    cases = [Path(sys.argv[1]).resolve() / "komutlar.jsonl"]
# Her senaryonun çıktısını beklenen JSON değerleriyle satır satır karşılaştırır.
total = 0
for case in cases:
    initial = case.with_name("baslangic.json")
    if not initial.exists() and len(sys.argv) == 1:
        initial = root / "testler/baslangic.json"
    expected_file = case.with_name("beklenen.jsonl")
    if not expected_file.exists():
        expected_file = case.with_name("sonuclar.jsonl")
    execution = subprocess.run(runner + [str(initial), str(case)],
                               capture_output=True, check=True, encoding="utf-8")
    actual = list(map(json.loads, execution.stdout.splitlines()))
    expected = list(map(json.loads, expected_file.read_text(encoding="utf-8-sig").splitlines()))
    if len(actual) != len(expected):
        raise AssertionError((case, len(actual), len(expected)))
    for n, (a, b) in enumerate(zip(actual, expected), 1):
        if a != b:
            raise AssertionError((case, n, a, b))
    total += len(actual)
    print(f"{case.parent.name}: {len(actual)}/{len(expected)} OK")

print(f"{len(cases)} scenarios, {total} results OK")
