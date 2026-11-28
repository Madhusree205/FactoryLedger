import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, host: true, proxy: { '/api': 'http://localhost:8082' } },
  test: { environment: 'jsdom', globals: true, setupFiles: ['./tests/setup.js'], testTimeout: 30000, hookTimeout: 30000, fileParallelism: false },
});
