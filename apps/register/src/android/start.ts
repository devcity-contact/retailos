// Starts the Android shell's part of the register (REGA-09): opens the encrypted database and says
// whether it is ready, for App to show the problem screen if not. Loaded only on Android, so the
// Windows and browser builds never run the plugin. Enrollment and the rest of the bridge on Android
// come with their tasks; until then the start screen follows.
import type { DatabaseProblem } from "../shell";
import { AndroidDatabaseError, openAndroidDatabase } from "./database";
import { nativeSqlite } from "./native";

export type AndroidDatabase =
  { ready: true; schemaVersion: number } | { ready: false; problem: DatabaseProblem };

export async function startAndroid(): Promise<AndroidDatabase> {
  try {
    const { schemaVersion } = await openAndroidDatabase(nativeSqlite(), (bytes) =>
      crypto.getRandomValues(bytes),
    );
    return { ready: true, schemaVersion };
  } catch (error) {
    return {
      ready: false,
      problem: error instanceof AndroidDatabaseError ? error.problem : "FAILED",
    };
  }
}
