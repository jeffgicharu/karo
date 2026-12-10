import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// The web app is served under /app/ by the same nginx as the product site, so it is built into the site's
// output folder. In development, API calls go to a local gateway.
export default defineConfig({
  base: "/app/",
  plugins: [react()],
  build: {
    outDir: "../dist/app",
    emptyOutDir: true,
    // Keep every asset a file: the Content-Security-Policy forbids inline styles and scripts.
    assetsInlineLimit: 0,
    sourcemap: false,
  },
  server: {
    port: 5173,
    proxy: {
      "/api": "http://localhost:9100",
    },
  },
});
