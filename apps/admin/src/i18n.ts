// The admin app's i18next instance (WEB-04): started here, before the first render, in the language
// picked on this device or the browser's. The language switch (WEB-06) calls setLanguage(i18n, …).
import { createI18n } from "@retailos/i18n";

export const i18n = createI18n();
