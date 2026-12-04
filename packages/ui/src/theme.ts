// Light, dark or the system's choice (WEB-06). The choice is kept on this device and applied as
// <html data-theme>, which switches the tokens (tokens/tokens.css). No relative imports: plain DOM.

export type ThemeChoice = "light" | "dark" | "system";

const STORAGE_KEY = "retailos.theme";

/** The choice kept on this device; "system" when none. */
export function storedTheme(): ThemeChoice {
  const saved = globalThis.localStorage?.getItem(STORAGE_KEY);
  return saved === "light" || saved === "dark" ? saved : "system";
}

/** What the screen shows now: the choice, or the system's when the choice is "system". */
export function effectiveTheme(choice: ThemeChoice = storedTheme()): "light" | "dark" {
  if (choice !== "system") {
    return choice;
  }
  return globalThis.matchMedia?.("(prefers-color-scheme: dark)").matches ? "dark" : "light";
}

/** Shows the theme and keeps the choice. Call applyTheme() once at start-up, before rendering. */
export function applyTheme(choice: ThemeChoice = storedTheme()): void {
  const root = globalThis.document?.documentElement;
  if (choice === "system") {
    globalThis.localStorage?.removeItem(STORAGE_KEY);
    delete root?.dataset["theme"];
  } else {
    globalThis.localStorage?.setItem(STORAGE_KEY, choice);
    if (root) root.dataset["theme"] = choice;
  }
}
