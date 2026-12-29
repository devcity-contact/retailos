// The register window (REGA-01): the renderer is a web page with no Node, isolated from the preload,
// in Chromium's sandbox. ../Doc/security.html#register-security, ../Doc/architecture.html#register.
import type { BrowserWindowConstructorOptions } from "electron";

export function windowOptions(preload: string, packaged: boolean): BrowserWindowConstructorOptions {
  return {
    title: "RetailOS Register",
    width: 1280,
    height: 800,
    minWidth: 1024,
    minHeight: 640,
    show: false,
    backgroundColor: "#ffffff",
    autoHideMenuBar: true,
    webPreferences: {
      preload,
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      nodeIntegrationInWorker: false,
      nodeIntegrationInSubFrames: false,
      webSecurity: true,
      allowRunningInsecureContent: false,
      webviewTag: false,
      experimentalFeatures: false,
      navigateOnDragDrop: false,
      safeDialogs: true,
      spellcheck: false,
      // DevTools only when started from the repository.
      devTools: !packaged,
    },
  };
}
