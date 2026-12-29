// Answers the bridge's channels (REGA-01), and only from the register's own page: a frame from
// anywhere else (it should never load, but if it did) gets an error, not an answer.
import type { IpcMain, IpcMainInvokeEvent } from "electron";
import { CHANNELS, type Bridge } from "./bridge.js";
import { isAppUrl } from "./origin.js";

/** The main process's side of each bridge function. */
export type Handlers = {
  [K in keyof Bridge]: (
    ...args: Parameters<Bridge[K]>
  ) => ReturnType<Bridge[K]> | Awaited<ReturnType<Bridge[K]>>;
};

export function fromApp(event: Pick<IpcMainInvokeEvent, "senderFrame">): boolean {
  const frame = event.senderFrame;
  return frame !== null && frame.parent === null && isAppUrl(frame.url);
}

export function answerBridge(ipc: Pick<IpcMain, "handle">, handlers: Handlers): void {
  for (const name of Object.keys(CHANNELS) as (keyof Bridge)[]) {
    const handler = handlers[name] as (...args: unknown[]) => unknown;
    ipc.handle(CHANNELS[name], (event, ...args: unknown[]) => {
      if (!fromApp(event)) throw new Error(`Refused ${CHANNELS[name]}: not the register's page`);
      return handler(...args);
    });
  }
}
