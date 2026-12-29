// The register's heartbeat (REGA-05): every minute, and on "Test connection", it tells the server how
// it is (POST /sync/v1/heartbeat, DEVC-07) with its own token, and keeps what it learns for the status
// screen (R-19): whether it got through and how fast, how far its clock is off, the server's minimum
// app version, and its free disk. ../Doc/operations.html "Support console".
import { stat, statfs } from "node:fs/promises";
import { join } from "node:path";
import { z } from "zod";
import { ServerError, type DeviceServer, type ServerProblem } from "./server.js";
import { compareVersions } from "./version.js";

/** Free disk space and the register's own data, in MB; null where it can't be read. */
export interface Storage {
  freeMb: number | null;
  databaseMb: number | null;
}

/**
 * Whether the last heartbeat got through: ONLINE, CHECKING before the first answer, or why not.
 * NOT_ENROLLED until the register is set up.
 */
export type ConnectionState = "CHECKING" | "ONLINE" | ServerProblem;

/** What the status screen shows. Times are ISO-8601. */
export interface RegisterStatus {
  connection: {
    state: ConnectionState;
    /** When it last tried; null before the first try. */
    checkedAt: string | null;
    /** How long the last answer took, when it got one. */
    latencyMs: number | null;
    /** The last time it got through; null if never since the app started. */
    lastOnlineAt: string | null;
  };
  /** How far this computer's clock is ahead of the server's (negative: behind); null until known. */
  clockSkewMs: number | null;
  storage: Storage;
  app: {
    version: string;
    /** The oldest version the server works with; null for none, or not known yet. */
    minimumVersion: string | null;
    belowMinimum: boolean;
  };
}

/** Every minute while the app runs: the server counts a register online for 5 (DEVC-07). */
export const HEARTBEAT_EVERY_MS = 60_000;

const MB = 1024 * 1024;

/** Free space on the data folder's disk, and the size of register.db with its WAL. */
export async function storageOf(dataDir: string): Promise<Storage> {
  let freeMb: number | null = null;
  try {
    const fs = await statfs(dataDir);
    freeMb = Math.floor((Number(fs.bavail) * Number(fs.bsize)) / MB);
  } catch {
    // The folder isn't there, or the disk can't be read: not known.
  }
  let bytes = 0;
  let found = false;
  for (const name of ["register.db", "register.db-wal"]) {
    try {
      bytes += (await stat(join(dataDir, name))).size;
      found = true;
    } catch {
      // Not there (no WAL yet, or no database).
    }
  }
  return { freeMb, databaseMb: found ? Math.round((bytes / MB) * 10) / 10 : null };
}

const answer = z.object({
  minimumAppVersion: z.string().max(60).nullish(),
  serverTime: z.iso.datetime({ offset: true }),
});

export interface HeartbeatDeps {
  /** The register's calls as itself; undefined until it is enrolled. */
  server: () => DeviceServer | undefined;
  storage: () => Promise<Storage>;
  appVersion: string;
  now?: () => Date;
  /** A clock that only goes forward, for how long a call took. */
  elapsed?: () => number;
}

export class Heartbeat {
  private readonly now: () => Date;
  private readonly elapsed: () => number;
  private state: ConnectionState = "CHECKING";
  private checkedAt: Date | null = null;
  private latencyMs: number | null = null;
  private lastOnlineAt: Date | null = null;
  private clockSkewMs: number | null = null;
  private minimumVersion: string | null = null;
  private storage: Storage = { freeMb: null, databaseMb: null };
  private beating: Promise<RegisterStatus> | undefined;
  private timer: ReturnType<typeof setInterval> | undefined;

  constructor(private readonly deps: HeartbeatDeps) {
    this.now = deps.now ?? (() => new Date());
    this.elapsed = deps.elapsed ?? (() => performance.now());
  }

  /** Beats now and then every minute, until stop(). */
  start(every = HEARTBEAT_EVERY_MS): void {
    if (this.timer) return;
    void this.beat();
    this.timer = setInterval(() => void this.beat(), every);
  }

  stop(): void {
    clearInterval(this.timer);
    this.timer = undefined;
  }

  /** What it knows now. */
  status(): RegisterStatus {
    const below =
      this.minimumVersion !== null &&
      (compareVersions(this.deps.appVersion, this.minimumVersion) ?? 0) < 0;
    return {
      connection: {
        state: this.state,
        checkedAt: this.checkedAt?.toISOString() ?? null,
        latencyMs: this.latencyMs,
        lastOnlineAt: this.lastOnlineAt?.toISOString() ?? null,
      },
      clockSkewMs: this.clockSkewMs,
      storage: this.storage,
      app: {
        version: this.deps.appVersion,
        minimumVersion: this.minimumVersion,
        belowMinimum: below,
      },
    };
  }

  /** Sends a heartbeat now; one at a time, so a second ask waits for the first's answer. */
  beat(): Promise<RegisterStatus> {
    this.beating ??= this.send().finally(() => {
      this.beating = undefined;
    });
    return this.beating;
  }

  private async send(): Promise<RegisterStatus> {
    this.storage = await this.deps.storage().catch(() => ({ freeMb: null, databaseMb: null }));
    const server = this.deps.server();
    const sentAt = this.now();
    this.checkedAt = sentAt;
    if (!server) {
      this.state = "NOT_ENROLLED";
      this.latencyMs = null;
      return this.status();
    }
    const started = this.elapsed();
    try {
      // Nothing is queued until sales are sent (PUSH tasks), and there's no printer yet.
      const reply = await server.request<unknown>("POST", "/sync/v1/heartbeat", {
        queueDepth: 0,
        blockedItems: 0,
        ...(this.storage.freeMb === null ? {} : { freeDiskMb: this.storage.freeMb }),
        sentAt: sentAt.toISOString(),
      });
      const took = Math.max(0, Math.round(this.elapsed() - started));
      const body = reply.ok ? answer.safeParse(reply.body) : undefined;
      if (!body?.success) {
        this.state = "FAILED";
        this.latencyMs = null;
        return this.status();
      }
      this.state = "ONLINE";
      this.latencyMs = took;
      this.lastOnlineAt = this.now();
      // The server read its clock about halfway through the call.
      this.clockSkewMs = Math.round(sentAt.getTime() + took / 2 - Date.parse(body.data.serverTime));
      this.minimumVersion = body.data.minimumAppVersion || null;
    } catch (error) {
      this.state = error instanceof ServerError ? error.problem : "FAILED";
      this.latencyMs = null;
    }
    return this.status();
  }
}
