#!/usr/bin/env python3
"""Checks the Android register's release build is hardened (REGA-08, ../Doc/security.html#register-security).

Usage: python3 infra/ci/android-manifest.py <android project dir>
Run after `./gradlew assembleRelease`. It reads the merged release manifest, the network security
config and the Capacitor config the build packaged, and fails on: a debuggable release, cleartext
traffic allowed anywhere, backups or device transfer of the app's data, an exported component other
than the launcher activity, or WebView debugging or cleartext turned on in the Capacitor config.
"""
import json
import pathlib
import sys
import xml.etree.ElementTree as ET

# No __pycache__ next to the scripts in a working copy.
sys.dont_write_bytecode = True

A = "{http://schemas.android.com/apk/res/android}"
APP_ID = "com.devcity.retailos.register"
# The one component another app may start: the launcher. Each entry says why it is exported.
EXPORTED = {f"{APP_ID}.MainActivity": "the launcher activity"}
COMPONENTS = ("activity", "activity-alias", "service", "receiver", "provider")


def full_name(name: str) -> str:
    return APP_ID + name if name.startswith(".") else name


def check_manifest(text: str) -> list[str]:
    problems = []
    root = ET.fromstring(text)
    app = root.find("application")
    if app is None:
        return ["the manifest has no <application>"]
    if app.get(A + "debuggable") == "true":
        problems.append("the release build is debuggable")
    if app.get(A + "usesCleartextTraffic") != "false":
        problems.append('<application> must set android:usesCleartextTraffic="false"')
    if not app.get(A + "networkSecurityConfig"):
        problems.append("<application> must name a network security config")
    if app.get(A + "allowBackup") != "false":
        problems.append('<application> must set android:allowBackup="false"')
    if not app.get(A + "dataExtractionRules"):
        problems.append("<application> must name data extraction rules (no device transfer)")
    for kind in COMPONENTS:
        for component in app.iter(kind):
            name = full_name(component.get(A + "name", ""))
            exported = component.get(A + "exported")
            # Without android:exported, a component with an intent filter is exported.
            if exported == "true" or (exported is None and component.find("intent-filter") is not None):
                if name not in EXPORTED:
                    problems.append(f"{kind} {name} is exported")
    return problems


def check_network(text: str) -> list[str]:
    problems = []
    root = ET.fromstring(text)
    base = root.find("base-config")
    if base is None or base.get("cleartextTrafficPermitted") != "false":
        problems.append('network security config: <base-config cleartextTrafficPermitted="false"> is missing')
    for config in root.iter():
        if config.get("cleartextTrafficPermitted") == "true":
            problems.append(f"network security config: <{config.tag}> allows cleartext")
    for certificates in root.iter("certificates"):
        if certificates.get("src") == "user" and not any(
            certificates in debug.iter() for debug in root.iter("debug-overrides")
        ):
            problems.append("network security config: user-added CAs are trusted in release")
    return problems


def check_capacitor(text: str) -> list[str]:
    problems = []
    config = json.loads(text)
    server = config.get("server", {})
    android = config.get("android", {})
    if server.get("cleartext") is True:
        problems.append("capacitor config: server.cleartext is true")
    if server.get("url"):
        problems.append("capacitor config: server.url loads the UI from a server, not the app")
    if server.get("androidScheme", "https") != "https":
        problems.append("capacitor config: server.androidScheme isn't https")
    if android.get("allowMixedContent") is True:
        problems.append("capacitor config: android.allowMixedContent is true")
    if android.get("webContentsDebuggingEnabled") is True:
        problems.append("capacitor config: android.webContentsDebuggingEnabled is true")
    return problems


def find_one(base: pathlib.Path, patterns: list[str]) -> pathlib.Path:
    for pattern in patterns:
        found = sorted(base.glob(pattern))
        if found:
            return found[0]
    raise SystemExit(f"Not found under {base}: {' or '.join(patterns)} (run ./gradlew assembleRelease first)")


def main(project: str) -> int:
    app = pathlib.Path(project) / "app"
    manifest = find_one(
        app / "build" / "intermediates",
        ["merged_manifests/release/**/AndroidManifest.xml", "merged_manifest/release/**/AndroidManifest.xml"],
    )
    network = app / "src" / "main" / "res" / "xml" / "network_security_config.xml"
    capacitor = app / "src" / "main" / "assets" / "capacitor.config.json"
    problems = (
        check_manifest(manifest.read_text(encoding="utf-8"))
        + check_network(network.read_text(encoding="utf-8"))
        + check_capacitor(capacitor.read_text(encoding="utf-8"))
    )
    for problem in problems:
        print(f"::error::{problem}")
    if not problems:
        print(f"Release hardening holds ({manifest.relative_to(app)}).")
    return 1 if problems else 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    sys.exit(main(sys.argv[1]))
