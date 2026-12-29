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
};

contextBridge.exposeInMainWorld("retailos", bridge);
