// The preload (REGA-01): runs isolated from the page, in the sandbox, and gives it `window.retailos`,
// the bridge's functions and nothing else: never ipcRenderer itself. A sandboxed preload can't load
// files of its own, so the channel names are written here; preload.test.ts keeps them in step with
// bridge.ts.
import type { Bridge } from "./bridge.js";
// A sandboxed preload is CommonJS, and this is how TypeScript writes its require.
// eslint-disable-next-line @typescript-eslint/no-require-imports
import electron = require("electron");

const { contextBridge, ipcRenderer } = electron;

const bridge: Bridge = {
  info: () => ipcRenderer.invoke("app:info"),
  device: () => ipcRenderer.invoke("device:status"),
  enroll: (code) => ipcRenderer.invoke("device:enroll", code),
  staff: () => ipcRenderer.invoke("signin:staff"),
  signIn: (userId, pin) => ipcRenderer.invoke("signin:pin", userId, pin),
  person: () => ipcRenderer.invoke("signin:person"),
  signOut: () => ipcRenderer.invoke("signin:out"),
  status: () => ipcRenderer.invoke("status:get"),
  testConnection: () => ipcRenderer.invoke("status:test"),
  settings: () => ipcRenderer.invoke("settings:get"),
  saveSettings: (settings) => ipcRenderer.invoke("settings:save", settings),
  lock: () => ipcRenderer.invoke("lock:get"),
  checkLock: () => ipcRenderer.invoke("lock:check"),
};

contextBridge.exposeInMainWorld("retailos", bridge);
