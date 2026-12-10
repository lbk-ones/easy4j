import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import UnoCSS from 'unocss/vite';

/*
 * 生产产物由控制台 Servlet 提供。独立的资源目录可与控制台和其他工具同时加载。
 */
export default defineConfig(({ mode }) => {
  const { VITE_CONSOLE_BACKEND } = loadEnv(mode, '.', 'VITE_');
  return {
    base: './',
    plugins: [react(), UnoCSS()],
    build: {
      outDir: '../src/main/resources/easy4j-console-ui/tools',
      assetsDir: 'rpc-monitor-assets',
      emptyOutDir: true,
      rollupOptions: {
        input: 'rpc-monitor.html',
        output: { manualChunks: { 'react-runtime': ['react', 'react-dom/client', 'react-router-dom'] } },
      },
    },
    server: {
      proxy: {
        '/api': { target: VITE_CONSOLE_BACKEND || 'http://127.0.0.1:9096/e4j/console', changeOrigin: true },
      },
    },
  };
});
