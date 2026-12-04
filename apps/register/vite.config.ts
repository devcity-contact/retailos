// Register UI build (WEB-08). The same static files go into both shells: Capacitor (Android) serves
// them from the app, Electron (Windows, REGA-01) loads them from disk, so asset paths are relative.
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  base: "./",
  plugins: [react(), tailwindcss()],
  server: { port: 5174, strictPort: true },
  preview: { port: 5174, strictPort: true },
});
