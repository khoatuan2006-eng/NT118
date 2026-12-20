import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

// Web Admin NoteCraft.
// - base './': cùng một bản build chạy được ở /admin/ trên máy chủ API hoặc ở bất kỳ đường dẫn nào trên CDN.
// - Khi phát triển (npm run dev), /api được chuyển tiếp sang máy chủ NoteCraft nên không cần bật CORS.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '');
  // Máy chủ mặc định chạy HTTPS tự ký trong mạng LAN (TLS_MODE=lan) nên tắt kiểm tra chứng chỉ khi chuyển tiếp.
  const proxy = {
    '/api': { target: env.VITE_DEV_API_TARGET || 'https://localhost:3000', changeOrigin: true, secure: false },
  };
  return {
    base: './',
    plugins: [react()],
    server: { port: 5173, strictPort: true, proxy },
    preview: { port: 4173, strictPort: true, proxy },
    build: { outDir: 'dist', target: 'es2022', sourcemap: false },
  };
});
