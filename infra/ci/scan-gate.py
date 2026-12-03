"""Reads a scanner's JSON report, prints every finding, and fails on the ones that block a merge (SET-11).

    python scan-gate.py osv <report.json>      critical vulnerabilities (CVSS 9.0 or higher) block
    python scan-gate.py semgrep <report.json>  ERROR, HIGH and CRITICAL findings block
"""

import json
import sys

OSV_CRITICAL = 9.0
SEMGREP_BLOCKING = {"ERROR", "HIGH", "CRITICAL"}


def osv(report: dict) -> int:
    blocking = 0
    for result in report.get("results") or []:
        path = result["source"]["path"]
        for pkg in result.get("packages") or []:
            name, version = pkg["package"]["name"], pkg["package"]["version"]
            for group in pkg.get("groups") or []:
                ids = ", ".join(group.get("ids") or [])
                raw = group.get("max_severity") or ""
                score = float(raw) if raw else None
                blocks = score is not None and score >= OSV_CRITICAL
                blocking += blocks
                level = "BLOCKS" if blocks else "fix within 14 days" if score is None or score >= 7 else "listed"
                print(f"{level:>18}  {raw or '?':>4}  {name}@{version}  {ids}  ({path})")
    return blocking


def semgrep(report: dict) -> int:
    for err in report.get("errors") or []:
        print(f"semgrep error: {err.get('message', err)}", file=sys.stderr)
    blocking = 0
    for r in report.get("results") or []:
        severity = r["extra"].get("severity", "?")
        blocks = severity.upper() in SEMGREP_BLOCKING
        blocking += blocks
        message = (r["extra"].get("message") or "").strip().splitlines()
        print(f"{'BLOCKS' if blocks else 'listed':>6}  {severity:<8} {r['path']}:{r['start']['line']}  {r['check_id']}")
        if message:
            print(f"        {message[0]}")
    return blocking


def main() -> int:
    kind, path = sys.argv[1], sys.argv[2]
    with open(path, encoding="utf-8") as f:
        text = f.read().strip()
    if not text:
        # Both scanners print a JSON report even when they find nothing, so an empty one means the scan failed.
        print(f"::error::{kind}: the scanner wrote no report.")
        return 1
    report = json.loads(text)
    blocking = {"osv": osv, "semgrep": semgrep}[kind](report)
    if blocking:
        print(f"::error::{kind}: {blocking} finding(s) block the merge.")
        return 1
    print(f"{kind}: nothing blocks the merge.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
