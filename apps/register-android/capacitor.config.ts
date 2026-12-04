// The Android shell (WEB-08, ADR-003): Capacitor wraps the register UI's build (apps/register/dist)
// into an Android app. Hardening for release builds (no WebView debugging, minimal exported
// components) is REGA-08; ../Doc/security.html#register-security.
import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.devcity.retailos.register",
  appName: "RetailOS Register",
  webDir: "../register/dist",
  android: {
    // The UI is served from the app itself over https://localhost; never load plain HTTP content.
    allowMixedContent: false,
  },
  server: {
    androidScheme: "https",
    cleartext: false,
  },
};

export default config;
