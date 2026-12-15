#!/usr/bin/env python3
"""Tests endpoint-list.py (CORE-15). Usage: python3 infra/ci/endpoint-list-test.py. CI runs it before the check."""
import importlib.util
import json
import pathlib
import sys
import tempfile
import unittest

# No __pycache__ next to the scripts in a working copy.
sys.dont_write_bytecode = True

spec = importlib.util.spec_from_file_location("endpoint_list", pathlib.Path(__file__).with_name("endpoint-list.py"))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

LIST = '''
E("GET", "/api/v1/.well-known/jwks.json", "Signing keys", "public", task="AUTN-03", status="building")
E("GET", "/api/v1/products/{productId}", "A product", "user", task="CAT-02", status="built")
E("POST", "/api/v1/products", "Add a product", "user", task="CAT-02")
'''


def run(paths):
    with tempfile.TemporaryDirectory() as directory:
        pathlib.Path(directory, "api.json").write_text(json.dumps({"paths": paths}), encoding="utf-8")
        return check.problems(check.listed(LIST), check.implemented(directory))


class EndpointListTest(unittest.TestCase):

    def test_the_code_and_the_list_agree(self):
        self.assertEqual(run({"/api/v1/.well-known/jwks.json": {"get": {}}, "/api/v1/products/{id}": {"get": {}}}), [])

    def test_a_building_endpoint_may_be_missing_from_the_code(self):
        self.assertEqual(run({"/api/v1/products/{id}": {"get": {}}}), [])

    def test_an_endpoint_missing_from_the_list_fails(self):
        found = run({"/api/v1/products/{id}": {"get": {}}, "/api/v1/brands": {"get": {}}})
        self.assertEqual(len(found), 1)
        self.assertIn("GET /api/v1/brands is in the code but not in tools/build_endpoints.py", found[0])

    def test_a_planned_endpoint_in_the_code_fails(self):
        found = run({"/api/v1/products/{id}": {"get": {}}, "/api/v1/products": {"post": {}}})
        self.assertEqual(found, ['POST /api/v1/products is in the code but listed as "planned": mark it status="building".'])

    def test_a_built_endpoint_missing_from_the_code_fails(self):
        found = run({"/api/v1/.well-known/jwks.json": {"get": {}}})
        self.assertEqual(len(found), 1)
        self.assertIn('GET /api/v1/products/{productId} is listed as "built" but isn\'t in the code', found[0])

    def test_methods_are_compared_one_by_one(self):
        found = run({"/api/v1/products/{id}": {"get": {}, "delete": {}, "parameters": []}})
        self.assertEqual(len(found), 1)
        self.assertIn("DELETE /api/v1/products/{id} is in the code but not", found[0])

    def test_a_list_it_cannot_read_without_running_fails(self):
        with self.assertRaises(ValueError):
            check.listed('E(method, "/api/v1/x", "x", "user", task="X-01")')


if __name__ == "__main__":
    unittest.main(verbosity=2)
