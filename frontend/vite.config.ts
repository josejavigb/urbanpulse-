import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
// En desarrollo, /api va al backend local, sin CORS (ADR-0012)
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      // API_PROXY_TARGET lo define docker-compose (el backend es otro contenedor)
      '/api': process.env.API_PROXY_TARGET ?? 'http://localhost:8080',
      // No '/audit' a secas: Vite compara con startsWith y se llevaría /audit-logs y /audit-panel
      '/audit/api': {
        target: process.env.AUDIT_PROXY_TARGET ?? 'http://localhost:8082',
        changeOrigin: true,
        rewrite: path => path.replace(/^\/audit/, ''),
        // Si falla, Vite escribe la dirección en el log: se quitan antes los parámetros, que llevan el UUID de la incidencia
        configure: proxy => {
          proxy.on('error', (_error, request) => {
            request.url = request.url?.split('?')[0]
          })
        },
      },
    },
  },
})
