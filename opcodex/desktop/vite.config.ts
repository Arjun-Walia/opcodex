// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { fileURLToPath } from 'node:url';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';
import { engineBridge } from './dev/engineBridge';
import { extensionsModule } from './dev/extensions';

const source = fileURLToPath(new URL('./src', import.meta.url));
const builtInExtensions = fileURLToPath(new URL('./src/extensions/index.ts', import.meta.url));

export default defineConfig({
  plugins: [react(), engineBridge()],
  clearScreen: false,
  server: { port: 1420, strictPort: true },
  resolve: {
    alias: {
      // The edition slot (see src/extensions/index.ts).
      '@opcodex/extensions': extensionsModule(process.env.OPCODEX_EXTENSIONS, builtInExtensions),
      // Lets an edition module outside this folder use the app's own modules (engine client, styles).
      '@opcodex/desktop': source,
    },
    // An edition module outside this folder shares this app's single copy of these packages.
    dedupe: ['react', 'react-dom', 'lucide-react'],
  },
  build: { target: 'es2022', sourcemap: false },
  test: { environment: 'jsdom', globals: true },
});
