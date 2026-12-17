"""Compare declared mobile operations before packaging. Run the Spring mapping test as well."""
import json
import os
import re
import subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[1]
file = "docs/mobile.openapi.json"
spec = json.loads((root / file).read_text())

def operations(document):
    result = {}
    for path, operations in document["paths"].items():
        for method, operation in operations.items():
            params = {(p["in"], p["name"]): p.get("required", False) for p in operation.get("parameters", [])}
            result[method, path] = (set(operation.get("x-mobile-features", [])), params)
    return result

def check(old, new):
    errors = []
    for key, (features, params) in old.items():
        if key not in new:
            errors.append(f"Removed mobile route {key}")
            continue
        current, updated = new[key]
        if features - current:
            errors.append(f"Removed feature {key} {sorted(features - current)}")
        for name, required in updated.items():
            if required and not params.get(name):
                errors.append(f"New required parameter {key} {name}")
        for name in params.keys() - updated.keys():
            errors.append(f"Removed parameter {key} {name}")
    return errors

if __name__ == "__main__":
    base = os.environ.get("MOBILE_BASE_SHA", "")
    if not base:
        base = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    if not re.fullmatch(r"[0-9a-f]{40}", base):
        raise SystemExit("Expected a full commit id")
    problems = []
    if base != "0" * 40:
        previous = subprocess.check_output(["git", "show", base + ":" + file], cwd=root)
        problems = check(operations(json.loads(previous)), operations(spec))
    mobile = root.parent / "KwanwooApp/shared/src/androidHostTest/resources/mobile.openapi.json"
    if mobile.exists() and json.loads(mobile.read_text()) != spec:
        problems.append("Mobile and server contract fixtures differ")
    if problems:
        raise SystemExit("\n".join(problems))
    print(f"{len(operations(spec))} declared operations checked")
