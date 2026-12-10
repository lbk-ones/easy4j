import {defineConfig} from 'vite';
import react from '@vitejs/plugin-react';
import UnoCSS from 'unocss/vite';

/*
 * 开发环境和生产环境共用 Servlet 提供的工具文件。
 */
const consoleBackend = {target: 'http://127.0.0.1:9088/e4j/console', changeOrigin: true};

export default defineConfig({
    base: './',
    plugins: [react(), UnoCSS()],
    build: {outDir: '../src/main/resources/easy4j-console-ui', emptyOutDir: false},
    server: {proxy: {'/api': consoleBackend, '/tools/intranet-toolkit.html': consoleBackend, '/tools/rpc-monitor.html': consoleBackend}}
});
