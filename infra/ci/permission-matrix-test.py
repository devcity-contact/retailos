#!/usr/bin/env python3
"""Tests permission-matrix.py (AUTZ-08). Usage: python3 infra/ci/permission-matrix-test.py. CI runs it before the check."""
import importlib.util
import pathlib
import sys
import unittest

# No __pycache__ next to the scripts in a working copy.
sys.dont_write_bytecode = True

spec = importlib.util.spec_from_file_location("permission_matrix", pathlib.Path(__file__).with_name("permission-matrix.py"))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

PAGE = """
<h2 id="other">Something else</h2>
<table><thead><tr><th>Not this</th></tr></thead></table>
<h2 id="rbac">Authorisation and permission matrix</h2>
<table>
<thead><tr><th>Permission</th><th class="c">Owner</th><th class="c">Cashier</th></tr></thead>
<tbody>
<tr><td><code>sale.create</code></td><td class="c">✓</td><td class="c">✓ (own, reason)</td></tr>
<tr><td><code>tenant.settings</code>, <code>tenant.modules</code></td><td class="c">✓</td><td class="c"></td></tr>
</tbody>
</table>
"""

MATRIX = {
    "roles": ["Owner", "Cashier"],
    "grants": {
        "sale.create": ["✓", "✓ (own, reason)"],
        "tenant.settings": ["✓", ""],
        "tenant.modules": ["✓", ""],
    },
}


def run(matrix):
    roles, grants = check.from_page(PAGE)
    return check.problems(roles, grants, matrix)


class PermissionMatrixTest(unittest.TestCase):

    def test_the_page_and_the_file_agree(self):
        self.assertEqual(run(MATRIX), [])

    def test_a_row_naming_two_permissions_counts_for_both(self):
        roles, grants = check.from_page(PAGE)
        self.assertEqual(roles, ["Owner", "Cashier"])
        self.assertEqual(grants["tenant.modules"], ["✓", ""])

    def test_a_cell_that_differs_fails(self):
        changed = {**MATRIX, "grants": {**MATRIX["grants"], "sale.create": ["✓", "✓"]}}
        self.assertEqual(len(run(changed)), 1)

    def test_a_permission_missing_from_either_side_fails(self):
        fewer = {**MATRIX, "grants": {k: v for k, v in MATRIX["grants"].items() if k != "tenant.modules"}}
        more = {**MATRIX, "grants": {**MATRIX["grants"], "audit.view": ["✓", ""]}}
        self.assertIn("tenant.modules: on the page, not in the file", run(fewer))
        self.assertIn("audit.view: in the file, not on the page", run(more))

    def test_roles_in_another_order_fail(self):
        self.assertEqual(len(run({**MATRIX, "roles": ["Cashier", "Owner"]})), 1)

    def test_a_page_without_the_matrix_fails(self):
        with self.assertRaises(ValueError):
            check.from_page("<h2>No matrix</h2>")


if __name__ == "__main__":
    unittest.main()
