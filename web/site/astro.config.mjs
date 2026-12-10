// @ts-check
import { defineConfig } from "astro/config";

export default defineConfig({
  site: "https://karo.jeffgicharu.com",
  // The web app will build into ../dist/app; together they form the web image's document root.
  outDir: "../dist",
  trailingSlash: "ignore",
  build: {
    format: "directory",
    // Keep every stylesheet external so the Content-Security-Policy can forbid inline styles.
    inlineStylesheets: "never",
  },
  vite: {
    build: {
      // Astro inlines scripts smaller than this limit; 0 keeps every script in its own file, for the same reason.
      assetsInlineLimit: 0,
    },
  },
});
