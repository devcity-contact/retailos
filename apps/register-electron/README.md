# apps/register-electron

Windows shell for the register (REGA-01): an Electron main process and preload around the register
UI (`apps/register`). Device adapters, the encrypted database (REGA-02) and the signed installer with
auto-update (release pipeline) come later.

```bash
pnpm --filter register-electron dev     # builds the register UI and the shell, opens the window
pnpm --filter register-electron test    # the shell's rules, in Node
pnpm --filter register-electron e2e     # starts the built app and checks what the page can reach
```

- The UI is served as `app://register/`, with a strict CSP; the page has no Node, runs isolated from
  the preload and sandboxed, and reaches the main process only through `window.retailos`, the typed
  allowlist in `src/bridge.ts` (../Doc/security.html#register-security).
- It may leave the app only to call its server, `RETAILOS_API_URL` (HTTPS once installed;
  `http://localhost:8080` when started from the repository).
- pnpm doesn't run Electron's install script. Fetch the Electron binary once with
  `node apps/register-electron/node_modules/electron/install.js`. Set `electron_config_cache` to keep its
  download off a full C: drive.
