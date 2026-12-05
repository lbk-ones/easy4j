import {defineConfig} from 'vite';
import react from '@vitejs/plugin-react';
import UnoCSS from 'unocss/vite';

export default defineConfig({
    base: './',
    plugins: [react(), UnoCSS()],
    build: {outDir: '../src/main/resources/easy4j-console-ui', emptyOutDir: false},
    server: {proxy: {'/api': {target: 'http://127.0.0.1:9088/e4j/console', changeOrigin: true}}}
});
