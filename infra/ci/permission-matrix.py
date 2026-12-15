#!/usr/bin/env python3
"""Compares the permission matrix on ../Doc/security.html#rbac with shared/test-vectors/permission-matrix.json (AUTZ-08).

Usage: python3 infra/ci/permission-matrix.py <security.html> <permission-matrix.json>

PermissionMatrixIT checks every built-in role against the JSON file, as the database seeds the roles
and IamApi answers; this checks the file against the page, so the page, the file and the code agree.
Each cell is compared as its text: a tick, a tick with a note such as "(limit)", "branch only", or
nothing. A row naming several permissions, such as tenant.settings and tenant.modules, counts for
each of them.
"""
import html
import json
import pathlib
import re
import sys


def text(cell):
    """A cell's text without tags, with entities read and spaces collapsed."""
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", "", cell))).strip()


def from_page(page):
    """(roles, {permission: [cell per role]}) from the matrix table after the rbac heading."""
    start = page.find('id="rbac"')
    if start < 0:
        raise ValueError('no id="rbac" heading')
    table = page[start:page.index("</table>", start)]
    header = re.search(r"<thead>(.*?)</thead>", table, re.S)
    if header is None:
        raise ValueError("the matrix has no header row")
    roles = [text(cell) for cell in re.findall(r"<th[^>]*>(.*?)</th>", header.group(1), re.S)][1:]
    grants = {}
    body = re.search(r"<tbody>(.*?)</tbody>", table, re.S)
    for row in re.findall(r"<tr>(.*?)</tr>", body.group(1) if body else "", re.S):
        cells = re.findall(r"<td[^>]*>(.*?)</td>", row, re.S)
        if not cells:
            continue
        permissions = [text(code) for code in re.findall(r"<code>(.*?)</code>", cells[0], re.S)]
        values = [text(cell) for cell in cells[1:]]
        for permission in permissions:
            grants[permission] = values
    return roles, grants


def problems(page_roles, page_grants, matrix):
    """What differs between the page and the file, one line each; nothing when they agree."""
    found = []
    if matrix.get("roles") != page_roles:
        found.append(f"roles: the page has {page_roles}, the file {matrix.get('roles')}")
    file_grants = matrix.get("grants", {})
    for permission in sorted(set(page_grants) | set(file_grants)):
        if permission not in file_grants:
            found.append(f"{permission}: on the page, not in the file")
        elif permission not in page_grants:
            found.append(f"{permission}: in the file, not on the page")
        elif file_grants[permission] != page_grants[permission]:
            found.append(f"{permission}: the page has {page_grants[permission]}, the file {file_grants[permission]}")
    return found


def main(args):
    if len(args) != 2:
        print(__doc__.splitlines()[2], file=sys.stderr)
        return 2
    roles, grants = from_page(pathlib.Path(args[0]).read_text(encoding="utf-8"))
    matrix = json.loads(pathlib.Path(args[1]).read_text(encoding="utf-8"))
    found = problems(roles, grants, matrix)
    for problem in found:
        print(f"::error::Permission matrix: {problem}")
    print(f"{len(grants)} permissions x {len(roles)} roles on the page; {len(found)} problems.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
