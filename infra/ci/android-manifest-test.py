#!/usr/bin/env python3
"""Tests android-manifest.py (REGA-08). Usage: python3 infra/ci/android-manifest-test.py. CI runs it before the check."""
import importlib.util
import json
import pathlib
import sys
import unittest

# No __pycache__ next to the scripts in a working copy.
sys.dont_write_bytecode = True

spec = importlib.util.spec_from_file_location("android_manifest", pathlib.Path(__file__).with_name("android-manifest.py"))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

APP = (
    'android:allowBackup="false" android:dataExtractionRules="@xml/data_extraction_rules" '
    'android:usesCleartextTraffic="false" android:networkSecurityConfig="@xml/network_security_config"'
)


def manifest(app=APP, components=""):
    return f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.devcity.retailos.register">
  <application {app}>
    <activity android:name="com.devcity.retailos.register.MainActivity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN" /></intent-filter>
    </activity>
    <provider android:name="androidx.startup.InitializationProvider" android:exported="false" />
    {components}
  </application>
</manifest>"""


NETWORK = """<network-security-config>
  <base-config cleartextTrafficPermitted="false"><trust-anchors><certificates src="system" /></trust-anchors></base-config>
</network-security-config>"""

CAPACITOR = {
    "appId": "com.devcity.retailos.register",
    "server": {"androidScheme": "https", "cleartext": False},
    "android": {"allowMixedContent": False, "webContentsDebuggingEnabled": False},
}


class Manifest(unittest.TestCase):
    def test_the_hardened_manifest_passes(self):
        self.assertEqual(check.check_manifest(manifest()), [])

    def test_a_debuggable_release_fails(self):
        self.assertIn("the release build is debuggable", check.check_manifest(manifest(APP + ' android:debuggable="true"')))

    def test_cleartext_backup_and_transfer_must_be_off(self):
        problems = check.check_manifest(manifest('android:networkSecurityConfig="@xml/n"'))
        self.assertEqual(len(problems), 3)
        self.assertTrue(any("usesCleartextTraffic" in p for p in problems))
        self.assertTrue(any("allowBackup" in p for p in problems))
        self.assertTrue(any("data extraction" in p for p in problems))

    def test_another_exported_component_fails(self):
        problems = check.check_manifest(
            manifest(components='<receiver android:name="androidx.profileinstaller.ProfileInstallReceiver" android:exported="true" />')
        )
        self.assertEqual(problems, ["receiver androidx.profileinstaller.ProfileInstallReceiver is exported"])

    def test_an_intent_filter_without_exported_counts_as_exported(self):
        problems = check.check_manifest(
            manifest(components='<service android:name=".Sync"><intent-filter><action android:name="x" /></intent-filter></service>')
        )
        self.assertEqual(problems, ["service com.devcity.retailos.register.Sync is exported"])


class Network(unittest.TestCase):
    def test_https_only_passes(self):
        self.assertEqual(check.check_network(NETWORK), [])

    def test_cleartext_for_a_domain_fails(self):
        text = NETWORK.replace(
            "</network-security-config>",
            '<domain-config cleartextTrafficPermitted="true"><domain>10.0.2.2</domain></domain-config></network-security-config>',
        )
        self.assertEqual(check.check_network(text), ["network security config: <domain-config> allows cleartext"])

    def test_user_cas_only_in_debug(self):
        user = NETWORK.replace('<certificates src="system" />', '<certificates src="system" /><certificates src="user" />')
        self.assertEqual(check.check_network(user), ["network security config: user-added CAs are trusted in release"])
        debug = NETWORK.replace(
            "</network-security-config>",
            '<debug-overrides><trust-anchors><certificates src="user" /></trust-anchors></debug-overrides></network-security-config>',
        )
        self.assertEqual(check.check_network(debug), [])

    def test_no_base_config_fails(self):
        self.assertEqual(len(check.check_network("<network-security-config />")), 1)


class Capacitor(unittest.TestCase):
    def test_the_hardened_config_passes(self):
        self.assertEqual(check.check_capacitor(json.dumps(CAPACITOR)), [])

    def test_debugging_cleartext_mixed_content_and_a_server_url_fail(self):
        bad = {
            "server": {"androidScheme": "http", "cleartext": True, "url": "http://10.0.2.2:5173"},
            "android": {"allowMixedContent": True, "webContentsDebuggingEnabled": True},
        }
        self.assertEqual(len(check.check_capacitor(json.dumps(bad))), 5)


if __name__ == "__main__":
    unittest.main()
