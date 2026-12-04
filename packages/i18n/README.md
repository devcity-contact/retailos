# packages/i18n

`@retailos/i18n` (WEB-04): UI text in English, Sinhala and Tamil with i18next, shared by the admin web
app and the register. Server messages (errors, e-mails) are separate, in the backend (SET-14).

| File           | What it holds                                                                     |
| -------------- | --------------------------------------------------------------------------------- |
| `en.json`      | English: the reference and the fallback. Keys are grouped by area (`ui`, `admin`) |
| `si.json`      | Sinhala, with exactly the English keys                                            |
| `ta.json`      | Tamil, with exactly the English keys                                              |
| `review.json`  | Sinhala and Tamil keys that are machine drafts, waiting for a native speaker      |
| `src/index.ts` | `createI18n()`, `setLanguage()`, `LANGUAGES`, `useTranslation`, `Trans`           |

## Use it

```tsx
// once, before the first render (apps/admin/src/i18n.ts)
export const i18n = createI18n();

// in a component
const { t } = useTranslation();
return <h1>{t("admin.dashboard.title")}</h1>;

// the language switch
await setLanguage(i18n, "si");
```

- The start language is the one picked on this device, else the browser's first of si/ta/en, else
  English. `<html lang>` follows it, which sets the 1.5 line height for Sinhala and Tamil.
- Keys are typed from `en.json`: `t("a.missing.key")` doesn't compile.
- Numbers and money are not translated: Western digits and `Rs 1,250.00` (en-LK) in every language
  (`../../../Doc/ui-design.html`).

## Add or change a text

1. Add the key to `en.json`, `si.json` and `ta.json`, in the same place.
2. Keep every `{{placeholder}}` (and `{hotkey}`-style ones a component fills in) in all three.
3. Plurals use i18next's suffixes: `items_one`, `items_other`. Sinhala and Tamil need the same two.
4. A machine-drafted Sinhala or Tamil text goes in `review.json` until a native speaker checks it.

`pnpm lint:rules` runs `tools/i18n-keys.test.js`, the CI check: it fails on a key missing from a
language, an extra key, a lost placeholder or plural form, an empty text, or a `review.json` entry that
doesn't exist.
