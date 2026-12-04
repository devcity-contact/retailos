// Admin web app build (WEB-02). `pnpm --filter admin dev` serves it on http://localhost:5173, the
// origin the backend's local profile allows (retailos.web.allowed-origins). `build` writes static
// files to dist/ for the CDN or bucket (../Doc/deployment.html).
import tailwindcss from "@tailwindcss/vite";
import { tanstackRouter } from "@tanstack/router-plugin/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [
    // Must come before react(): it turns src/routes/ into src/routeTree.gen.ts.
    tanstackRouter({ target: "react", autoCodeSplitting: true }),
    react(),
    // Tailwind CSS 4 with the RetailOS tokens from @retailos/ui (WEB-03).
    tailwindcss(),
  ],
  server: { port: 5173, strictPort: true },
  preview: { port: 5173, strictPort: true },
  build: { sourcemap: true },
});
