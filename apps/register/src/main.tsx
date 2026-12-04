// Entry of the register UI (WEB-08), the same in the Windows and Android shells.
import { applyTheme, storedTheme } from "@retailos/ui";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import "./i18n";
import "./styles.css";

// Shops are bright, so the register is light unless dark was picked on this device
// (../Doc/ui-design.html, colour). Device settings (R-20, REGA-06) add the choice.
const theme = storedTheme();
if (theme === "system") {
  document.documentElement.dataset["theme"] = "light";
} else {
  applyTheme(theme);
}

const root = document.getElementById("root");
if (!root) {
  throw new Error("index.html has no #root element");
}

createRoot(root).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
