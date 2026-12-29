// The checksum function (REGA-09) against the FIPS 180-4 examples and multi-block, non-ASCII text.
import { describe, expect, it } from "vitest";
import { sha256Hex } from "./sha256.js";

describe("SHA-256", () => {
  it.each([
    ["", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"],
    ["abc", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"],
    [
      "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq",
      "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
    ],
    ["a".repeat(1000), "41edece42d63e8d9bf515a9ba6932e1c20cbc9f5a5d134645adb5db1b9737ea3"],
    ["රෙජිස්ටරය · பதிவேடு 🧾", "09d19b784ae40a221935aa6867b687862a74d3dbf363b247409768364d92196a"],
  ])("hashes %j", (text, hex) => {
    expect(sha256Hex(text)).toBe(hex);
  });
});
