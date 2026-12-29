// The Android shell (WEB-08, ADR-003): Capacitor wraps the register UI's build (apps/register/dist)
// into an Android app, hardened for release (REGA-08, ../Doc/security.html#register-security): https
// only, no mixed content, WebView debugging only in debug builds (MainActivity enforces it too). The
// manifest and network_security_config.xml do the rest; infra/ci/android-manifest.py checks them.
import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.devcity.retailos.register",
  appName: "RetailOS Register",
  webDir: "../register/dist",
  android: {
    // The UI is served from the app itself over https://localhost; never load plain HTTP content.
    allowMixedContent: false,
    // Off here; MainActivity turns it on in debuggable (debug) builds only.
    webContentsDebuggingEnabled: false,
  },
  server: {
    androidScheme: "https",
    cleartext: false,
  },
  plugins: {
    // The register's encrypted database (REGA-09): SQLCipher, with the passphrase kept by the plugin
    // in EncryptedSharedPreferences under an Android Keystore master key. No biometric prompt: a till
    // is shared by the staff on shift.
    CapacitorSQLite: {
      androidIsEncryption: true,
      androidBiometric: { biometricAuth: false },
    },
  },
};

export default config;
