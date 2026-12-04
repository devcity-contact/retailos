# packages/ui

`@retailos/ui` (WEB-03): the RetailOS design tokens and shared React components, used by the admin web
app and the register. Built on Tailwind CSS 4 and Radix primitives, styled like the prototype
(`../../../Doc/prototype/`). Rules and the full component list: `../../../Doc/ui-design.html`.

## Use it in an app

```css
/* the app's src/styles.css, imported once from main.tsx */
@import "tailwindcss";
@import "@retailos/ui/styles.css";
```

Add `@tailwindcss/vite` to the app's Vite plugins, wrap the app in `<ToastProvider>`, and import
components from `@retailos/ui`.

## Tokens and theme

- `tokens/tokens.css`: every colour, shadow and font, light and dark. Dark applies with
  `<html data-theme="dark">`, or when the system prefers dark and `data-theme="light"` isn't set.
- `src/styles.css` maps the tokens to Tailwind names and switches off Tailwind's own colours, so
  screens use `bg-surface`, `text-fg-muted`, `border-border`, `bg-primary`, `text-error-text` … and a
  brand change stays a change in `tokens.css`.
- Radii: `rounded-badge` 6, `rounded-control` 10, `rounded-button` 12, `rounded-card` 16,
  `rounded-modal` 20. Shadows: `shadow-card`, `shadow-hover`, `shadow-modal`.
- Text on a coloured tint uses the `*-text` shade (`text-success-text` on `bg-success-tint`); text on a
  green or orange fill is `text-charcoal`, never white. `tools/ui-tokens.test.js` checks contrast
  (WCAG 2.2 AA, 4.5:1) for every text pair in both themes, and that the two dark blocks match.
- Inter, Noto Sans Sinhala and Noto Sans Tamil are bundled (`@fontsource-variable/*`), so they work
  offline; a browser downloads only the subsets a page uses. With `<html lang="si">` or `"ta"` the
  body line height is 1.5, for the taller glyphs.

## Components

| Component                                                                 | Notes                                                                                                                                                           |
| ------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Button`                                                                  | `variant`: primary, secondary, ghost, danger, danger-outline. `size`: sm 40, md 48, lg 56, xl 64 px. `shortcut="F10"` shows a key cap; `asChild` styles a link. |
| `TextField`                                                               | Label always visible; `hint` and `error` are linked to the input for screen readers.                                                                            |
| `Table`, `TableHeader`, `TableBody`, `TableRow`, `TableHead`, `TableCell` | Plain table in a card. `numeric` right-aligns money and quantities; `selected` tints a row.                                                                     |
| `Dialog`, `DialogTrigger`, `DialogContent`, `DialogFooter`, `DialogClose` | Radix dialog: focus is trapped, Esc closes, focus returns. `title` is required.                                                                                 |
| `ToastProvider`, `useToast`                                               | `toast({ title, tone, action })`; an Undo action instead of "Are you sure?". Alt+N focuses the toasts (F8 is Return on the register).                           |

See them all, in both themes: `pnpm --filter admin dev`, then http://localhost:5173/dev/ui (dev only).

Labels inside components ("Close", "Notifications") come from `@retailos/i18n` in the user's
language; each one is also a prop, to say something more specific.
