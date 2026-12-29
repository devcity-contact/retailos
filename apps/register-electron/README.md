# apps/register-electron

Windows shell for the register (REGA-01): an Electron main process and preload around the register
UI (`apps/register`), and its encrypted local database (REGA-02). Device adapters and the signed
installer with auto-update (release pipeline) come later.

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
- The local database is SQLite with SQLCipher (`better-sqlite3-multiple-ciphers`), in the main process
  only: `register.db` in the app's user data, with its 32-byte key in `register.key`, wrapped by Windows
  DPAPI for the signed-in Windows user (Electron's `safeStorage`). The schema is `src/db/migrations.ts`:
  numbered, expand-only, never edited once released. If it can't be opened, the UI says why
  (`register.database.*`). Started from the repository, `RETAILOS_DATA_DIR` puts it in another folder.
- Device setup (R-01, REGA-03): the page sends only the enrollment code (`window.retailos.enroll`). The
  main process makes an EC P-256 key pair, calls `POST /api/v1/devices/enroll` with the public half, and
  keeps the answer and the private key in `device_identity`, in the encrypted database. The private key
  never reaches the page or the network.
- PIN sign-in (R-02, REGA-04): the main process signs a one-minute ES256 assertion with that key for
  the register's own token (`POST /api/v1/devices/{id}/token`), lists the branch's staff
  (`GET /api/v1/auth/pin/staff`) and checks a PIN (`POST /api/v1/auth/pin`). The person's token stays
  in the main process's memory; the page learns only who is signed in.
- pnpm doesn't run Electron's install script. Fetch the Electron binary once with
  `node apps/register-electron/node_modules/electron/install.js`. Set `electron_config_cache` to keep its
  download off a full C: drive.
