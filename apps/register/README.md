# apps/register

The register UI (React + TypeScript), written once and bundled into both shells:
`register-electron` for Windows and `register-android` for Android (ADR-003).

```bash
pnpm --filter register dev     # http://localhost:5174
pnpm --filter register build   # static files in dist/, with relative paths for both shells
pnpm --filter register test
```

- It starts in light mode, for bright shops, unless dark was picked on the device.
- So far it shows a start screen (WEB-08); device setup (R-01) is the first real screen (REGA-03).
- Domain logic (cart, pricing, tax, sync) belongs in `packages/register-core`, never here.
