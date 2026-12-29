// Shows a register's display settings (R-20, REGA-06): its theme and language, at start and when
// they are saved, before anyone signs in too.
import { setLanguage, type i18n } from "@retailos/i18n";
import { applyTheme } from "@retailos/ui";
import type { DeviceSettings } from "./shell";

export async function applyDisplay(display: DeviceSettings["display"], i18n: i18n): Promise<void> {
  applyTheme(display.theme);
  if (i18n.language !== display.language) await setLanguage(i18n, display.language);
}
