import { fileURLToPath } from 'node:url'
import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const envDir = fileURLToPath(new URL('../', import.meta.url))
  const env = loadEnv(mode, envDir, 'API_PROXY_')
  const target = env.API_PROXY_TARGET?.trim() || 'http://localhost:8080'
  const proxy = { target, changeOrigin: true }

  return {
    envDir,
    envPrefix: 'VITE_',
    plugins: [react()],
    server: {
      host: 'localhost',
      port: 5173,
      strictPort: true,
      fs: {
        allow: [
          fileURLToPath(new URL('./', import.meta.url)),
          fileURLToPath(new URL('../shared/maps/', import.meta.url)),
        ],
      },
      proxy: {
        '/api': proxy,
        '/oauth2': proxy,
        '/logout': proxy,
        '/ws/harbor': { ...proxy, ws: true },
      },
    },
  }
})
