import { defineConfig, loadEnv } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const target = env.API_TARGET || 'http://127.0.0.1:8081';
  return {
    plugins: [vue()],
    server: {
      port: 5173,
      strictPort: true,
      proxy: {
        '/knowledge/compilation/user/chat/ws': { target: env.CHAT_WS_TARGET || target, changeOrigin: true, ws: true },
        '/knowledge': { target, changeOrigin: true },
      },
    },
  };
});
