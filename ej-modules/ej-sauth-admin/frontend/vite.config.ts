import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  base: './',
  plugins: [react()],
  build: {
    outDir: '../src/main/resources/easy4j-console-ui/tools/sauth',
    emptyOutDir: true
  }
});
