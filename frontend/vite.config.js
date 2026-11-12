import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

// In preview mode no API requests are made. When connected, VITE_API_TARGET selects the Java port.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  return {
    plugins: [react()],
    server: {
      port: 5173,
      strictPort: true,
      proxy: { '/api': { target: env.VITE_API_TARGET || 'http://localhost:8081', changeOrigin: true } },
    },
    build: { outDir: 'dist' },
  };
});
