// App versions ordered as the server orders them (DEVC-05, AppVersion.java): 1.6.0 < 1.7.0-rc.1 <
// 1.7.0-rc.2 < 1.7.0 < 1.10.0; a build part (+b.7) doesn't count. The status screen (R-19) uses it
// to say whether this app is below the server's minimum.

interface Version {
  numbers: [number, number, number];
  preRelease: string[];
}

const FORM = /^(\d{1,4})\.(\d{1,4})\.(\d{1,4})(?:-([0-9A-Za-z.-]{1,24}))?(?:\+.*)?$/;

function parse(text: string): Version | undefined {
  const m = FORM.exec(text);
  if (!m) return undefined;
  return {
    numbers: [Number(m[1]), Number(m[2]), Number(m[3])],
    preRelease: m[4] === undefined ? [] : m[4].split("."),
  };
}

function comparePart(a: string, b: string): number {
  const numeric = /^\d{1,9}$/;
  if (numeric.test(a) && numeric.test(b)) return Math.sign(Number(a) - Number(b));
  // A number comes before a word; words compare as text.
  if (numeric.test(a) !== numeric.test(b)) return numeric.test(a) ? -1 : 1;
  return a < b ? -1 : a > b ? 1 : 0;
}

/** Negative if a is older than b, positive if newer, 0 if the same; undefined if either isn't one. */
export function compareVersions(a: string, b: string): number | undefined {
  const x = parse(a);
  const y = parse(b);
  if (!x || !y) return undefined;
  for (const [i, n] of x.numbers.entries()) {
    const c = Math.sign(n - (y.numbers[i] ?? 0));
    if (c !== 0) return c;
  }
  // A pre-release comes before its release.
  if (x.preRelease.length === 0 || y.preRelease.length === 0) {
    return Math.sign(y.preRelease.length - x.preRelease.length);
  }
  for (const [i, part] of x.preRelease.entries()) {
    const other = y.preRelease[i];
    if (other === undefined) break;
    const c = comparePart(part, other);
    if (c !== 0) return c;
  }
  return Math.sign(x.preRelease.length - y.preRelease.length);
}
