#!/usr/bin/env python3
"""Endpoint list check (CORE-15): the endpoints page tells the truth about the API.

Compares the committed OpenAPI documents (backend/openapi/*.json, generated from the code and checked
by OpenApiDocumentsIT) with the endpoint list behind ../Doc/endpoints.html (tools/build_endpoints.py in
the POS-Doc repository). It fails when
  * an endpoint is in the code but not on the list, or is listed as "planned": list it, or mark it
    status="building", in the same change;
  * an endpoint listed as "built" isn't in the code: it was removed or renamed, so change its line.
An endpoint listed as "building" may or may not be in the code yet: its task is under way.

Path parameters are compared by position only, so {id} and {productId} match.
The list is read with Python's parser, never run, so the check executes no code from another repository.

Usage: endpoint-list.py <build_endpoints.py> <openapi-directory>
"""
import ast
import json
import pathlib
import re
import sys

METHODS = {"get", "post", "put", "patch", "delete"}


def normalise(path):
    return re.sub(r"\{[^}]*\}", "{}", path)


def listed(source):
    """(METHOD, path) -> status, for every E("METHOD", "/path", ...) call in the list."""
    endpoints = {}
    for node in ast.walk(ast.parse(source)):
        if not (isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id == "E"):
            continue
        if len(node.args) < 2 or not all(isinstance(a, ast.Constant) for a in node.args[:2]):
            raise ValueError(f"line {node.lineno}: E(...) without a literal method and path")
        status = "planned"
        for keyword in node.keywords:
            if keyword.arg == "status":
                if not isinstance(keyword.value, ast.Constant):
                    raise ValueError(f"line {node.lineno}: status isn't a literal")
                status = keyword.value.value
        method, path = node.args[0].value.upper(), node.args[1].value
        endpoints[(method, normalise(path))] = (status, path)
    return endpoints


def implemented(directory):
    """(METHOD, path) -> path, for every operation in the OpenAPI documents."""
    endpoints = {}
    for document in sorted(pathlib.Path(directory).glob("*.json")):
        for path, item in json.loads(document.read_text(encoding="utf-8")).get("paths", {}).items():
            for method in item:
                if method in METHODS:
                    endpoints[(method.upper(), normalise(path))] = path
    return endpoints


def problems(listed_endpoints, implemented_endpoints):
    found = []
    for key, path in sorted(implemented_endpoints.items()):
        if key not in listed_endpoints:
            found.append(f"{key[0]} {path} is in the code but not in tools/build_endpoints.py: add its E(...) line"
                         ' with status="building".')
        elif listed_endpoints[key][0] == "planned":
            found.append(f'{key[0]} {path} is in the code but listed as "planned": mark it status="building".')
    for key, (status, path) in sorted(listed_endpoints.items()):
        if status == "built" and key not in implemented_endpoints:
            found.append(f'{key[0]} {path} is listed as "built" but isn\'t in the code: change or remove its line.')
    return found


def main(argv):
    if len(argv) != 3:
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        return 2
    listed_endpoints = listed(pathlib.Path(argv[1]).read_text(encoding="utf-8"))
    implemented_endpoints = implemented(argv[2])
    found = problems(listed_endpoints, implemented_endpoints)
    for problem in found:
        print(f"::error::{problem}")
    building = sum(1 for status, _ in listed_endpoints.values() if status != "planned")
    print(f"{len(implemented_endpoints)} endpoints in the code; {len(listed_endpoints)} listed, {building} of them"
          f" building or built; {len(found)} problems.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
