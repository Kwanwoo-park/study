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

def check(old, new, retired=None):
    errors = []
    active_features = {feature for features, _ in new.values() for feature in features}
    for key, (features, params) in old.items():
        if key not in new:
            # Only explicitly retired, capability-gated routes may disappear.
            # A feature still advertised by any operation remains supported.
            name = f"{key[0].upper()} {key[1]}"
            retirement = (retired or {}).get(name)
            if retirement and features == {retirement} and retirement not in active_features:
                continue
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

def verify_value(value, schema, at, schemas):
    if value is None and schema.get("nullable"):
        return
    if "$ref" in schema:
        verify_value(value, schemas[schema["$ref"].split("/")[-1]], at, schemas)
        return
    for required in schema.get("allOf", []):
        verify_value(value, required, at, schemas)
    types = {"integer": (int,), "number": (int, float), "string": (str,),
             "boolean": (bool,), "object": (dict,), "array": (list,)}
    if type(value) not in types[schema["type"]]:
        raise ValueError(f"{at} expected {schema['type']}")
    if "enum" in schema and value not in schema["enum"]:
        raise ValueError(f"{at} expected {schema['enum']}")
    if isinstance(value, dict):
        missing = set(schema.get("required", [])) - value.keys()
        if missing:
            raise ValueError(f"{at} missing {sorted(missing)}")
        for key, field in schema.get("properties", {}).items():
            if key in value:
                verify_value(value[key], field, f"{at}.{key}", schemas)
    elif isinstance(value, list):
        for index, item in enumerate(value):
            verify_value(item, schema["items"], f"{at}[{index}]", schemas)


def validate_examples(document):
    schemas = document.get("components", {}).get("schemas", {})
    for path in ["/api/member/search", "/api/mobile/push/notifications/{id}",
                 "/api/studio/notes/{id}", "/api/studio/rooms/{code}"]:
        media = document["paths"][path]["get"]["responses"]["200"]["content"]["application/json"]
        verify_value(media["example"], media["schema"], path, schemas)


if __name__ == "__main__":
    validate_examples(spec)
    base = os.environ.get("MOBILE_BASE_SHA", "")
    if not base:
        base = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    if not re.fullmatch(r"[0-9a-f]{40}", base):
        raise SystemExit("Expected a full commit id")
    problems = []
    if base != "0" * 40:
        previous = subprocess.check_output(["git", "show", base + ":" + file], cwd=root)
        problems = check(operations(json.loads(previous)), operations(spec), spec.get("x-retired-operations"))
    mobile = root.parent / "KwanwooApp/shared/src/androidHostTest/resources/mobile.openapi.json"
    if mobile.exists() and json.loads(mobile.read_text()) != spec:
        problems.append("Mobile and server contract fixtures differ")
    if problems:
        raise SystemExit("\n".join(problems))
    print(f"{len(operations(spec))} declared operations checked")
