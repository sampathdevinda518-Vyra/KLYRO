import path from "node:path";
import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const windowsRoot = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  root: windowsRoot,
  envDir: windowsRoot,
  envPrefix: "VITE_",
  base: "./",
  plugins: [react()],
  server: {
    host: "127.0.0.1",
    port: 5173,
    strictPort: true
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    target: "es2022",
    rollupOptions: {
      input: {
        main: path.resolve(windowsRoot, "index.html"),
        authBridge: path.resolve(windowsRoot, "auth-bridge.html")
      }
    }
  }
});
