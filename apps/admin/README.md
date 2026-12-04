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

## Layout

| Path                    | What it holds                                                                       |
| ----------------------- | ----------------------------------------------------------------------------------- |
| `src/main.tsx`          | Starts React with one `QueryClient`, the toasts and the router                      |
| `src/styles.css`        | Tailwind CSS with the `@retailos/ui` tokens and components (WEB-03)                 |
| `src/routes/`           | One file per page (TanStack Router file routes); `__root.tsx` wraps every page      |
| `src/routes/dev/ui.tsx` | Component gallery at `/dev/ui`, light and dark; dev server only                     |
| `src/routeTree.gen.ts`  | Generated from `src/routes/` by `dev` and `build`. Commit it; never edit it by hand |
| `vite.config.ts`        | The router plugin (before the React plugin), Tailwind, port 5173, source maps       |

- Add a page: create `src/routes/<path>.tsx` with `createFileRoute`, run `dev` or `build`, and commit the
  updated `routeTree.gen.ts` too. CI fails if it is out of date.
- Server data goes through TanStack Query (`useQuery`, or `queryClient.ensureQueryData` in a route
  loader); the router gets the `QueryClient` in its context.
- The CDN must answer unknown paths with `index.html`, so a deep link like `/products/42` opens the app.
- The production CSP allows no inline scripts (`../../../Doc/security.html`); CI checks the built
  `index.html`.
