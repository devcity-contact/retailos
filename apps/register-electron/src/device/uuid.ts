// UUIDv7 for the facts this register creates (INV-05): 48 bits of Unix milliseconds, then random
// bits, with the version and variant set (RFC 9562), so ids sort by when they were made.
import { randomBytes } from "node:crypto";

export function uuidv7(now: Date = new Date()): string {
  const bytes = randomBytes(16);
  let ms = BigInt(now.getTime());
  for (let i = 5; i >= 0; i--) {
    bytes[i] = Number(ms & 0xffn);
    ms >>= 8n;
  }
  bytes[6] = 0x70 | ((bytes[6] ?? 0) & 0x0f);
  bytes[8] = 0x80 | ((bytes[8] ?? 0) & 0x3f);
  const hex = bytes.toString("hex");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}
