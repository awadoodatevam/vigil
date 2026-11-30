import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [react()],
  build: {
    outDir: "dist",
    assetsDir: "assets",
    // The editor's auto layout loads elkjs's bundle (about 1,470 kB) as its own chunk on first use (P-37).
    chunkSizeWarningLimit: 1500,
  },
  test: {
    environment: "node",
  },
});
