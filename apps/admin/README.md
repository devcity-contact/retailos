# apps/admin

The back-office web app (WEB-02): Vite, React 19, TanStack Router and TanStack Query. It is a single-page
app built into static files and served from a CDN or bucket (`../../../Doc/deployment.html`).

```bash
pnpm --filter admin dev        # http://localhost:5173, reloads on save
pnpm --filter admin build      # static files in apps/admin/dist/
pnpm --filter admin preview    # serves dist/ on http://localhost:5173
```

The backend's local profile already allows `http://localhost:5173` (CORS), the same way production
allows the admin origin.

## Tests (WEB-07)

```bash
pnpm --filter admin test                          # Vitest: the shell with the real routes, in memory
pnpm --filter admin build && pnpm --filter admin e2e   # Playwright: the built app, desktop and phone
```

- `src/**/*.test.tsx`: component tests (Vitest + Testing Library, happy-dom); `src/test-setup.ts`
  resets storage, theme and language after each test. Keep them out of `src/routes/`, where every file
  is a route.
- `e2e/*.spec.ts`: browser tests on `vite preview` of the build. Locally set
  `PLAYWRIGHT_CHANNEL=msedge` (or `chrome`) to use an installed browser instead of downloading one.

## Layout

| Path                    | What it holds                                                                            |
| ----------------------- | ---------------------------------------------------------------------------------------- |
| `src/main.tsx`          | Starts React with one `QueryClient`, the toasts and the router                           |
| `src/styles.css`        | Tailwind CSS with the `@retailos/ui` tokens and components (WEB-03)                      |
| `src/routes/`           | One file per page (TanStack Router file routes); `__root.tsx` wraps every page           |
| `src/routes/_app.tsx`   | The shell (WEB-06) around every signed-in page; `_app/` holds those pages                |
| `src/shell/`            | Sidebar, top bar, branch switcher, language and theme switch; `nav.ts` lists the sidebar |
| `src/session.tsx`       | The signed-in user and their branches (a sample until sign-in, AUTN tasks)               |
| `src/routes/dev/ui.tsx` | Component gallery at `/dev/ui`, light and dark; dev server only                          |
| `src/routeTree.gen.ts`  | Generated from `src/routes/` by `dev` and `build`. Commit it; never edit it by hand      |
| `vite.config.ts`        | The router plugin (before the React plugin), Tailwind, port 5173, source maps            |

- Add a page: create `src/routes/_app/<path>.tsx` with `createFileRoute` and
  `staticData: { titleKey: "admin.…" }` (the top bar's title), give its sidebar entry in
  `src/shell/nav.ts` a `to`, run `dev` or `build`, and commit the updated `routeTree.gen.ts` too. CI
  fails if it is out of date. Sidebar entries without `to` show dimmed until their screen is built.
- The shell: a 248 px sidebar that collapses to a 72 px rail (remembered on this device), the rail on
  tablets, and a menu drawer on phones, where the branch and language switches move too.
- The branch is `?branch=CMB01` in the URL (absent: all branches), kept on every link inside the shell,
  so a page reads it with `useSearch({ from: "/_app" })` and a link can be shared.
- Server data goes through TanStack Query (`useQuery`, or `queryClient.ensureQueryData` in a route
  loader); the router gets the `QueryClient` in its context.
- The CDN must answer unknown paths with `index.html`, so a deep link like `/products/42` opens the app.
- The production CSP allows no inline scripts (`../../../Doc/security.html`); CI checks the built
  `index.html`.
